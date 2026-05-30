package io.jenkins.plugins.pipeline.yaml.scm;

import edu.umd.cs.findbugs.annotations.NonNull;
import hudson.Extension;
import hudson.model.TaskListener;
import jenkins.scm.api.SCMFileSystem;
import jenkins.scm.api.SCMSource;
import jenkins.scm.api.SCMRevision;
import jenkins.scm.api.SCMSourceCriteria;
import org.jenkinsci.plugins.workflow.cps.CpsScmFlowDefinition;
import org.jenkinsci.plugins.workflow.flow.FlowDefinition;
import org.jenkinsci.plugins.workflow.multibranch.AbstractWorkflowBranchProjectFactory;
import org.jenkinsci.plugins.workflow.multibranch.WorkflowBranchProjectFactory;
import org.kohsuke.stapler.DataBoundConstructor;
import org.kohsuke.stapler.DataBoundSetter;

import java.io.IOException;

/**
 * SCMBinder for MultiBranch Pipeline that reads {@code Jenkinsfile.yaml} from
 * the SCM checkout (Step 20).
 *
 * <h3>Filename priority:</h3>
 * <ul>
 *   <li>{@code YAML_FIRST} (default) - prefer {@code Jenkinsfile.yaml} when both exist</li>
 *   <li>{@code GROOVY_FIRST} - prefer {@code Jenkinsfile} when both exist</li>
 *   <li>{@code YAML_ONLY} - reject branches that have no {@code Jenkinsfile.yaml}</li>
 * </ul>
 *
 * Registered as a {@code BranchProjectFactory} via {@code @Extension} so it
 * appears in the MultiBranch Pipeline "Build strategies" dropdown alongside the
 * standard Groovy {@link WorkflowBranchProjectFactory}.
 */
public class YamlBranchProjectFactory extends AbstractWorkflowBranchProjectFactory {

    /** Filename used to detect YAML pipelines. */
    public static final String DEFAULT_YAML_SCRIPT_PATH = "Jenkinsfile.yaml";

    /** Fallback Groovy filename. */
    public static final String DEFAULT_GROOVY_SCRIPT_PATH = "Jenkinsfile";

    public enum FilenamePriority {
        /** Prefer Jenkinsfile.yaml when both exist. */
        YAML_FIRST,
        /** Prefer Jenkinsfile when both exist. */
        GROOVY_FIRST,
        /** Reject branches that have no Jenkinsfile.yaml. */
        YAML_ONLY
    }

    private String yamlScriptPath = DEFAULT_YAML_SCRIPT_PATH;
    private String groovyScriptPath = DEFAULT_GROOVY_SCRIPT_PATH;
    private FilenamePriority filenamePriority = FilenamePriority.YAML_FIRST;

    @DataBoundConstructor
    public YamlBranchProjectFactory() {}

    public String getYamlScriptPath() {
        return yamlScriptPath;
    }

    @DataBoundSetter
    public void setYamlScriptPath(String yamlScriptPath) {
        this.yamlScriptPath = yamlScriptPath != null ? yamlScriptPath : DEFAULT_YAML_SCRIPT_PATH;
    }

    public String getGroovyScriptPath() {
        return groovyScriptPath;
    }

    @DataBoundSetter
    public void setGroovyScriptPath(String groovyScriptPath) {
        this.groovyScriptPath = groovyScriptPath != null ? groovyScriptPath : DEFAULT_GROOVY_SCRIPT_PATH;
    }

    public FilenamePriority getFilenamePriority() {
        return filenamePriority;
    }

    @DataBoundSetter
    public void setFilenamePriority(FilenamePriority filenamePriority) {
        this.filenamePriority = filenamePriority != null ? filenamePriority : FilenamePriority.YAML_FIRST;
    }

    // -----------------------------------------------------------------------
    // AbstractWorkflowBranchProjectFactory contract
    // -----------------------------------------------------------------------

    @Override
    protected FlowDefinition createDefinition() {
        // The actual YAML-aware flow definition is selected based on which files
        // exist in the branch.  We use CpsScmFlowDefinition as the carrier for
        // the YAML path - YamlFlowDefinitionFromSCM wraps it.
        return new YamlFlowDefinitionFromSCM(yamlScriptPath, groovyScriptPath, filenamePriority);
    }

    @Override
    protected SCMSourceCriteria getSCMSourceCriteria(@NonNull SCMSource source) {
        return new YamlOrGroovyPresentCriteria(yamlScriptPath, groovyScriptPath, filenamePriority);
    }

    // -----------------------------------------------------------------------
    // Descriptor
    // -----------------------------------------------------------------------

    @Extension
    public static class DescriptorImpl extends AbstractWorkflowBranchProjectFactory.AbstractWorkflowBranchProjectFactoryDescriptor {

        @NonNull
        @Override
        public String getDisplayName() {
            return "YAML Pipeline (Jenkinsfile.yaml)";
        }
    }

    // -----------------------------------------------------------------------
    // Inner: SCMSourceCriteria that accepts branches based on priority setting
    // -----------------------------------------------------------------------

    private static class YamlOrGroovyPresentCriteria implements SCMSourceCriteria {

        private final String yamlPath;
        private final String groovyPath;
        private final FilenamePriority priority;

        YamlOrGroovyPresentCriteria(String yamlPath, String groovyPath, FilenamePriority priority) {
            this.yamlPath = yamlPath;
            this.groovyPath = groovyPath;
            this.priority = priority;
        }

        @Override
        public boolean isHead(@NonNull Probe probe, @NonNull TaskListener listener) throws IOException {
            boolean hasYaml  = probe.exists(yamlPath);
            boolean hasGroovy = probe.exists(groovyPath);

            switch (priority) {
                case YAML_ONLY:
                    if (!hasYaml) {
                        listener.getLogger().println(
                                io.jenkins.plugins.pipeline.yaml.PluginLog.PREFIX + "Branch skipped: no " + yamlPath + " found (YAML_ONLY mode).");
                        return false;
                    }
                    return true;
                case GROOVY_FIRST:
                    return hasGroovy || hasYaml;
                case YAML_FIRST:
                default:
                    return hasYaml || hasGroovy;
            }
        }
    }

    // -----------------------------------------------------------------------
    // Inner: FlowDefinition that selects YAML vs Groovy at build time
    // -----------------------------------------------------------------------

    /**
     * A {@link FlowDefinition} that uses {@link CpsScmFlowDefinition} under the hood.
     * The SCM checkout provides the YAML file; this definition reads it, transpiles
     * to Groovy, and returns a CPS execution backed by the generated Groovy.
     *
     * When the YAML file is absent (per the configured priority) the factory
     * falls back to the standard Groovy Jenkinsfile path instead.
     */
    public static class YamlFlowDefinitionFromSCM extends FlowDefinition {

        private final String yamlPath;
        private final String groovyPath;
        private final FilenamePriority priority;

        @DataBoundConstructor
        public YamlFlowDefinitionFromSCM(String yamlPath, String groovyPath, FilenamePriority priority) {
            this.yamlPath = yamlPath;
            this.groovyPath = groovyPath;
            this.priority = priority;
        }

        public String getYamlPath() { return yamlPath; }
        public String getGroovyPath() { return groovyPath; }
        public FilenamePriority getPriority() { return priority; }

        @Override
        public org.jenkinsci.plugins.workflow.flow.FlowExecution create(
                org.jenkinsci.plugins.workflow.flow.FlowExecutionOwner handle,
                TaskListener listener,
                @NonNull java.util.List<? extends hudson.model.Action> actions) throws Exception {

            // At create() time the workspace is available via the run's workspace.
            // We read whichever file was selected by the SCM criteria, transpile
            // YAML to Groovy if needed, then execute via CpsFlowDefinition (sandbox).
            Object executable = handle.getExecutable();
            if (!(executable instanceof org.jenkinsci.plugins.workflow.job.WorkflowRun run)) {
                throw new IOException(io.jenkins.plugins.pipeline.yaml.PluginLog.PREFIX + "No WorkflowRun available during pipeline execution.");
            }
            hudson.model.Executor executor = run.getExecutor();
            hudson.FilePath workspace = executor != null
                    ? executor.getCurrentWorkspace()
                    : null;

            if (workspace == null) {
                throw new IOException(io.jenkins.plugins.pipeline.yaml.PluginLog.PREFIX + "No workspace available during pipeline execution.");
            }

            hudson.FilePath yamlFile   = workspace.child(yamlPath);
            hudson.FilePath groovyFile = workspace.child(groovyPath);

            boolean yamlExists   = yamlFile.exists();
            boolean groovyExists = groovyFile.exists();

            boolean useYaml;
            switch (priority) {
                case YAML_ONLY:  useYaml = true;  break;
                case GROOVY_FIRST: useYaml = !groovyExists && yamlExists; break;
                case YAML_FIRST:
                default:         useYaml = yamlExists; break;
            }

            if (useYaml && yamlExists) {
                listener.getLogger().println(io.jenkins.plugins.pipeline.yaml.PluginLog.PREFIX + "Using " + yamlPath);
                String content = yamlFile.readToString();
                java.io.File baseDir = null;
                try {
                    baseDir = new java.io.File(yamlFile.toURI()).getParentFile();
                } catch (java.io.IOException | InterruptedException e) {
                    // Resolving a local parent directory is best-effort: the YAML may live on
                    // a remote node where toURI() is not file-backed. Fall back to null baseDir.
                    listener.getLogger().println(io.jenkins.plugins.pipeline.yaml.PluginLog.PREFIX + "Could not resolve YAML base directory: " + e.getMessage());
                }
                io.jenkins.plugins.pipeline.yaml.definition.YamlParser parser =
                        new io.jenkins.plugins.pipeline.yaml.definition.YamlParser();
                io.jenkins.plugins.pipeline.yaml.model.PipelineRoot root = parser.parse(content, baseDir);
                String groovy = new io.jenkins.plugins.pipeline.yaml.converter.forward.DeclarativeForwardConverter().generate(root);
                // Execute as sandbox CPS pipeline
                return new org.jenkinsci.plugins.workflow.cps.CpsFlowDefinition(groovy, true)
                        .create(handle, listener, actions);
            } else {
                listener.getLogger().println(io.jenkins.plugins.pipeline.yaml.PluginLog.PREFIX + "Falling back to " + groovyPath);
                hudson.scm.SCM scm = run.getParent().getDefinition() instanceof YamlFlowDefinitionFromSCM
                        ? ((CpsScmFlowDefinition) run.getParent().getDefinition()).getScm()
                        : null;
                return new CpsScmFlowDefinition(scm, groovyPath)
                        .create(handle, listener, actions);
            }
        }

        // No @Extension here: this FlowDefinition is created internally by
        // YamlBranchProjectFactory for MultiBranch jobs. Regular Pipeline jobs
        // should use YamlScmFlowDefinition instead.
        public static class DescriptorImpl extends org.jenkinsci.plugins.workflow.flow.FlowDefinitionDescriptor {
            @NonNull @Override public String getDisplayName() { return "YAML/Groovy SCM Pipeline (internal)"; }
        }
    }
}
