package io.jenkins.plugins.pipeline_as_yaml_ng.definition;

import edu.umd.cs.findbugs.annotations.NonNull;
import hudson.AbortException;
import hudson.Extension;
import hudson.FilePath;
import hudson.model.Action;
import hudson.model.Queue;
import hudson.model.Run;
import hudson.model.TaskListener;
import hudson.model.TopLevelItem;
import hudson.scm.SCM;
import hudson.scm.SCMDescriptor;
import jenkins.model.Jenkins;
import jenkins.scm.api.SCMFileSystem;
import org.jenkinsci.plugins.workflow.cps.CpsFlowDefinition;
import org.jenkinsci.plugins.workflow.flow.FlowDefinition;
import org.jenkinsci.plugins.workflow.flow.FlowDefinitionDescriptor;
import org.jenkinsci.plugins.workflow.flow.FlowExecution;
import org.jenkinsci.plugins.workflow.flow.FlowExecutionOwner;
import org.jenkinsci.plugins.workflow.job.WorkflowRun;
import org.jenkinsci.plugins.workflow.steps.scm.GenericSCMStep;
import io.jenkins.plugins.pipeline_as_yaml_ng.generator.GroovyGenerator;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.PipelineRoot;
import org.kohsuke.stapler.DataBoundConstructor;
import org.kohsuke.stapler.DataBoundSetter;

import java.io.IOException;
import java.util.Collection;
import java.util.Collections;
import java.util.List;

/**
 * Unified {@link FlowDefinition} for pipeline-as-yaml-ng.
 * Supports "inline" (YAML textarea) and "scm" (checkout) source modes.
 */
public class YamlFlowDefinition extends FlowDefinition {

    private static final String LOG_PREFIX = "[Pipeline As YAML - Next Gen] ";
    private static final String DEFAULT_SCRIPT_PATH = "Jenkinsfile.yaml";

    private String yaml;
    private SCM scm;
    private String scriptPath;
    private boolean lightweight = true;
    private String source;

    @DataBoundConstructor
    public YamlFlowDefinition(String source) {
        this.source = source != null ? source : "inline";
    }

    // -- Getters/Setters for Stapler binding --

    public String getSource() {
        return source;
    }

    public String getYaml() {
        return yaml;
    }

    @DataBoundSetter
    public void setYaml(String yaml) {
        this.yaml = yaml;
    }

    public SCM getScm() {
        return scm;
    }

    @DataBoundSetter
    public void setScm(SCM scm) {
        this.scm = scm;
    }

    public Collection<? extends SCM> getSCMs() {
        return scm != null ? Collections.singletonList(scm) : Collections.emptyList();
    }

    public String getScriptPath() {
        return scriptPath;
    }

    @DataBoundSetter
    public void setScriptPath(String scriptPath) {
        this.scriptPath = scriptPath;
    }

    public boolean isLightweight() {
        return lightweight;
    }

    @DataBoundSetter
    public void setLightweight(boolean lightweight) {
        this.lightweight = lightweight;
    }

    // -- FlowDefinition --

    @Override
    public FlowExecution create(
            FlowExecutionOwner handle,
            TaskListener listener,
            @NonNull List<? extends Action> actions) throws Exception {

        TaskListener log = listener != null ? listener : TaskListener.NULL;

        // Check if this build was triggered by a YAML replay; if so, use
        // the carrier's YAML instead of the job-configured source.
        String yamlContent = null;
        WorkflowRun currentRun = null;
        try {
            currentRun = (WorkflowRun) handle.getExecutable();
            YamlReplayCarrier carrier = currentRun.getAction(YamlReplayCarrier.class);
            if (carrier != null) {
                yamlContent = carrier.getYaml();
                log.getLogger().println(LOG_PREFIX + "Using YAML from replay");
            }
        } catch (Exception e) {
            // handle.getExecutable() may throw; ignore and fall through
        }

        if (yamlContent == null) {
            yamlContent = "scm".equals(source) ? readYamlFromScm(handle, log) : yaml;
        }

        if (yamlContent == null || yamlContent.isBlank()) {
            throw new AbortException(LOG_PREFIX + "No YAML content available.");
        }

        // Parse YAML
        PipelineRoot root;
        try {
            root = new YamlParser().parse(yamlContent);
        } catch (YamlParseException e) {
            throw failWithReplay(handle, yamlContent, "YAML parse error", e, log);
        }

        // Generate Groovy
        String groovy;
        try {
            groovy = new GroovyGenerator().generate(root);
        } catch (Exception e) {
            throw failWithReplay(handle, yamlContent, "Groovy generation error", e, log);
        }

        log.getLogger().println(LOG_PREFIX + "Generated Groovy from YAML (schemaVersion: "
                + root.getSchemaVersion() + ")");

        // Attach YAML replay action
        attachReplayAction(handle, yamlContent, null, log);

        // Execute as sandboxed CPS pipeline
        return new CpsFlowDefinition(groovy, true).create(handle, listener, actions);
    }

    // -- Replay action helpers --

    private IOException failWithReplay(FlowExecutionOwner handle, String yamlContent,
                                       String label, Exception cause, TaskListener log) {
        String msg = label + ": " + cause.getMessage();
        log.error(LOG_PREFIX + msg);
        attachReplayAction(handle, yamlContent, msg, log);
        return new IOException(msg, cause);
    }

    private void attachReplayAction(FlowExecutionOwner handle, String yamlContent,
                                    String errorMessage, TaskListener log) {
        try {
            WorkflowRun run = (WorkflowRun) handle.getExecutable();
            if (run.getAction(YamlReplayAction.class) == null) {
                run.addAction(new YamlReplayAction(yamlContent, errorMessage));
                run.save();
            }
        } catch (Exception e) {
            log.getLogger().println(LOG_PREFIX + "Warning: could not attach YamlReplayAction: " + e.getMessage());
        }
    }

    // -- SCM checkout helpers --

    private String resolvedScriptPath(Run<?, ?> run, TaskListener listener) throws IOException, InterruptedException {
        return run.getEnvironment(listener).expand(scriptPath != null ? scriptPath : DEFAULT_SCRIPT_PATH);
    }

    private String readYamlFromScm(FlowExecutionOwner handle, TaskListener listener) throws Exception {
        Queue.Executable exec = handle.getExecutable();
        if (!(exec instanceof Run)) throw new IOException("Can only check out SCM into a Run");
        Run<?, ?> run = (Run<?, ?>) exec;
        String path = resolvedScriptPath(run, listener);
        String content = lightweight ? tryLightweightCheckout(run, path, listener) : null;
        return content != null ? content : doFullCheckout(run, handle, path, listener);
    }

    private String tryLightweightCheckout(Run<?, ?> run, String path, TaskListener listener) {
        try (SCMFileSystem fs = SCMFileSystem.of(run.getParent(), scm, null, run)) {
            if (fs != null) {
                listener.getLogger().println(LOG_PREFIX + "Lightweight checkout: obtained " + path + " from " + scm.getKey());
                return fs.child(path).contentAsString();
            }
            listener.getLogger().println(LOG_PREFIX + "Lightweight checkout not supported, falling back to full checkout.");
        } catch (Exception e) {
            listener.getLogger().println(LOG_PREFIX + "Lightweight checkout failed: " + e.getMessage() + ". Falling back to full checkout.");
        }
        return null;
    }

    private String doFullCheckout(Run<?, ?> run, FlowExecutionOwner handle,
                                  String path, TaskListener listener) throws Exception {
        Jenkins jenkins = Jenkins.get();

        FilePath workspace;
        if (run.getParent() instanceof TopLevelItem) {
            workspace = jenkins.getWorkspaceFor((TopLevelItem) run.getParent());
        } else {
            workspace = new FilePath(handle.getRootDir());
        }
        if (workspace == null) {
            throw new AbortException(LOG_PREFIX + "No workspace available on " + jenkins.getDisplayName());
        }

        hudson.model.Computer computer = jenkins.toComputer();
        if (computer == null) {
            throw new AbortException(LOG_PREFIX + "Jenkins controller is offline");
        }

        listener.getLogger().println(LOG_PREFIX + "Checking out " + scm.getKey() + " into " + workspace + " to read " + path);

        GenericSCMStep step = new GenericSCMStep(scm);
        step.setPoll(true);
        step.setChangelog(true);
        step.checkout(run, workspace, listener, jenkins.createLauncher(listener));

        FilePath scriptFile = workspace.child(path);
        if (!scriptFile.exists()) {
            throw new AbortException(LOG_PREFIX + path + " not found after SCM checkout");
        }
        return scriptFile.readToString();
    }

    @Extension
    public static class DescriptorImpl extends FlowDefinitionDescriptor {

        @Override
        public String getDisplayName() {
            return "Pipeline As Yaml - Next Gen";
        }

        public Collection<? extends SCMDescriptor<?>> getApplicableDescriptors() {
            return SCM.all();
        }
    }
}
