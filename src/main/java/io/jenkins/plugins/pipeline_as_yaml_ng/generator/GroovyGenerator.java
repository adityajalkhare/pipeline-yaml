package io.jenkins.plugins.pipeline_as_yaml_ng.generator;

import io.jenkins.plugins.pipeline_as_yaml_ng.model.*;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.agent.Agent;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.input.InputDirective;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.matrix.MatrixDirective;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.option.PipelineOption;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.parameter.ParameterDefinition;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.post.Post;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.Step;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.StepVisitor;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.build.BuildStep;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.build.CopyArtifactsStep;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.build.WaitForBuildStep;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.control.EachStep;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.control.IfStep;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.control.SwitchStep;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.control.TryCatchStep;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.control.WaitUntilStep;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.control.WhileStep;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.core.*;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.file.*;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.generic.GenericStep;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.metadata.BuildDescriptionStep;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.metadata.BuildNameStep;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.notification.EmailextStep;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.notification.GoogleChatNotificationStep;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.notification.MailStep;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.notification.Office365ConnectorSendStep;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.notification.SlackSendStep;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.report.PublishChecksStep;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.report.PublishHTMLStep;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.report.RecordCoverageStep;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.report.RecordIssuesStep;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.scm.GitStep;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.scm.LibraryStep;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.scm.ReadTrustedStep;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.util.FingerprintStep;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.util.LockStep;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.util.MilestoneStep;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.util.UnarchiveStep;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.wrapper.*;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.tool.ToolDefinition;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.trigger.TriggerDefinition;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.when.WhenCondition;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Generates Declarative Pipeline Groovy from the model tree.
 *
 * Output is deterministic: identical YAML input always produces byte-for-byte
 * identical Groovy. Map keys are sorted, string quoting is stable.
 *
 * Entry point: {@link #generate(PipelineRoot)}.
 */
public class GroovyGenerator implements StepVisitor {

    private IndentedWriter out;

    public String generate(PipelineRoot root) {
        StringWriter sw = new StringWriter();
        out = new IndentedWriter(new PrintWriter(sw));

        Pipeline pipeline = root.getPipeline();

        // @Library annotations must appear before pipeline {} block
        if (pipeline.getLibraries() != null && !pipeline.getLibraries().isEmpty()) {
            writeLibraries(pipeline.getLibraries());
        }

        // helpers: method definitions before pipeline {}
        if (pipeline.getHelpers() != null && !pipeline.getHelpers().isEmpty()) {
            writeHelpers(pipeline.getHelpers());
        }

        // vars: pipeline-scoped variable definitions (Step 16)
        if (root.getVars() != null && !root.getVars().isEmpty()) {
            writeVars(root.getVars());
        }

        // commands: reusable step sequences as closures (Step 16)
        if (root.getCommands() != null && !root.getCommands().isEmpty()) {
            writeCommands(root.getCommands());
        }

        // properties: preamble before pipeline {} (Step 13)
        if (root.getPropertiesPreamble() != null && !root.getPropertiesPreamble().isEmpty()) {
            writePropertiesPreamble(root.getPropertiesPreamble());
        }

        writePipeline(pipeline);

        out.getPw().flush();
        return sw.toString();
    }

    // -----------------------------------------------------------------------
    // Pipeline
    // -----------------------------------------------------------------------

    private void writePipeline(Pipeline pipeline) {
        out.openBlock("pipeline");

        writeAgent(pipeline.getAgent());

        if (pipeline.getOptions() != null && !pipeline.getOptions().isEmpty()) {
            writeOptionsList(pipeline.getOptions());
        }

        if (pipeline.getEnvironment() != null && !pipeline.getEnvironment().isEmpty()) {
            writeEnvironment(pipeline.getEnvironment());
        }

        if (pipeline.getParameters() != null && !pipeline.getParameters().isEmpty()) {
            writeParameters(pipeline.getParameters());
        }

        if (pipeline.getTriggers() != null && !pipeline.getTriggers().isEmpty()) {
            writeTriggersList(pipeline.getTriggers());
        }

        if (pipeline.getTools() != null && !pipeline.getTools().isEmpty()) {
            writeTools(pipeline.getTools());
        }

        writeStages(pipeline.getStages());

        if (pipeline.getPost() != null) {
            writePost(pipeline.getPost());
        }

        out.closeBlock();
    }

    // -----------------------------------------------------------------------
    // Agent
    // -----------------------------------------------------------------------

    private void writeAgent(Agent agent) {
        if (agent == null) {
            out.line("agent any");
            return;
        }
        switch (agent.getType()) {
            case ANY -> out.line("agent any");
            case NONE -> out.line("agent none");
            case LABEL -> out.line("agent { label '" + escape(agent.getLabel()) + "' }");
            case NODE -> {
                out.openBlock("agent");
                out.openBlock("node");
                if (agent.getNode() != null && agent.getNode().getLabel() != null) {
                    out.line("label '" + escape(agent.getNode().getLabel()) + "'");
                }
                if (agent.getNode() != null && agent.getNode().getCustomWorkspace() != null) {
                    out.line("customWorkspace '" + escape(agent.getNode().getCustomWorkspace()) + "'");
                }
                out.closeBlock();
                out.closeBlock();
            }
            case DOCKER -> {
                out.openBlock("agent");
                out.openBlock("docker");
                var docker = agent.getDocker();
                if (docker.getImage() != null) out.line("image '" + escape(docker.getImage()) + "'");
                if (docker.getLabel() != null) out.line("label '" + escape(docker.getLabel()) + "'");
                if (docker.getArgs() != null) out.line("args '" + escape(docker.getArgs()) + "'");
                if (docker.getRegistryUrl() != null) out.line("registryUrl '" + escape(docker.getRegistryUrl()) + "'");
                if (docker.getRegistryCredentialsId() != null) out.line("registryCredentialsId '" + escape(docker.getRegistryCredentialsId()) + "'");
                if (docker.getAlwaysPull() != null) out.line("alwaysPull " + docker.getAlwaysPull());
                if (docker.getReuseNode() != null) out.line("reuseNode " + docker.getReuseNode());
                out.closeBlock();
                out.closeBlock();
            }
            case DOCKERFILE -> {
                out.openBlock("agent");
                out.openBlock("dockerfile");
                var df = agent.getDockerfile();
                if (df.getFilename() != null) out.line("filename '" + escape(df.getFilename()) + "'");
                if (df.getDir() != null) out.line("dir '" + escape(df.getDir()) + "'");
                if (df.getLabel() != null) out.line("label '" + escape(df.getLabel()) + "'");
                if (df.getAdditionalBuildArgs() != null) out.line("additionalBuildArgs '" + escape(df.getAdditionalBuildArgs()) + "'");
                if (df.getArgs() != null) out.line("args '" + escape(df.getArgs()) + "'");
                out.closeBlock();
                out.closeBlock();
            }
            case KUBERNETES -> {
                out.openBlock("agent");
                out.openBlock("kubernetes");
                var k8s = agent.getKubernetes();
                if (k8s.getLabel() != null) out.line("label '" + escape(k8s.getLabel()) + "'");
                if (k8s.getDefaultContainer() != null) out.line("defaultContainer '" + escape(k8s.getDefaultContainer()) + "'");
                if (k8s.getInheritFrom() != null) out.line("inheritFrom '" + escape(k8s.getInheritFrom()) + "'");
                if (k8s.getNamespace() != null) out.line("namespace '" + escape(k8s.getNamespace()) + "'");
                if (k8s.getCloud() != null) out.line("cloud '" + escape(k8s.getCloud()) + "'");
                if (k8s.getYaml() != null) {
                    String yamlContent = k8s.getYaml();
                    // Strip trailing newline added by YAML block scalars
                    while (yamlContent.endsWith("\n")) yamlContent = yamlContent.substring(0, yamlContent.length() - 1);
                    out.line("yaml '''");
                    // heredoc content and closing delimiter must be at column 0
                    out.rawAtColumn0(yamlContent);
                    out.rawAtColumn0("'''");
                }
                out.closeBlock();
                out.closeBlock();
            }
        }
    }

    // -----------------------------------------------------------------------
    // Options
    // -----------------------------------------------------------------------

    private void writeOptionsList(List<PipelineOption> options) {
        out.openBlock("options");
        for (PipelineOption opt : options) {
            writeOption(opt);
        }
        out.closeBlock();
    }

    private void writeOption(PipelineOption opt) {
        if (opt.getKind() == null) return;
        switch (opt.getKind()) {
            case TIMEOUT -> {
                StringBuilder sb = new StringBuilder("timeout(");
                if (opt.getTime() != null) sb.append("time: ").append(opt.getTime());
                if (opt.getUnit() != null) sb.append(", unit: '").append(opt.getUnit()).append("'");
                sb.append(")");
                out.line(sb.toString());
            }
            case RETRY -> out.line("retry(" + (opt.getCount() != null ? opt.getCount() : 1) + ")");
            case TIMESTAMPS -> out.line("timestamps()");
            case SKIP_DEFAULT_CHECKOUT -> out.line("skipDefaultCheckout()");
            case SKIP_STAGES_AFTER_UNSTABLE -> out.line("skipStagesAfterUnstable()");
            case PRESERVE_STASHES -> {
                if (opt.getBuildCount() != null) out.line("preserveStashes(buildCount: " + opt.getBuildCount() + ")");
                else out.line("preserveStashes()");
            }
            case DISABLE_CONCURRENT_BUILDS -> out.line("disableConcurrentBuilds()");
            case ANSI_COLOR -> {
                String map = opt.getColorMapName() != null ? "'" + escape(opt.getColorMapName()) + "'" : "'xterm'";
                out.line("ansiColor(" + map + ")");
            }
            case BUILD_DISCARDER -> {
                StringBuilder sb = new StringBuilder("buildDiscarder(logRotator(");
                boolean first = true;
                if (opt.getNumToKeep() != null) { sb.append("numToKeep: ").append(opt.getNumToKeep()); first = false; }
                if (opt.getDaysToKeep() != null) { if (!first) sb.append(", "); sb.append("daysToKeep: ").append(opt.getDaysToKeep()); first = false; }
                if (opt.getArtifactNumToKeep() != null) { if (!first) sb.append(", "); sb.append("artifactNumToKeep: ").append(opt.getArtifactNumToKeep()); first = false; }
                if (opt.getArtifactDaysToKeep() != null) { if (!first) sb.append(", "); sb.append("artifactDaysToKeep: ").append(opt.getArtifactDaysToKeep()); }
                sb.append("))");
                out.line(sb.toString());
            }
            case CHECKOUT_TO_SUBDIRECTORY -> {
                String sub = opt.getSubdirectory() != null ? "'" + escape(opt.getSubdirectory()) + "'" : "''";
                out.line("checkoutToSubdirectory(" + sub + ")");
            }
            case QUIET_PERIOD -> {
                if (opt.getQuietPeriod() != null) out.line("quietPeriod(" + opt.getQuietPeriod() + ")");
            }
            case NEW_CONTAINER_PER_STAGE -> out.line("newContainerPerStage()");
            case DISABLE_RESUME -> out.line("disableResume()");
            case PARALLELS_ALWAYS_FAIL_FAST -> out.line("parallelsAlwaysFailFast()");
            default -> { } // unknown option - skip
        }
    }

    // -----------------------------------------------------------------------
    // Environment
    // -----------------------------------------------------------------------

    private void writeEnvironment(Map<String, Object> env) {
        out.openBlock("environment");
        new TreeMap<>(env).forEach((key, value) -> {
            if (value instanceof Map<?, ?> creds) {
                // e.g. SERVICE_CREDS: { credentials: my-id }
                Object credId = ((Map<?, ?>) creds).get("credentials");
                if (credId != null) {
                    out.line(key + " = credentials('" + escape(credId.toString()) + "')");
                }
            } else {
                out.line(key + " = " + groovyValue(value));
            }
        });
        out.closeBlock();
    }

    // -----------------------------------------------------------------------
    // Parameters
    // -----------------------------------------------------------------------

    private void writeParameters(List<ParameterDefinition> params) {
        out.openBlock("parameters");
        for (ParameterDefinition param : params) {
            switch (param.getKind()) {
                case STRING -> out.line("string(name: '" + escape(param.getName()) + "'" +
                    optionalParam("defaultValue", param.getDefaultValue()) +
                    optionalParam("description", param.getDescription()) + ")");
                case BOOLEAN_PARAM -> out.line("booleanParam(name: '" + escape(param.getName()) + "'" +
                    (param.getDefaultValue() != null ? ", defaultValue: " + param.getDefaultValue() : "") +
                    optionalParam("description", param.getDescription()) + ")");
                case CHOICE -> {
                    String choices = param.getChoices() == null ? "" :
                        param.getChoices().stream()
                            .map(c -> "'" + escape(c) + "'")
                            .reduce((a, b) -> a + ", " + b)
                            .map(s -> "[" + s + "]")
                            .orElse("[]");
                    out.line("choice(name: '" + escape(param.getName()) + "', choices: " + choices +
                        optionalParam("description", param.getDescription()) + ")");
                }
                case TEXT -> out.line("text(name: '" + escape(param.getName()) + "'" +
                    optionalParam("defaultValue", param.getDefaultValue()) +
                    optionalParam("description", param.getDescription()) + ")");
                case PASSWORD -> out.line("password(name: '" + escape(param.getName()) + "'" +
                    optionalParam("defaultValue", param.getDefaultValue()) +
                    optionalParam("description", param.getDescription()) + ")");
            }
        }
        out.closeBlock();
    }

    // -----------------------------------------------------------------------
    // Triggers
    // -----------------------------------------------------------------------

    private void writeTriggersList(List<TriggerDefinition> triggers) {
        out.openBlock("triggers");
        for (TriggerDefinition t : triggers) {
            if (t.getKind() == null) continue;
            switch (t.getKind()) {
                case CRON -> out.line("cron('" + escape(t.getSpec()) + "')");
                case POLL_SCM -> out.line("pollSCM('" + escape(t.getSpec()) + "')");
                case PARAMETERIZED_CRON -> out.line("parameterizedCron('" + escape(t.getSpec()) + "')");
                case GITHUB_PUSH -> out.line("githubPush()");
                case UPSTREAM -> {
                    StringBuilder sb = new StringBuilder("upstream(");
                    if (t.getUpstreamProjects() != null) sb.append("upstreamProjects: '" + escape(t.getUpstreamProjects()) + "'");
                    if (t.getThreshold() != null) sb.append(", threshold: hudson.model.Result." + t.getThreshold());
                    sb.append(")");
                    out.line(sb.toString());
                }
            }
        }
        out.closeBlock();
    }

    // -----------------------------------------------------------------------
    // Libraries  (@Library annotation, before pipeline block)
    // -----------------------------------------------------------------------

    private void writeLibraries(List<Map<String, Object>> libraries) {
        // Each entry can be:
        //   - name: mylib / version: v1.0  -> 'mylib@v1.0'
        //   - implicit: true               -> no annotation needed for implicit libs
        StringBuilder libs = new StringBuilder();
        for (Map<String, Object> lib : libraries) {
            String name = lib.get("name") != null ? lib.get("name").toString() : null;
            if (name == null) continue;
            String version = lib.get("version") != null ? lib.get("version").toString() : null;
            String ref = version != null ? name + "@" + version : name;
            if (libs.length() > 0) libs.append("', '");
            libs.append(escape(ref));
        }
        if (libs.length() > 0) {
            if (libs.indexOf("', '") >= 0) {
                out.line("@Library(['" + libs + "']) _");
            } else {
                out.line("@Library('" + libs + "') _");
            }
            out.blank();
        }
    }

    // -----------------------------------------------------------------------
    // Helpers (Groovy method definitions before pipeline block)
    // -----------------------------------------------------------------------

    private void writeHelpers(List<Map<String, Object>> helpers) {
        for (Map<String, Object> helper : helpers) {
            boolean nonCps = Boolean.TRUE.equals(helper.get("nonCPS"));
            String name = helper.get("name") != null ? helper.get("name").toString() : null;
            String body = helper.get("body") != null ? helper.get("body").toString() : "";
            if (name == null) continue;
            @SuppressWarnings("unchecked")
            List<Map<String, Object>> params =
                    helper.get("params") instanceof List ? (List<Map<String, Object>>) helper.get("params") : null;
            StringBuilder sig = new StringBuilder("def ").append(name).append("(");
            if (params != null) {
                for (int i = 0; i < params.size(); i++) {
                    Map<String, Object> p = params.get(i);
                    if (i > 0) sig.append(", ");
                    if (p.get("type") != null) sig.append(p.get("type")).append(" ");
                    sig.append(p.get("name"));
                }
            }
            sig.append(") {");
            if (nonCps) out.line("@NonCPS");
            out.line(sig.toString());
            out.indent();
            // Strip trailing newline added by YAML block scalars
            while (body.endsWith("\n")) body = body.substring(0, body.length() - 1);
            for (String line : body.split("\n", -1)) {
                out.line(line);
            }
            out.dedent();
            out.line("}");
            out.blank();
        }
    }

    // -----------------------------------------------------------------------
    // Vars: pipeline-scoped def statements (Step 16)
    // -----------------------------------------------------------------------

    private void writeVars(java.util.Map<String, Object> vars) {
        for (java.util.Map.Entry<String, Object> entry : vars.entrySet()) {
            out.line("def " + entry.getKey() + " = " + groovyValue(entry.getValue()));
        }
        out.blank();
    }

    // -----------------------------------------------------------------------
    // Commands: reusable step sequences as closures (Step 16)
    // -----------------------------------------------------------------------

    @SuppressWarnings("unchecked")
    private void writeCommands(List<Map<String, Object>> commands) {
        for (Map<String, Object> cmd : commands) {
            String name = cmd.get("name") != null ? cmd.get("name").toString() : null;
            if (name == null) continue;
            List<Map<String, Object>> inputs =
                    cmd.get("inputs") instanceof List ? (List<Map<String, Object>>) cmd.get("inputs") : null;
            // Build closure param list
            StringBuilder params = new StringBuilder();
            if (inputs != null) {
                for (int i = 0; i < inputs.size(); i++) {
                    Map<String, Object> inp = inputs.get(i);
                    if (i > 0) params.append(", ");
                    params.append(inp.get("name"));
                }
            }
            out.line("def " + name + " = { " + params + " ->");
            out.indent();
            if (cmd.get("steps") instanceof List) {
                List<?> rawSteps = (List<?>) cmd.get("steps");
                com.fasterxml.jackson.databind.ObjectMapper om = new com.fasterxml.jackson.databind.ObjectMapper(
                        new com.fasterxml.jackson.dataformat.yaml.YAMLFactory());
                for (Object rawStep : rawSteps) {
                    if (rawStep instanceof io.jenkins.plugins.pipeline_as_yaml_ng.model.step.Step) {
                        ((io.jenkins.plugins.pipeline_as_yaml_ng.model.step.Step) rawStep).accept(this);
                    } else {
                        // raw map from YAML - deserialize through StepDeserializer
                        try {
                            com.fasterxml.jackson.databind.JsonNode node = om.valueToTree(rawStep);
                            com.fasterxml.jackson.core.JsonParser jp = node.traverse(om);
                            jp.nextToken();
                            io.jenkins.plugins.pipeline_as_yaml_ng.model.step.StepDeserializer sd =
                                    new io.jenkins.plugins.pipeline_as_yaml_ng.model.step.StepDeserializer();
                            io.jenkins.plugins.pipeline_as_yaml_ng.model.step.Step s =
                                    sd.deserialize(jp, om.getDeserializationContext());
                            if (s != null) s.accept(this);
                        } catch (Exception e) {
                            out.line("// Failed to deserialize command step: " + e.getMessage());
                        }
                    }
                }
            }
            out.dedent();
            out.line("}");
            out.blank();
        }
    }

    // -----------------------------------------------------------------------
    // Properties preamble: properties([...]) before pipeline {} (Step 13)
    // -----------------------------------------------------------------------

    @SuppressWarnings("unchecked")
    private void writePropertiesPreamble(List<Map<String, Object>> props) {
        StringBuilder sb = new StringBuilder("properties([");
        boolean first = true;
        for (Map<String, Object> entry : props) {
            // Special: { script: "rawGroovy" } -> emit raw Groovy expression
            if (entry.containsKey("script")) {
                if (!first) sb.append(", ");
                sb.append(entry.get("script").toString());
                first = false;
                continue;
            }
            for (Map.Entry<String, Object> kv : entry.entrySet()) {
                if (!first) sb.append(", ");
                first = false;
                String fn = kv.getKey();
                Object val = kv.getValue();
                if (val instanceof Map) {
                    Map<String, Object> paramMap = (Map<String, Object>) val;
                    if (paramMap.isEmpty()) {
                        sb.append(fn).append("()");
                    } else {
                        // Check for nested single-key maps (e.g. logRotator: { numToKeepStr: '10' })
                        if (paramMap.size() == 1) {
                            Map.Entry<String, Object> nested = paramMap.entrySet().iterator().next();
                            if (nested.getValue() instanceof Map) {
                                // e.g. buildDiscarder: { logRotator: { numToKeepStr: '10' } }
                                sb.append(fn).append("(").append(nested.getKey()).append("(");
                                sb.append(mapToNamedParams((Map<String, Object>) nested.getValue()));
                                sb.append("))");
                                continue;
                            }
                        }
                        sb.append(fn).append("(").append(mapToNamedParams(paramMap)).append(")");
                    }
                } else if (val == null || (val instanceof Map && ((Map<?,?>) val).isEmpty())) {
                    sb.append(fn).append("()");
                } else {
                    sb.append(fn).append("(").append(groovyValue(val)).append(")");
                }
            }
        }
        sb.append("])");
        out.line(sb.toString());
        out.blank();
    }

    private String mapToNamedParams(java.util.Map<String, Object> map) {
        StringBuilder sb = new StringBuilder();
        boolean first = true;
        for (java.util.Map.Entry<String, Object> e : map.entrySet()) {
            if (!first) sb.append(", ");
            sb.append(e.getKey()).append(": ").append(groovyValue(e.getValue()));
            first = false;
        }
        return sb.toString();
    }

    // -----------------------------------------------------------------------
    // Stages
    // -----------------------------------------------------------------------

    private void writeStages(List<Stage> stages) {
        if (stages == null || stages.isEmpty()) return;
        out.openBlock("stages");
        for (Stage stage : stages) {
            writeStage(stage);
        }
        out.closeBlock();
    }

    private void writeStage(Stage stage) {
        // each: generates a .each {} loop wrapping contained stages/steps
        if (stage.getEach() != null) {
            Stage.EachDirective each = stage.getEach();
            String asVar = each.getAs() != null ? each.getAs() : "it";
            String itemsExpr = each.getItems() != null ? each.getItems().toGroovy() : "[]";
            out.line(itemsExpr + ".each { " + asVar + " ->");
            out.indent();
            if (stage.getStages() != null && !stage.getStages().isEmpty()) {
                for (Stage s : stage.getStages()) writeStage(s);
            } else if (stage.getSteps() != null && !stage.getSteps().isEmpty()) {
                out.openBlock("steps");
                for (Step step : stage.getSteps()) step.accept(this);
                out.closeBlock();
            }
            out.dedent();
            out.line("}");
            return;
        }

        out.openBlock("stage(" + quoteValue(stage.getName()) + ")");

        if (stage.getAgent() != null) {
            writeAgent(stage.getAgent());
        }

        if (stage.getWhen() != null) {
            writeWhen(stage.getWhen());
        }

        if (stage.getInput() != null) {
            writeInput(stage.getInput());
        }

        if (stage.getEnvironment() != null && !stage.getEnvironment().isEmpty()) {
            writeEnvironment(stage.getEnvironment());
        }

        if (stage.getTools() != null && !stage.getTools().isEmpty()) {
            writeTools(stage.getTools());
        }

        if (stage.getOptions() != null && !stage.getOptions().isEmpty()) {
            writeOptionsList(stage.getOptions());
        }

        boolean hasSteps = stage.getSteps() != null && !stage.getSteps().isEmpty();
        if (stage.getMatrix() != null) {
            writeMatrix(stage.getMatrix());
            // steps can coexist with matrix (e.g. matrix builds with shared steps)
        } else if (stage.getParallel() != null && !stage.getParallel().isEmpty()) {
            out.openBlock("parallel");
            for (Stage parallel : stage.getParallel()) {
                writeStage(parallel);
            }
            out.closeBlock();
            hasSteps = false;
        } else if (stage.getStages() != null && !stage.getStages().isEmpty()) {
            writeStages(stage.getStages());
            hasSteps = false;
        }
        if (hasSteps) {
            out.openBlock("steps");
            for (Step step : stage.getSteps()) {
                step.accept(this);
            }
            out.closeBlock();
        }

        if (stage.getPost() != null) {
            writePost(stage.getPost());
        }

        out.closeBlock();
    }

    // -----------------------------------------------------------------------
    // Input
    // -----------------------------------------------------------------------

    private void writeInput(InputDirective input) {
        out.openBlock("input");
        if (input.getMessage() != null) out.line("message '" + escape(input.getMessage()) + "'");
        if (input.getId() != null) out.line("id '" + escape(input.getId()) + "'");
        if (input.getOk() != null) out.line("ok '" + escape(input.getOk()) + "'");
        if (input.getSubmitter() != null) out.line("submitter '" + escape(input.getSubmitter()) + "'");
        if (input.getSubmitterParameter() != null) out.line("submitterParameter '" + escape(input.getSubmitterParameter()) + "'");
        if (input.getParameters() != null && !input.getParameters().isEmpty()) {
            writeParameters(input.getParameters());
        }
        out.closeBlock();
    }

    // -----------------------------------------------------------------------
    // Tools
    // -----------------------------------------------------------------------

    private void writeTools(List<ToolDefinition> tools) {
        out.openBlock("tools");
        for (ToolDefinition tool : tools) {
            if (tool.getToolType() != null) {
                out.line(tool.getToolType() + " '" + escape(tool.getVersion() != null ? tool.getVersion() : "") + "'");
            }
        }
        out.closeBlock();
    }

    // -----------------------------------------------------------------------
    // Matrix
    // -----------------------------------------------------------------------

    private void writeMatrix(MatrixDirective matrix) {
        out.openBlock("matrix");
        if (matrix.getAxes() != null && !matrix.getAxes().isEmpty()) {
            out.openBlock("axes");
            for (MatrixDirective.AxisContainer ac : matrix.getAxes()) {
                if (ac.getAxis() != null) {
                    out.openBlock("axis");
                    out.line("name '" + escape(ac.getAxis().getName()) + "'");
                    if (ac.getAxis().getValues() != null) {
                        String vals = ac.getAxis().getValues().stream()
                            .map(v -> "'" + escape(v) + "'")
                            .reduce((a, b) -> a + ", " + b)
                            .map(s -> "[" + s + "]")
                            .orElse("[]");
                        out.line("values " + vals);
                    }
                    out.closeBlock();
                }
            }
            out.closeBlock();
        }
        if (matrix.getExcludes() != null && !matrix.getExcludes().isEmpty()) {
            out.openBlock("excludes");
            for (MatrixDirective.ExcludeContainer ec : matrix.getExcludes()) {
                out.openBlock("exclude");
                if (ec.getExclude() != null) {
                    for (MatrixDirective.AxisContainer ac : ec.getExclude()) {
                        if (ac.getAxis() != null) {
                            out.openBlock("axis");
                            out.line("name '" + escape(ac.getAxis().getName()) + "'");
                            if (ac.getAxis().getValues() != null) {
                                String vals = ac.getAxis().getValues().stream()
                                    .map(v -> "'" + escape(v) + "'")
                                    .reduce((a, b) -> a + ", " + b)
                                    .map(s -> "[" + s + "]")
                                    .orElse("[]");
                                out.line("values " + vals);
                            }
                            out.closeBlock();
                        }
                    }
                }
                out.closeBlock();
            }
            out.closeBlock();
        }
        // Cell-level directives (GAP-L4 fix)
        if (matrix.getWhen() != null) writeWhen(matrix.getWhen());
        if (matrix.getAgent() != null) writeAgent(matrix.getAgent());
        if (matrix.getStages() != null && !matrix.getStages().isEmpty()) writeStages(matrix.getStages());
        out.closeBlock();
    }

    // -----------------------------------------------------------------------
    // When
    // -----------------------------------------------------------------------

    private void writeWhen(WhenCondition when) {
        out.openBlock("when");
        writeWhenCondition(when);
        out.closeBlock();
    }

    private void writeWhenCondition(WhenCondition when) {
        if (when.getBranch() != null) {
            out.line("branch '" + escape(when.getBranch()) + "'");
        }
        if (when.getTag() != null) {
            out.line("tag '" + escape(when.getTag()) + "'");
        }
        if (when.getExpression() != null) {
            out.line("expression { " + when.getExpression() + " }");
        }
        if (when.getChangelog() != null) {
            out.line("changelog '" + escape(when.getChangelog()) + "'");
        }
        if (when.getChangeset() != null) {
            out.line("changeset '" + escape(when.getChangeset()) + "'");
        }
        if (Boolean.TRUE.equals(when.getBuildingTag())) {
            out.line("buildingTag()");
        }
        if (Boolean.TRUE.equals(when.getIsRestartedRun())) {
            out.line("isRestartedRun()");
        }
        if (when.getTriggeredBy() != null) {
            out.line("triggeredBy '" + escape(when.getTriggeredBy()) + "'");
        }
        if (when.getChangeRequest() != null) {
            out.line("changeRequest target: '" + escape(when.getChangeRequest()) + "'");
        }
        if (when.getEquals() != null) {
            out.line("equals actual: " + groovyValue(when.getEquals().getActual()) +
                ", expected: " + groovyValue(when.getEquals().getExpected()));
        }
        if (when.getEnvironment() != null) {
            out.line("environment name: '" + escape(when.getEnvironment().getName()) +
                "', value: '" + escape(when.getEnvironment().getValue()) + "'");
        }
        if (when.getAllOf() != null) {
            out.openBlock("allOf");
            for (WhenCondition c : when.getAllOf()) writeWhenCondition(c);
            out.closeBlock();
        }
        if (when.getAnyOf() != null) {
            out.openBlock("anyOf");
            for (WhenCondition c : when.getAnyOf()) writeWhenCondition(c);
            out.closeBlock();
        }
        if (when.getNot() != null) {
            out.openBlock("not");
            writeWhenCondition(when.getNot());
            out.closeBlock();
        }
        if (Boolean.TRUE.equals(when.getBeforeAgent())) {
            out.line("beforeAgent true");
        }
        if (Boolean.TRUE.equals(when.getBeforeInput())) {
            out.line("beforeInput true");
        }
    }

    // -----------------------------------------------------------------------
    // Post
    // -----------------------------------------------------------------------

    private void writePost(Post post) {
        out.openBlock("post");
        writePostSection("always", post.getAlways());
        writePostSection("success", post.getSuccess());
        writePostSection("failure", post.getFailure());
        writePostSection("unstable", post.getUnstable());
        writePostSection("changed", post.getChanged());
        writePostSection("fixed", post.getFixed());
        writePostSection("regression", post.getRegression());
        writePostSection("aborted", post.getAborted());
        writePostSection("unsuccessful", post.getUnsuccessful());
        writePostSection("cleanup", post.getCleanup());
        out.closeBlock();
    }

    private void writePostSection(String condition, List<Step> steps) {
        if (steps == null || steps.isEmpty()) return;
        out.openBlock(condition);
        for (Step step : steps) {
            step.accept(this);
        }
        out.closeBlock();
    }

    // -----------------------------------------------------------------------
    // StepVisitor - core steps
    // -----------------------------------------------------------------------

    @Override
    public void visitSh(ShStep step) {
        String script = step.getScript();
        if (!step.isReturnStdout() && !step.isReturnStatus() && step.getLabel() == null && step.getCaptureAs() == null) {
            if (script != null && script.contains("\n")) {
                emitMultilineScript("sh", script);
            } else {
                out.line("sh " + quoteScript(script));
            }
        } else {
            StringBuilder sb = new StringBuilder();
            sb.append("sh(");
            sb.append("script: ").append(quoteScript(script));
            if (step.isReturnStdout()) sb.append(", returnStdout: true");
            if (step.isReturnStatus()) sb.append(", returnStatus: true");
            if (step.getLabel() != null) sb.append(", label: '").append(escape(step.getLabel())).append("'");
            sb.append(")");
            emitStep(step, sb.toString(), step.isReturnStdout());
        }
    }

    @Override
    public void visitBat(BatStep step) {
        String script = step.getScript();
        if (!step.isReturnStdout() && !step.isReturnStatus() && step.getCaptureAs() == null) {
            if (script != null && script.contains("\n")) {
                emitMultilineScript("bat", script);
            } else {
                out.line("bat " + quoteScript(script));
            }
        } else {
            StringBuilder sb = new StringBuilder();
            sb.append("bat(");
            sb.append("script: ").append(quoteScript(script));
            if (step.isReturnStdout()) sb.append(", returnStdout: true");
            if (step.isReturnStatus()) sb.append(", returnStatus: true");
            sb.append(")");
            emitStep(step, sb.toString(), false); // bat does not auto-trim output
        }
    }

    @Override
    public void visitEcho(EchoStep step) {
        out.line("echo " + quoteValue(step.getMessage()));
    }

    @Override
    public void visitCheckout(CheckoutStep step) {
        if (step.getClassConfig() != null) {
            out.line("checkout(" + groovyMapLiteral(step.getClassConfig()) + ")");
        } else if ("scm".equals(step.getScm()) && step.getPoll() == null && step.getChangelog() == null) {
            out.line("checkout scm");
        } else if ("scm".equals(step.getScm())) {
            StringBuilder sb = new StringBuilder("checkout(scm");
            if (step.getPoll() != null) sb.append(", poll: ").append(step.getPoll());
            if (step.getChangelog() != null) sb.append(", changelog: ").append(step.getChangelog());
            sb.append(")");
            out.line(sb.toString());
        }
    }

    @Override
    public void visitArchiveArtifacts(ArchiveArtifactsStep step) {
        StringBuilder sb = new StringBuilder("archiveArtifacts(");
        sb.append("artifacts: '").append(escape(step.getArtifacts())).append("'");
        if (step.getFingerprint() != null) sb.append(", fingerprint: " + step.getFingerprint());
        if (step.getAllowEmptyArchive() != null) sb.append(", allowEmptyArchive: " + step.getAllowEmptyArchive());
        if (step.getOnlyIfSuccessful() != null) sb.append(", onlyIfSuccessful: " + step.getOnlyIfSuccessful());
        if (step.getExcludes() != null) sb.append(", excludes: '").append(escape(step.getExcludes())).append("'");
        if (step.getCaseSensitive() != null) sb.append(", caseSensitive: " + step.getCaseSensitive());
        sb.append(")");
        out.line(sb.toString());
    }

    @Override
    public void visitJunit(JunitStep step) {
        StringBuilder sb = new StringBuilder("junit(");
        sb.append("testResults: '").append(escape(step.getTestResults())).append("'");
        if (step.getAllowEmptyResults() != null) sb.append(", allowEmptyResults: " + step.getAllowEmptyResults());
        if (step.getChecksName() != null) sb.append(", checksName: '").append(escape(step.getChecksName())).append("'");
        if (step.getKeepLongStdio() != null) sb.append(", keepLongStdio: " + step.getKeepLongStdio());
        if (step.getSkipPublishingChecks() != null) sb.append(", skipPublishingChecks: " + step.getSkipPublishingChecks());
        sb.append(")");
        out.line(sb.toString());
    }

    @Override
    public void visitStash(StashStep step) {
        StringBuilder sb = new StringBuilder("stash(");
        sb.append("name: '").append(escape(step.getName())).append("'");
        if (step.getIncludes() != null) sb.append(", includes: '").append(escape(step.getIncludes())).append("'");
        if (step.getExcludes() != null) sb.append(", excludes: '").append(escape(step.getExcludes())).append("'");
        if (step.getAllowEmpty() != null) sb.append(", allowEmpty: " + step.getAllowEmpty());
        if (step.getUseDefaultExcludes() != null) sb.append(", useDefaultExcludes: " + step.getUseDefaultExcludes());
        sb.append(")");
        out.line(sb.toString());
    }

    @Override
    public void visitUnstash(UnstashStep step) {
        out.line("unstash '" + escape(step.getName()) + "'");
    }

    @Override
    public void visitWithCredentials(WithCredentialsStep step) {
        StringBuilder bindings = new StringBuilder("[");
        if (step.getBindings() != null) {
            boolean first = true;
            for (WithCredentialsStep.Binding b : step.getBindings()) {
                if (!first) bindings.append(", ");
                first = false;
                if (b.getKind() == null) continue;
                switch (b.getKind()) {
                    case STRING ->
                        bindings.append("string(variable: '").append(escape(b.getVariable()))
                            .append("', credentialsId: '").append(escape(b.getCredentialsId())).append("')");
                    case USERNAME_PASSWORD -> {
                        bindings.append("usernamePassword(");
                        if (b.getUsernameVariable() != null) bindings.append("usernameVariable: '").append(escape(b.getUsernameVariable())).append("'");
                        if (b.getVariable() != null) bindings.append(", passwordVariable: '").append(escape(b.getVariable())).append("'");
                        if (b.getCredentialsId() != null) bindings.append(", credentialsId: '").append(escape(b.getCredentialsId())).append("'");
                        bindings.append(")");
                    }
                    case FILE ->
                        bindings.append("file(variable: '").append(escape(b.getVariable()))
                            .append("', credentialsId: '").append(escape(b.getCredentialsId())).append("')");
                    case SSH_USER_PRIVATE_KEY -> {
                        bindings.append("sshUserPrivateKey(keyFileVariable: '").append(escape(b.getVariable())).append("'");
                        if (b.getCredentialsId() != null) bindings.append(", credentialsId: '").append(escape(b.getCredentialsId())).append("'");
                        if (b.getUsernameVariable() != null) bindings.append(", usernameVariable: '").append(escape(b.getUsernameVariable())).append("'");
                        if (b.getPassphraseVariable() != null) bindings.append(", passphraseVariable: '").append(escape(b.getPassphraseVariable())).append("'");
                        bindings.append(")");
                    }
                    case CERTIFICATE -> {
                        bindings.append("certificate(credentialsId: '").append(escape(b.getCredentialsId())).append("'");
                        if (b.getKeystoreVariable() != null) bindings.append(", keystoreVariable: '").append(escape(b.getKeystoreVariable())).append("'");
                        if (b.getAliasVariable() != null) bindings.append(", aliasVariable: '").append(escape(b.getAliasVariable())).append("'");
                        if (b.getPasswordVariable() != null) bindings.append(", passwordVariable: '").append(escape(b.getPasswordVariable())).append("'");
                        bindings.append(")");
                    }
                    case USERNAME_COLON_PASSWORD ->
                        bindings.append("usernameColonPassword(credentialsId: '").append(escape(b.getCredentialsId()))
                            .append("', variable: '").append(escape(b.getVariable())).append("')");
                    default ->
                        bindings.append("string(variable: '").append(escape(b.getVariable()))
                            .append("', credentialsId: '").append(escape(b.getCredentialsId())).append("')");
                }
            }
        }
        bindings.append("]");
        out.openBlock("withCredentials(" + bindings + ")");
        if (step.getSteps() != null) {
            for (Step nested : step.getSteps()) {
                nested.accept(this);
            }
        }
        out.closeBlock();
    }

    @Override
    public void visitScript(ScriptStep step) {
        out.openBlock("script");
        if (step.getBody() != null) {
            String body = step.getBody();
            // Strip trailing newline added by YAML block scalars
            while (body.endsWith("\n")) body = body.substring(0, body.length() - 1);
            for (String line : body.split("\n", -1)) {
                out.line(line);
            }
        }
        out.closeBlock();
    }

    // -----------------------------------------------------------------------
    // Phase 1 step visitors
    // -----------------------------------------------------------------------

    @Override
    public void visitPwsh(PwshStep step) {
        String script = step.getScript();
        if (!step.isReturnStdout() && !step.isReturnStatus() && step.getLabel() == null && step.getCaptureAs() == null) {
            if (script != null && script.contains("\n")) {
                emitMultilineScript("powershell", script);
            } else {
                out.line("powershell " + quoteScript(script));
            }
        } else {
            StringBuilder sb = new StringBuilder();
            sb.append("powershell(");
            sb.append("script: ").append(quoteScript(script));
            if (step.isReturnStdout()) sb.append(", returnStdout: true");
            if (step.isReturnStatus()) sb.append(", returnStatus: true");
            if (step.getLabel() != null) sb.append(", label: '").append(escape(step.getLabel())).append("'");
            sb.append(")");
            emitStep(step, sb.toString(), false); // powershell does not auto-trim output
        }
    }

    @Override
    public void visitNode(NodeStep step) {
        String label = step.getLabel() != null ? "'" + escape(step.getLabel()) + "'" : "''";
        out.openBlock("node(" + label + ")");
        if (step.getSteps() != null) {
            for (Step s : step.getSteps()) s.accept(this);
        }
        out.closeBlock();
    }

    @Override
    public void visitDir(DirStep step) {
        out.openBlock("dir('" + escape(step.getPath()) + "')");
        if (step.getSteps() != null) {
            for (Step s : step.getSteps()) s.accept(this);
        }
        out.closeBlock();
    }

    @Override
    public void visitWs(WsStep step) {
        out.openBlock("ws('" + escape(step.getDir()) + "')");
        if (step.getSteps() != null) {
            for (Step s : step.getSteps()) s.accept(this);
        }
        out.closeBlock();
    }

    @Override
    public void visitRetry(RetryStep step) {
        out.openBlock("retry(" + step.getCount() + ")");
        if (step.getSteps() != null) {
            for (Step s : step.getSteps()) s.accept(this);
        }
        out.closeBlock();
    }

    @Override
    public void visitTimeout(TimeoutStep step) {
        StringBuilder sb = new StringBuilder("timeout(time: ").append(step.getTime());
        if (step.getUnit() != null) sb.append(", unit: '").append(step.getUnit()).append("'");
        sb.append(")");
        out.openBlock(sb.toString());
        if (step.getSteps() != null) {
            for (Step s : step.getSteps()) s.accept(this);
        }
        out.closeBlock();
    }

    @Override
    public void visitSleep(SleepStep step) {
        if (step.getUnit() != null) {
            out.line("sleep(time: " + step.getTime() + ", unit: '" + step.getUnit() + "')");
        } else {
            out.line("sleep " + step.getTime());
        }
    }

    @Override
    public void visitWithEnv(WithEnvStep step) {
        String envList = step.getVars() == null ? "[]" :
            "[" + step.getVars().stream().map(v -> "'" + escape(v) + "'").reduce((a, b) -> a + ", " + b).orElse("") + "]";
        out.openBlock("withEnv(" + envList + ")");
        if (step.getSteps() != null) {
            for (Step s : step.getSteps()) s.accept(this);
        }
        out.closeBlock();
    }

    @Override
    public void visitError(ErrorStep step) {
        out.line("error '" + escape(step.getMessage()) + "'");
    }

    @Override
    public void visitCatchError(CatchErrorStep step) {
        StringBuilder sb = new StringBuilder("catchError(");
        boolean first = true;
        if (step.getBuildResult() != null) { sb.append("buildResult: '").append(step.getBuildResult()).append("'"); first = false; }
        if (step.getStageResult() != null) { if (!first) sb.append(", "); sb.append("stageResult: '").append(step.getStageResult()).append("'"); first = false; }
        if (step.getMessage() != null) { if (!first) sb.append(", "); sb.append("message: '").append(escape(step.getMessage())).append("'"); }
        sb.append(")");
        out.openBlock(sb.toString());
        if (step.getSteps() != null) {
            for (Step s : step.getSteps()) s.accept(this);
        }
        out.closeBlock();
    }

    @Override
    public void visitDeleteDir(DeleteDirStep step) {
        out.line("deleteDir()");
    }

    @Override
    public void visitCleanWs(CleanWsStep step) {
        if (step.getDeleteDirs() != null || step.getNotFailBuild() != null) {
            StringBuilder sb = new StringBuilder("cleanWs(");
            boolean first = true;
            if (step.getDeleteDirs() != null) { sb.append("deleteDirs: ").append(step.getDeleteDirs()); first = false; }
            if (step.getNotFailBuild() != null) { if (!first) sb.append(", "); sb.append("notFailBuild: ").append(step.getNotFailBuild()); }
            sb.append(")");
            out.line(sb.toString());
        } else {
            out.line("cleanWs()");
        }
    }

    // --- SCM ---

    @Override
    public void visitGit(GitStep step) {
        if (step.getBranch() == null && step.getCredentialsId() == null
                && step.getChangelog() == null && step.getPoll() == null) {
            // Always use object form; shorthand `git 'URL'` is not representable in YAML
            out.line("git(url: '" + escape(step.getUrl()) + "')");
        } else {
            StringBuilder sb = new StringBuilder("git(url: '").append(escape(step.getUrl())).append("'");
            if (step.getBranch() != null) sb.append(", branch: '").append(escape(step.getBranch())).append("'");
            if (step.getCredentialsId() != null) sb.append(", credentialsId: '").append(escape(step.getCredentialsId())).append("'");
            if (step.getChangelog() != null) sb.append(", changelog: ").append(step.getChangelog());
            if (step.getPoll() != null) sb.append(", poll: ").append(step.getPoll());
            sb.append(")");
            out.line(sb.toString());
        }
    }

    // --- File I/O ---

    @Override
    public void visitReadFile(ReadFileStep step) {
        StringBuilder sb = new StringBuilder("readFile(file: '").append(escape(step.getFile())).append("'");
        if (step.getEncoding() != null) sb.append(", encoding: '").append(escape(step.getEncoding())).append("'");
        sb.append(")");
        emitStep(step, sb.toString());
    }

    @Override
    public void visitWriteFile(WriteFileStep step) {
        StringBuilder sb = new StringBuilder("writeFile(file: '").append(escape(step.getFile()))
            .append("', text: ").append(quoteValue(step.getText()));
        if (step.getEncoding() != null) sb.append(", encoding: '").append(escape(step.getEncoding())).append("'");
        sb.append(")");
        out.line(sb.toString());
    }

    @Override
    public void visitFileExists(FileExistsStep step) {
        emitStep(step, "fileExists('" + escape(step.getFile()) + "')");
    }

    @Override
    public void visitReadJSON(ReadJSONStep step) {
        StringBuilder sb = new StringBuilder("readJSON(");
        if (step.getFile() != null) sb.append("file: '").append(escape(step.getFile())).append("'");
        else if (step.getText() != null) sb.append("text: '").append(escape(step.getText())).append("'");
        sb.append(")");
        emitStep(step, sb.toString());
    }

    @Override
    public void visitWriteJSON(WriteJSONStep step) {
        StringBuilder sb = new StringBuilder("writeJSON(file: '").append(escape(step.getFile())).append("'");
        if (step.getJson() != null) sb.append(", json: ").append(step.getJson());
        if (step.getPretty() != null) sb.append(", pretty: ").append(step.getPretty());
        sb.append(")");
        out.line(sb.toString());
    }

    @Override
    public void visitReadYaml(ReadYamlStep step) {
        StringBuilder sb = new StringBuilder("readYaml(");
        if (step.getFile() != null) sb.append("file: '").append(escape(step.getFile())).append("'");
        else if (step.getText() != null) sb.append("text: '").append(escape(step.getText())).append("'");
        sb.append(")");
        emitStep(step, sb.toString());
    }

    @Override
    public void visitWriteYaml(WriteYamlStep step) {
        StringBuilder sb = new StringBuilder("writeYaml(file: '").append(escape(step.getFile())).append("'");
        if (step.getData() != null) sb.append(", data: ").append(step.getData());
        sb.append(")");
        out.line(sb.toString());
    }

    @Override
    public void visitReadProperties(ReadPropertiesStep step) {
        StringBuilder sb = new StringBuilder("readProperties(");
        if (step.getFile() != null) sb.append("file: '").append(escape(step.getFile())).append("'");
        else if (step.getText() != null) sb.append("text: ").append(quoteValue(step.getText()));
        sb.append(")");
        emitStep(step, sb.toString());
    }

    // --- Notifications ---

    @Override
    public void visitMail(MailStep step) {
        StringBuilder sb = new StringBuilder("mail(");
        boolean first = true;
        if (step.getTo() != null) { sb.append("to: '").append(escape(step.getTo())).append("'"); first = false; }
        if (step.getSubject() != null) { if (!first) sb.append(", "); sb.append("subject: ").append(quoteValue(step.getSubject())); first = false; }
        if (step.getBody() != null) { if (!first) sb.append(", "); sb.append("body: ").append(quoteValue(step.getBody())); first = false; }
        if (step.getCc() != null) { if (!first) sb.append(", "); sb.append("cc: '").append(escape(step.getCc())).append("'"); first = false; }
        if (step.getBcc() != null) { if (!first) sb.append(", "); sb.append("bcc: '").append(escape(step.getBcc())).append("'"); first = false; }
        if (step.getFrom() != null) { if (!first) sb.append(", "); sb.append("from: '").append(escape(step.getFrom())).append("'"); first = false; }
        if (step.getMimeType() != null) { if (!first) sb.append(", "); sb.append("mimeType: '").append(escape(step.getMimeType())).append("'"); }
        sb.append(")");
        out.line(sb.toString());
    }

    @Override
    public void visitEmailext(EmailextStep step) {
        StringBuilder sb = new StringBuilder("emailext(");
        boolean first = true;
        if (step.getTo() != null) { sb.append("to: '").append(escape(step.getTo())).append("'"); first = false; }
        if (step.getSubject() != null) { if (!first) sb.append(", "); sb.append("subject: ").append(quoteValue(step.getSubject())); first = false; }
        if (step.getBody() != null) { if (!first) sb.append(", "); sb.append("body: ").append(quoteValue(step.getBody())); first = false; }
        if (step.getAttachLog() != null) { if (!first) sb.append(", "); sb.append("attachLog: ").append(step.getAttachLog()); first = false; }
        if (step.getMimeType() != null) { if (!first) sb.append(", "); sb.append("mimeType: '").append(escape(step.getMimeType())).append("'"); }
        sb.append(")");
        out.line(sb.toString());
    }

    @Override
    public void visitSlackSend(SlackSendStep step) {
        StringBuilder sb = new StringBuilder("slackSend(");
        boolean first = true;
        if (step.getMessage() != null) { sb.append("message: ").append(quoteValue(step.getMessage())); first = false; }
        if (step.getChannel() != null) { if (!first) sb.append(", "); sb.append("channel: '").append(escape(step.getChannel())).append("'"); first = false; }
        if (step.getColor() != null) { if (!first) sb.append(", "); sb.append("color: '").append(escape(step.getColor())).append("'"); first = false; }
        if (step.getTokenCredentialId() != null) { if (!first) sb.append(", "); sb.append("tokenCredentialId: '").append(escape(step.getTokenCredentialId())).append("'"); }
        sb.append(")");
        out.line(sb.toString());
    }

    // --- Reporting ---

    @Override
    public void visitPublishHTML(PublishHTMLStep step) {
        Map<String, Object> target = step.getTarget();
        if (target == null || target.isEmpty()) {
            out.line("publishHTML(target: [:])");
            return;
        }
        out.line("publishHTML(target: [");
        out.indent();
        var sorted = new java.util.TreeMap<>(target);
        List<String> entries = new java.util.ArrayList<>();
        for (var e : sorted.entrySet()) {
            entries.add(e.getKey() + ": " + groovyValue(e.getValue()));
        }
        for (int i = 0; i < entries.size(); i++) {
            out.line(entries.get(i) + (i < entries.size() - 1 ? "," : ""));
        }
        out.dedent();
        out.line("])");
    }

    @Override
    public void visitRecordIssues(RecordIssuesStep step) {
        out.line("recordIssues(");
        out.indent();
        if (step.getAggregatingResults() != null) out.line("aggregatingResults: " + step.getAggregatingResults() + ",");
        if (step.getEnabledForFailure() != null) out.line("enabledForFailure: " + step.getEnabledForFailure() + ",");
        if (step.getTools() != null && !step.getTools().isEmpty()) {
            out.line("tools: [");
            out.indent();
            for (Map<String, Object> tool : step.getTools()) {
                new TreeMap<>(tool).forEach((k, v) -> {
                    if (v instanceof Map<?, ?> m) {
                        out.line(k + "(" + mapToGroovyParams((Map<String, Object>) m) + "),");
                    } else {
                        out.line(k + "(),");
                    }
                });
            }
            out.dedent();
            out.line("],");
        }
        out.dedent();
        out.line(")");
    }

    // --- Build ---

    @Override
    public void visitBuild(BuildStep step) {
        StringBuilder sb = new StringBuilder("build(job: '").append(escape(step.getJob())).append("'");
        if (step.getWait() != null) sb.append(", wait: ").append(step.getWait());
        if (step.getPropagate() != null) sb.append(", propagate: ").append(step.getPropagate());
        if (step.getQuietPeriod() != null) sb.append(", quietPeriod: ").append(step.getQuietPeriod());
        if (step.getParameters() != null && !step.getParameters().isEmpty()) {
            sb.append(", parameters: [");
            boolean first = true;
            for (Map<String, Object> param : step.getParameters()) {
                if (!first) sb.append(", ");
                first = false;
                new TreeMap<>(param).forEach((k, v) -> {
                    sb.append(k).append("(");
                    if (v instanceof Map<?, ?> namedArgs) {
                        @SuppressWarnings("unchecked")
                        Map<String, Object> args = (Map<String, Object>) namedArgs;
                        sb.append(mapToGroovyParams(args));
                    } else {
                        sb.append(groovyValue(v));
                    }
                    sb.append(")");
                });
            }
            sb.append("]");
        }
        sb.append(")");
        out.line(sb.toString());
    }

    @Override
    public void visitCopyArtifacts(CopyArtifactsStep step) {
        StringBuilder sb = new StringBuilder("copyArtifacts(projectName: '").append(escape(step.getProjectName())).append("'");
        if (step.getFilter() != null) sb.append(", filter: '").append(escape(step.getFilter())).append("'");
        if (step.getTarget() != null) sb.append(", target: '").append(escape(step.getTarget())).append("'");
        if (step.getFlatten() != null) sb.append(", flatten: ").append(step.getFlatten());
        if (step.getOptional() != null) sb.append(", optional: ").append(step.getOptional());
        sb.append(")");
        out.line(sb.toString());
    }

    // --- Utilities ---

    @Override
    public void visitLock(LockStep step) {
        StringBuilder sb = new StringBuilder("lock(");
        if (step.getResource() != null) sb.append("resource: '").append(escape(step.getResource())).append("'");
        else if (step.getLabel() != null) sb.append("label: '").append(escape(step.getLabel())).append("'");
        if (step.getQuantity() != null) sb.append(", quantity: ").append(step.getQuantity());
        sb.append(")");
        out.openBlock(sb.toString());
        if (step.getSteps() != null) {
            for (Step s : step.getSteps()) s.accept(this);
        }
        out.closeBlock();
    }

    @Override
    public void visitMilestone(MilestoneStep step) {
        if (step.getOrdinal() != null) {
            out.line("milestone(" + step.getOrdinal() + ")");
        } else {
            out.line("milestone()");
        }
    }

    @Override
    public void visitFingerprint(FingerprintStep step) {
        out.line("fingerprint '" + escape(step.getFilesToFingerprint()) + "'");
    }

    @Override
    public void visitUnarchive(UnarchiveStep step) {
        if (step.getMapping() != null && !step.getMapping().isEmpty()) {
            StringBuilder sb = new StringBuilder("unarchive(mapping: [");
            boolean first = true;
            for (Map.Entry<String, String> e : new TreeMap<>(step.getMapping()).entrySet()) {
                if (!first) sb.append(", ");
                first = false;
                sb.append("'").append(escape(e.getKey())).append("': '").append(escape(e.getValue())).append("'");
            }
            sb.append("])");
            out.line(sb.toString());
        } else {
            out.line("unarchive()");
        }
    }

    // --- Control flow ---

    @Override
    public void visitIf(IfStep step) {
        out.line("if (" + step.getCondition() + ") {");
        out.indent();
        if (step.getThen() != null) {
            for (Step s : step.getThen()) s.accept(this);
        }
        out.dedent();
        // elseIf chains
        if (step.getElseIf() != null) {
            for (IfStep.ElseIfClause clause : step.getElseIf()) {
                out.line("} else if (" + clause.getCondition() + ") {");
                out.indent();
                if (clause.getThen() != null) {
                    for (Step s : clause.getThen()) s.accept(this);
                }
                out.dedent();
            }
        }
        if (step.getOtherwise() != null && !step.getOtherwise().isEmpty()) {
            out.line("} else {");
            out.indent();
            for (Step s : step.getOtherwise()) s.accept(this);
            out.dedent();
        }
        out.line("}");
    }

    @Override
    public void visitTryCatch(TryCatchStep step) {
        out.line("try {");
        out.indent();
        if (step.getSteps() != null) {
            for (Step s : step.getSteps()) s.accept(this);
        }
        out.dedent();
        if (step.getCatchClause() != null) {
            String var = step.getCatchClause().getVariable() != null ? step.getCatchClause().getVariable() : "err";
            String type = step.getCatchClause().getExceptionType();
            // Emit typed catch when a type is specified: } catch (IOException e) {
            // Otherwise emit bare catch compatible with Jenkins pipeline: } catch (err) {
            String catchArg = (type != null && !type.isBlank()) ? type + " " + var : var;
            out.line("} catch (" + catchArg + ") {");
            out.indent();
            if (step.getCatchClause().getSteps() != null) {
                for (Step s : step.getCatchClause().getSteps()) s.accept(this);
            }
            out.dedent();
        }
        if (step.getFinallySteps() != null && !step.getFinallySteps().isEmpty()) {
            out.line("} finally {");
            out.indent();
            for (Step s : step.getFinallySteps()) s.accept(this);
            out.dedent();
        }
        out.line("}");
    }

    @Override
    public void visitWaitUntil(WaitUntilStep step) {
        StringBuilder sb = new StringBuilder("waitUntil(");
        boolean hasArg = false;
        if (Boolean.TRUE.equals(step.getQuiet())) {
            sb.append("quiet: true");
            hasArg = true;
        } else if (step.getQuiet() != null) {
            sb.append("quiet: false");
            hasArg = true;
        }
        if (step.getInitialRecurrencePeriod() != null) {
            if (hasArg) sb.append(", ");
            sb.append("initialRecurrencePeriod: ").append(step.getInitialRecurrencePeriod());
        }
        sb.append(")");
        out.openBlock(sb.toString());
        if (step.getCondition() != null) {
            step.getCondition().accept(this);
        }
        out.closeBlock();
    }

    @Override
    public void visitWhile(WhileStep step) {
        out.line("while (" + step.getCondition() + ") {");
        out.indent();
        if (step.getSteps() != null) {
            for (Step s : step.getSteps()) s.accept(this);
        }
        out.dedent();
        out.line("}");
    }

    @Override
    public void visitSwitch(SwitchStep step) {
        out.line("switch (" + step.getOn() + ") {");
        // Case labels at the same indent level as the switch statement (Groovy convention)
        if (step.getCases() != null) {
            for (SwitchStep.CaseClause clause : step.getCases()) {
                out.line("case '" + escape(clause.getValue()) + "':");
                boolean hasSteps = clause.getSteps() != null && !clause.getSteps().isEmpty();
                if (hasSteps) {
                    out.indent();
                    for (Step s : clause.getSteps()) s.accept(this);
                    out.line("continue".equals(clause.getTerminator()) ? "continue" : "break");
                    out.dedent();
                }
                // No steps = fall-through label: next case follows immediately, no terminator.
            }
        }
        if (step.getDefaultSteps() != null && !step.getDefaultSteps().isEmpty()) {
            out.line("default:");
            out.indent();
            for (Step s : step.getDefaultSteps()) s.accept(this);
            out.dedent();
        }
        out.line("}");
    }

    @Override
    public void visitUnstable(UnstableStep step) {
        if (step.getMessage() != null) {
            out.line("unstable('" + escape(step.getMessage()) + "')");
        } else {
            out.line("unstable()");
        }
    }

    @Override
    public void visitIsUnix(IsUnixStep step) {
        emitStep(step, "isUnix()");
    }

    @Override
    public void visitReadTrusted(ReadTrustedStep step) {
        StringBuilder sb = new StringBuilder("readTrusted(");
        if (step.getPath() != null) sb.append("'").append(escape(step.getPath())).append("'");
        if (step.getEncoding() != null) sb.append(", encoding: '").append(escape(step.getEncoding())).append("'");
        sb.append(")");
        emitStep(step, sb.toString());
    }

    @Override
    public void visitLibrary(LibraryStep step) {
        StringBuilder sb = new StringBuilder("library(");
        if (step.getIdentifier() != null) sb.append("identifier: '").append(escape(step.getIdentifier())).append("'");
        if (step.getRetriever() != null) sb.append(", retriever: ").append(step.getRetriever());
        sb.append(")");
        emitStep(step, sb.toString());
    }

    @Override
    public void visitPwd(PwdStep step) {
        String expr = Boolean.TRUE.equals(step.getTmp()) ? "pwd(tmp: true)" : (step.getTmp() != null ? "pwd(tmp: false)" : "pwd()");
        emitStep(step, expr);
    }

    @Override
    public void visitTouch(TouchStep step) {
        StringBuilder sb = new StringBuilder("touch(");
        if (step.getFile() != null) sb.append("'").append(escape(step.getFile())).append("'");
        if (step.getTimestamp() != null) sb.append(", timestamp: ").append(step.getTimestamp());
        sb.append(")");
        out.line(sb.toString());
    }

    @Override
    public void visitFindFiles(FindFilesStep step) {
        StringBuilder sb = new StringBuilder("findFiles(");
        if (step.getGlob() != null) sb.append("glob: '").append(escape(step.getGlob())).append("'");
        if (step.getExcludes() != null) {
            if (step.getGlob() != null) sb.append(", ");
            sb.append("excludes: '").append(escape(step.getExcludes())).append("'");
        }
        sb.append(")");
        emitStep(step, sb.toString());
    }

    @Override
    public void visitSha1(Sha1Step step) {
        emitStep(step, "sha1('" + escape(step.getFile()) + "')");
    }

    @Override
    public void visitSha256(Sha256Step step) {
        emitStep(step, "sha256('" + escape(step.getFile()) + "')");
    }

    @Override
    public void visitMd5(Md5Step step) {
        emitStep(step, "md5('" + escape(step.getFile()) + "')");
    }

    @Override
    public void visitZip(ZipStep step) {
        StringBuilder sb = new StringBuilder("zip(");
        if (step.getZipFile() != null) sb.append("zipFile: '").append(escape(step.getZipFile())).append("'");
        if (step.getGlob() != null) sb.append(", glob: '").append(escape(step.getGlob())).append("'");
        if (step.getDir() != null) sb.append(", dir: '").append(escape(step.getDir())).append("'");
        if (step.getArchive() != null) sb.append(", archive: " + step.getArchive());
        if (step.getOverwrite() != null) sb.append(", overwrite: " + step.getOverwrite());
        sb.append(")");
        out.line(sb.toString());
    }

    @Override
    public void visitUnzip(UnzipStep step) {
        StringBuilder sb = new StringBuilder("unzip(");
        if (step.getZipFile() != null) sb.append("zipFile: '").append(escape(step.getZipFile())).append("'");
        if (step.getDir() != null) sb.append(", dir: '").append(escape(step.getDir())).append("'");
        if (step.getGlob() != null) sb.append(", glob: '").append(escape(step.getGlob())).append("'");
        if (step.getRead() != null) sb.append(", read: " + step.getRead());
        if (step.getQuiet() != null) sb.append(", quiet: " + step.getQuiet());
        sb.append(")");
        emitStep(step, sb.toString());
    }

    @Override
    public void visitTar(TarStep step) {
        StringBuilder sb = new StringBuilder("tar(");
        if (step.getFile() != null) sb.append("file: '").append(escape(step.getFile())).append("'");
        if (step.getGlob() != null) sb.append(", glob: '").append(escape(step.getGlob())).append("'");
        if (step.getDir() != null) sb.append(", dir: '").append(escape(step.getDir())).append("'");
        if (step.getCompress() != null) sb.append(", compress: " + step.getCompress());
        if (step.getArchive() != null) sb.append(", archive: " + step.getArchive());
        if (step.getOverwrite() != null) sb.append(", overwrite: " + step.getOverwrite());
        if (step.getExcludes() != null) sb.append(", excludes: '").append(escape(step.getExcludes())).append("'");
        sb.append(")");
        out.line(sb.toString());
    }

    @Override
    public void visitUntar(UntarStep step) {
        StringBuilder sb = new StringBuilder("untar(");
        if (step.getFile() != null) sb.append("file: '").append(escape(step.getFile())).append("'");
        if (step.getDir() != null) sb.append(", dir: '").append(escape(step.getDir())).append("'");
        if (step.getGlob() != null) sb.append(", glob: '").append(escape(step.getGlob())).append("'");
        if (step.getRead() != null) sb.append(", read: " + step.getRead());
        if (step.getQuiet() != null) sb.append(", quiet: " + step.getQuiet());
        sb.append(")");
        emitStep(step, sb.toString());
    }

    @Override
    public void visitReadCsv(ReadCsvStep step) {
        StringBuilder sb = new StringBuilder("readCSV(");
        if (step.getFile() != null) sb.append("file: '").append(escape(step.getFile())).append("'");
        else if (step.getText() != null) sb.append("text: '").append(escape(step.getText())).append("'");
        if (step.getFormat() != null) sb.append(", format: '").append(escape(step.getFormat())).append("'");
        if (step.getSeparator() != null) sb.append(", separator: '").append(escape(step.getSeparator())).append("'");
        sb.append(")");
        emitStep(step, sb.toString());
    }

    @Override
    public void visitWriteCsv(WriteCsvStep step) {
        StringBuilder sb = new StringBuilder("writeCSV(");
        if (step.getFile() != null) sb.append("file: '").append(escape(step.getFile())).append("'");
        if (step.getRecords() != null) sb.append(", records: ").append(step.getRecords());
        if (step.getFormat() != null) sb.append(", format: '").append(escape(step.getFormat())).append("'");
        sb.append(")");
        out.line(sb.toString());
    }

    @Override
    public void visitReadMavenPom(ReadMavenPomStep step) {
        String file = step.getFile() != null ? "file: '" + escape(step.getFile()) + "'" : "";
        emitStep(step, "readMavenPom(" + file + ")");
    }

    @Override
    public void visitWriteMavenPom(WriteMavenPomStep step) {
        StringBuilder sb = new StringBuilder("writeMavenPom(");
        if (step.getFile() != null) sb.append("file: '").append(escape(step.getFile())).append("'");
        if (step.getModel() != null) sb.append(", model: ").append(step.getModel());
        sb.append(")");
        out.line(sb.toString());
    }

    @Override
    public void visitReadToml(ReadTomlStep step) {
        StringBuilder sb = new StringBuilder("readTOML(");
        if (step.getFile() != null) sb.append("file: '").append(escape(step.getFile())).append("'");
        else if (step.getText() != null) sb.append("text: '").append(escape(step.getText())).append("'");
        sb.append(")");
        emitStep(step, sb.toString());
    }

    @Override
    public void visitGoogleChatNotification(GoogleChatNotificationStep step) {
        StringBuilder sb = new StringBuilder("googlechatnotification(");
        if (step.getUrl() != null) sb.append("url: '").append(escape(step.getUrl())).append("'");
        if (step.getMessage() != null) sb.append(", message: '").append(escape(step.getMessage())).append("'");
        if (step.getNotifySuccess() != null) sb.append(", notifySuccess: " + step.getNotifySuccess());
        if (step.getNotifyFailure() != null) sb.append(", notifyFailure: " + step.getNotifyFailure());
        if (step.getNotifyUnstable() != null) sb.append(", notifyUnstable: " + step.getNotifyUnstable());
        if (step.getNotifyAborted() != null) sb.append(", notifyAborted: " + step.getNotifyAborted());
        if (step.getNotifyBackToNormal() != null) sb.append(", notifyBackToNormal: " + step.getNotifyBackToNormal());
        sb.append(")");
        out.line(sb.toString());
    }

    @Override
    public void visitOffice365ConnectorSend(Office365ConnectorSendStep step) {
        StringBuilder sb = new StringBuilder("office365ConnectorSend(");
        if (step.getWebhookUrl() != null) sb.append("webhookUrl: '").append(escape(step.getWebhookUrl())).append("'");
        if (step.getMessage() != null) sb.append(", message: '").append(escape(step.getMessage())).append("'");
        if (step.getStatus() != null) sb.append(", status: '").append(escape(step.getStatus())).append("'");
        if (step.getColor() != null) sb.append(", color: '").append(escape(step.getColor())).append("'");
        sb.append(")");
        out.line(sb.toString());
    }

    @Override
    public void visitRecordCoverage(RecordCoverageStep step) {
        // Emit as a named-param call; tools/qualityGates are complex nested objects - pass as raw JSON
        StringBuilder sb = new StringBuilder("recordCoverage(");
        if (step.getTools() != null) sb.append("tools: ").append(step.getTools());
        if (step.getQualityGates() != null) sb.append(", qualityGates: ").append(step.getQualityGates());
        if (step.getSourceCodeRetention() != null) sb.append(", sourceCodeRetention: '").append(escape(step.getSourceCodeRetention())).append("'");
        if (step.getSkipPublishingChecks() != null) sb.append(", skipPublishingChecks: " + step.getSkipPublishingChecks());
        if (step.getChecksName() != null) sb.append(", checksName: '").append(escape(step.getChecksName())).append("'");
        sb.append(")");
        out.line(sb.toString());
    }

    @Override
    public void visitPublishChecks(PublishChecksStep step) {
        StringBuilder sb = new StringBuilder("publishChecks(");
        if (step.getName() != null) sb.append("name: '").append(escape(step.getName())).append("'");
        if (step.getTitle() != null) sb.append(", title: '").append(escape(step.getTitle())).append("'");
        if (step.getSummary() != null) sb.append(", summary: '").append(escape(step.getSummary())).append("'");
        if (step.getText() != null) sb.append(", text: '").append(escape(step.getText())).append("'");
        if (step.getStatus() != null) sb.append(", status: '").append(step.getStatus()).append("'");
        if (step.getConclusion() != null) sb.append(", conclusion: '").append(step.getConclusion()).append("'");
        if (step.getDetailsURL() != null) sb.append(", detailsURL: '").append(escape(step.getDetailsURL())).append("'");
        sb.append(")");
        out.line(sb.toString());
    }

    @Override
    public void visitWaitForBuild(WaitForBuildStep step) {
        StringBuilder sb = new StringBuilder("waitForBuild(");
        if (step.getRunId() != null) sb.append("runId: '").append(escape(step.getRunId())).append("'");
        if (step.getPropagate() != null) sb.append(", propagate: ").append(step.getPropagate());
        sb.append(")");
        emitStep(step, sb.toString());
    }

    @Override
    public void visitBuildName(BuildNameStep step) {
        if (step.getName() != null) {
            out.line("buildName " + quoteValue(step.getName()));
        }
    }

    @Override
    public void visitBuildDescription(BuildDescriptionStep step) {
        if (step.getDescription() != null) {
            out.line("buildDescription " + quoteValue(step.getDescription()));
        }
    }

    @Override
    public void visitWarnError(WarnErrorStep step) {
        StringBuilder sb = new StringBuilder("warnError(");
        if (step.getMessage() != null) sb.append("'").append(escape(step.getMessage())).append("'");
        if (Boolean.FALSE.equals(step.getCatchInterruptions())) sb.append(", catchInterruptions: false");
        sb.append(")");
        emitWrapperBlock(sb.toString(), step.getSteps());
    }

    @Override
    public void visitSshAgent(SshAgentStep step) {
        StringBuilder sb = new StringBuilder("sshagent(");
        if (step.getCredentials() != null && !step.getCredentials().isEmpty()) {
            sb.append("[");
            for (int i = 0; i < step.getCredentials().size(); i++) {
                if (i > 0) sb.append(", ");
                sb.append("'").append(escape(step.getCredentials().get(i))).append("'");
            }
            sb.append("]");
        }
        if (step.getIgnoreMissing() != null) sb.append(", ignoreMissing: " + step.getIgnoreMissing());
        sb.append(")");
        emitWrapperBlock(sb.toString(), step.getSteps());
    }

    @Override
    public void visitConfigFileProvider(ConfigFileProviderStep step) {
        StringBuilder sb = new StringBuilder("configFileProvider([");
        if (step.getManagedFiles() != null) {
            for (int i = 0; i < step.getManagedFiles().size(); i++) {
                ConfigFileProviderStep.ConfigFile cf = step.getManagedFiles().get(i);
                if (i > 0) sb.append(", ");
                sb.append("configFile(fileId: '").append(escape(cf.getFileId())).append("'");
                if (cf.getTargetLocation() != null) sb.append(", targetLocation: '").append(escape(cf.getTargetLocation())).append("'");
                if (cf.getVariable() != null) sb.append(", variable: '").append(escape(cf.getVariable())).append("'");
                if (cf.getReplaceTokens() != null) sb.append(", replaceTokens: " + cf.getReplaceTokens());
                sb.append(")");
            }
        }
        sb.append("])");
        emitWrapperBlock(sb.toString(), step.getSteps());
    }

    @Override
    public void visitAnsiColor(AnsiColorStep step) {
        String colorMap = step.getColorMapName() != null ? "'" + escape(step.getColorMapName()) + "'" : "'xterm'";
        emitWrapperBlock("ansiColor(" + colorMap + ")", step.getSteps());
    }

    @Override
    public void visitTimestamps(TimestampsStep step) {
        emitWrapperBlock("timestamps", step.getSteps());
    }

    @Override
    public void visitWithMaven(WithMavenStep step) {
        StringBuilder sb = new StringBuilder("withMaven(");
        boolean first = true;
        if (step.getMaven() != null) { sb.append("maven: '").append(escape(step.getMaven())).append("'"); first = false; }
        if (step.getJdk() != null) { if (!first) sb.append(", "); sb.append("jdk: '").append(escape(step.getJdk())).append("'"); first = false; }
        if (step.getMavenSettingsConfig() != null) { if (!first) sb.append(", "); sb.append("mavenSettingsConfig: '").append(escape(step.getMavenSettingsConfig())).append("'"); first = false; }
        if (step.getGlobalMavenSettingsConfig() != null) { if (!first) sb.append(", "); sb.append("globalMavenSettingsConfig: '").append(escape(step.getGlobalMavenSettingsConfig())).append("'"); first = false; }
        if (step.getMavenLocalRepo() != null) { if (!first) sb.append(", "); sb.append("mavenLocalRepo: '").append(escape(step.getMavenLocalRepo())).append("'"); }
        sb.append(")");
        emitWrapperBlock(sb.toString(), step.getSteps());
    }

    @Override
    public void visitWithSonarQubeEnv(WithSonarQubeEnvStep step) {
        String name = step.getInstallationName() != null ? "'" + escape(step.getInstallationName()) + "'" : "";
        emitWrapperBlock("withSonarQubeEnv(" + name + ")", step.getSteps());
    }

    @Override
    public void visitWaitForQualityGate(WaitForQualityGateStep step) {
        StringBuilder sb = new StringBuilder("waitForQualityGate(");
        if (step.getAbortPipeline() != null) sb.append("abortPipeline: ").append(step.getAbortPipeline());
        if (step.getWebhookSecretId() != null) sb.append(", webhookSecretId: '").append(escape(step.getWebhookSecretId())).append("'");
        sb.append(")");
        emitStep(step, sb.toString());
    }

    @Override
    public void visitWithDockerContainer(WithDockerContainerStep step) {
        StringBuilder sb = new StringBuilder("docker.image('").append(escape(step.getImage())).append("').inside(");
        if (step.getArgs() != null) sb.append("'").append(escape(step.getArgs())).append("'");
        sb.append(")");
        emitWrapperBlock(sb.toString(), step.getSteps());
    }

    @Override
    public void visitWithDockerRegistry(WithDockerRegistryStep step) {
        StringBuilder sb = new StringBuilder("withDockerRegistry(registry: [url: '")
            .append(escape(step.getUrl() != null ? step.getUrl() : "")).append("'");
        if (step.getCredentialsId() != null) sb.append(", credentialsId: '").append(escape(step.getCredentialsId())).append("'");
        sb.append("])");
        emitWrapperBlock(sb.toString(), step.getSteps());
    }

    @Override
    public void visitWithChecks(WithChecksStep step) {
        String name = step.getName() != null ? "'" + escape(step.getName()) + "'" : "''";
        emitWrapperBlock("withChecks(" + name + ")", step.getSteps());
    }

    @Override
    public void visitContainer(ContainerStep step) {
        String name = step.getName() != null ? "'" + escape(step.getName()) + "'" : "''";
        emitWrapperBlock("container(" + name + ")", step.getSteps());
    }

    @Override
    public void visitPodTemplate(PodTemplateStep step) {
        StringBuilder sb = new StringBuilder("podTemplate(");
        boolean first = true;
        if (step.getLabel() != null) { sb.append("label: '").append(escape(step.getLabel())).append("'"); first = false; }
        if (step.getDefaultContainer() != null) { if (!first) sb.append(", "); sb.append("defaultContainer: '").append(escape(step.getDefaultContainer())).append("'"); first = false; }
        if (step.getInheritFrom() != null) { if (!first) sb.append(", "); sb.append("inheritFrom: '").append(escape(step.getInheritFrom())).append("'"); first = false; }
        if (step.getCloud() != null) { if (!first) sb.append(", "); sb.append("cloud: '").append(escape(step.getCloud())).append("'"); first = false; }
        if (step.getNamespace() != null) { if (!first) sb.append(", "); sb.append("namespace: '").append(escape(step.getNamespace())).append("'"); first = false; }
        if (step.getYaml() != null) {
            // Multi-line YAML: emit as triple-quoted string
            if (!first) sb.append(", ");
            sb.append("yaml: '''\n").append(step.getYaml()).append("'''");
        }
        sb.append(")");
        emitWrapperBlock(sb.toString(), step.getSteps());
    }

    @Override
    public void visitWrap(WrapStep step) {
        StringBuilder sb = new StringBuilder("wrap([$class: '").append(escape(step.getWrapperClass())).append("'");
        if (step.getParams() != null) {
            for (Map.Entry<String, Object> e : step.getParams().entrySet()) {
                sb.append(", ").append(e.getKey()).append(": ").append(groovyValue(e.getValue()));
            }
        }
        sb.append("])");
        emitWrapperBlock(sb.toString(), step.getSteps());
    }

    @Override
    public void visitEach(EachStep step) {
        String as = step.getAs() != null ? step.getAs() : "it";
        String items = step.getItems() != null ? step.getItems().toGroovy() : "[]";
        out.line(items + ".each { " + as + " ->");
        out.indent();
        if (step.getSteps() != null) {
            for (Step s : step.getSteps()) s.accept(this);
        }
        out.dedent();
        out.line("}");
    }

    @SuppressWarnings("unchecked")
    @Override
    public void visitGeneric(GenericStep step) {
        Object raw = step.getRawValue();
        if (raw == null) {
            out.line(step.getStepName() + "()");
        } else if (raw instanceof String s) {
            out.line(step.getStepName() + " " + quoteValue(s));
        } else if (raw instanceof Boolean || raw instanceof Number) {
            out.line(step.getStepName() + "(" + raw + ")");
        } else if (raw instanceof Map<?, ?> map) {
            Map<String, Object> m = (Map<String, Object>) map;
            if (m.containsKey("$class")) {
                // $class-based config: emit as a Groovy map literal argument
                out.line(step.getStepName() + "(" + groovyMapLiteral(m) + ")");
            } else {
                out.line(step.getStepName() + "(" + mapToNamedParams(m) + ")");
            }
        } else if (raw instanceof List<?> list) {
            out.line(step.getStepName() + "(" + groovyListLiteral(list) + ")");
        } else {
            out.line(step.getStepName() + "(" + groovyValue(raw) + ")");
        }
    }

    // -----------------------------------------------------------------------
    // Helpers
    // -----------------------------------------------------------------------

    /**
     * Escapes single quotes for Groovy string literals.
     * The value is embedded inside single-quoted Groovy strings.
     */
    private String escape(String value) {
        if (value == null) return "";
        return value.replace("\\", "\\\\").replace("'", "\\'");
    }

    /**
     * Escapes double quotes for Groovy GString literals.
     * Also encodes actual newlines as {@code \n} so the output stays on one line.
     */
    private String escapeDouble(String value) {
        if (value == null) return "";
        return value.replace("\\", "\\\\").replace("\"", "\\\"")
                    .replace("\r\n", "\\n").replace("\n", "\\n").replace("\r", "");
    }

    /**
     * Returns true if the value contains {@code ${...}} expressions that need
     * Groovy GString interpolation (e.g. {@code ${params.FOO}}, {@code ${env.BUILD_NUMBER}}).
     */
    private boolean needsGString(String value) {
        return value != null && value.contains("${");
    }

    /**
     * Quotes a value as a Groovy string literal.
     * Uses double quotes when the value contains {@code ${...}} (GString interpolation needed)
     * or when the value contains single quotes (avoids escaped \'... in output).
     * Uses single quotes otherwise. Actual newlines are encoded as {@code \n}.
     */
    private String quoteValue(String value) {
        if (value == null) return "''";
        if (needsGString(value) || value.contains("'")) return "\"" + escapeDouble(value) + "\"";
        // Encode actual newlines as \n for single-quoted strings
        String safe = escape(value).replace("\r\n", "\\n").replace("\n", "\\n").replace("\r", "");
        return "'" + safe + "'";
    }

    /**
     * Returns a quoted Groovy string literal for a script value.
     * Uses triple-quoted strings when the value contains newlines.
     * Uses double quotes when {@code ${...}} expressions are present.
     */
    private String quoteScript(String value) {
        if (value == null) return "''";
        if (value.contains("\n")) {
            if (needsGString(value)) {
                String escaped = value.replace("\"\"\"", "\\\"\\\"\\\"");
                return "\"\"\"" + escaped + "\"\"\"";
            }
            String escaped = value.replace("'''", "\\'\\'\\'");
            return "'''" + escaped + "'''";
        }
        return quoteValue(value);
    }

    /**
     * Emits a multiline script step with properly indented content.
     * Uses triple-quoted string with {@code .stripIndent()} so the generated
     * Groovy stays visually indented while preserving the literal script content.
     */
    private void emitMultilineScript(String stepName, String script) {
        boolean gstring = needsGString(script);
        String quote = gstring ? "\"\"\"" : "'''";
        String escaped = gstring
                ? script.replace("\"\"\"", "\\\"\\\"\\\"")
                : script.replace("'''", "\\'\\'\\'");
        // Strip trailing newline; the newline before closing quotes restores it.
        if (escaped.endsWith("\n")) {
            escaped = escaped.substring(0, escaped.length() - 1);
        }
        out.line(stepName + " " + quote);
        out.indent();
        for (String line : escaped.split("\n", -1)) {
            out.line(line);
        }
        out.dedent();
        out.line(quote + ".stripIndent()");
    }

    /**
     * Emits a step expression, wrapping it as {@code def NAME = expr.trim()} when
     * the step's {@code as:} field is set. Call this instead of {@code out.line(expr)}
     * for every visit method that can return a value.
     *
     * @param step the step (checked for {@code captureAs})
     * @param expr the Groovy expression for the step call (e.g. {@code sh(script: 'cmd')})
     * @param trim whether to append {@code .trim()} for string-returning steps (e.g. sh returnStdout)
     */
    private void emitStep(Step step, String expr, boolean trim) {
        if (step.getCaptureAs() != null) {
            String rhs = trim ? expr + ".trim()" : expr;
            out.line("def " + step.getCaptureAs() + " = " + rhs);
        } else {
            out.line(expr);
        }
    }

    /** Convenience overload - no trim. */
    private void emitStep(Step step, String expr) {
        emitStep(step, expr, false);
    }

    /**
     * Emits a wrapper block: {@code header { nestedSteps }}.
     * Reduces duplication across 13+ wrapper step visitors.
     */
    private void emitWrapperBlock(String header, List<Step> steps) {
        out.line(header + " {");
        out.indent();
        if (steps != null) {
            for (Step s : steps) s.accept(this);
        }
        out.dedent();
        out.line("}");
    }

    @SuppressWarnings("unchecked")
    private String groovyValue(Object value) {
        if (value == null) return "null";
        if (value instanceof String s) return quoteValue(s);
        if (value instanceof Boolean || value instanceof Number) return value.toString();
        if (value instanceof Map<?, ?> map) return groovyMapLiteral((Map<String, Object>) map);
        if (value instanceof List<?> list) return groovyListLiteral(list);
        return quoteValue(value.toString());
    }

    @SuppressWarnings("unchecked")
    private String groovyMapLiteral(Map<String, Object> map) {
        StringBuilder sb = new StringBuilder("[");
        boolean first = true;
        for (Map.Entry<String, Object> e : map.entrySet()) {
            if (!first) sb.append(", ");
            first = false;
            String key = e.getKey();
            // Quote keys that start with $ or contain non-identifier characters
            if (key.startsWith("$") || key.contains("-")) {
                sb.append("'").append(escape(key)).append("'");
            } else {
                sb.append(key);
            }
            sb.append(": ").append(groovyValue(e.getValue()));
        }
        sb.append("]");
        return sb.toString();
    }

    private String groovyListLiteral(List<?> list) {
        StringBuilder sb = new StringBuilder("[");
        boolean first = true;
        for (Object item : list) {
            if (!first) sb.append(", ");
            first = false;
            sb.append(groovyValue(item));
        }
        sb.append("]");
        return sb.toString();
    }

    private String optionalParam(String key, String value) {
        if (value == null) return "";
        return ", " + key + ": '" + escape(value) + "'";
    }

    private String mapToGroovyParams(Map<String, Object> map) {
        StringBuilder sb = new StringBuilder();
        new TreeMap<>(map).forEach((k, v) -> {
            if (sb.length() > 0) sb.append(", ");
            sb.append(k).append(": ").append(groovyValue(v));
        });
        return sb.toString();
    }
}
