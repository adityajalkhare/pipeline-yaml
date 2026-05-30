package io.jenkins.plugins.pipeline.yaml.converter.forward;

import io.jenkins.plugins.pipeline.yaml.converter.IndentedWriter;
import io.jenkins.plugins.pipeline.yaml.model.*;
import io.jenkins.plugins.pipeline.yaml.model.agent.Agent;
import io.jenkins.plugins.pipeline.yaml.model.input.InputDirective;
import io.jenkins.plugins.pipeline.yaml.model.matrix.MatrixDirective;
import io.jenkins.plugins.pipeline.yaml.model.option.PipelineOption;
import io.jenkins.plugins.pipeline.yaml.model.parameter.ParameterDefinition;
import io.jenkins.plugins.pipeline.yaml.model.post.Post;
import io.jenkins.plugins.pipeline.yaml.model.step.Step;
import io.jenkins.plugins.pipeline.yaml.model.step.StepVisitor;
import io.jenkins.plugins.pipeline.yaml.model.step.control.EachStep;
import io.jenkins.plugins.pipeline.yaml.model.step.control.IfStep;
import io.jenkins.plugins.pipeline.yaml.model.step.control.SwitchStep;
import io.jenkins.plugins.pipeline.yaml.model.step.control.TryCatchStep;
import io.jenkins.plugins.pipeline.yaml.model.step.control.WhileStep;
import io.jenkins.plugins.pipeline.yaml.model.step.generic.GenericStep;
import io.jenkins.plugins.pipeline.yaml.model.tool.ToolDefinition;
import io.jenkins.plugins.pipeline.yaml.model.trigger.TriggerDefinition;
import io.jenkins.plugins.pipeline.yaml.model.when.WhenCondition;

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
public class DeclarativeForwardConverter implements StepVisitor {

    IndentedWriter out;

    /** True while emitting code inside a {@code script {}} block (or inside a command closure).
     *  Used to avoid redundant {@code script {}} nesting. */
    boolean inScriptBlock;

    /** True when this emitter is being used for scripted pipeline generation (not declarative). */
    boolean scriptedPipelineMode;

    /** Names of command closures defined by {@code commands:}. Calls to these need {@code script {}}. */
    final java.util.Set<String> commandNames = new java.util.HashSet<>();

    /**
     * Initializes this emitter for use by an external converter (e.g. ScriptedForwardConverter).
     */
    void initEmitter(IndentedWriter writer, boolean scriptMode, PipelineRoot root) {
        this.out = writer;
        this.inScriptBlock = scriptMode;
        this.scriptedPipelineMode = scriptMode;
        this.commandNames.clear();
        if (root.getCommands() != null) {
            for (Map<String, Object> cmd : root.getCommands()) {
                Object name = cmd.get("name");
                if (name != null) commandNames.add(name.toString());
            }
        }
    }

    /**
     * Writes the common preamble (vars, commands, properties) shared by both
     * declarative and scripted converters.
     */
    void writeSharedPreamble(PipelineRoot root) {
        if (root.getVars() != null && !root.getVars().isEmpty()) {
            writeVars(root.getVars());
        }
        if (root.getCommands() != null && !root.getCommands().isEmpty()) {
            writeCommands(root.getCommands());
        }
        if (root.getPropertiesPreamble() != null && !root.getPropertiesPreamble().isEmpty()) {
            writePropertiesPreamble(root.getPropertiesPreamble());
        }
    }

    public String generate(PipelineRoot root) {
        StringWriter sw = new StringWriter();
        out = new IndentedWriter(new PrintWriter(sw));
        inScriptBlock = false;
        commandNames.clear();
        if (root.getCommands() != null) {
            for (Map<String, Object> cmd : root.getCommands()) {
                Object name = cmd.get("name");
                if (name != null) commandNames.add(name.toString());
            }
        }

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
        String groovy = sw.toString();
        // vars: entries become top-level `def varName = ...` in Groovy.
        // YAML authors reference them as ${vars.varName} but Groovy sees
        // them as plain bindings, so strip the `vars.` prefix.
        groovy = groovy.replace("${vars.", "${");
        return groovy;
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
            case LABEL -> out.line("agent { label " + quoteValue(agent.getLabel()) + " }");
            case NODE -> {
                out.openBlock("agent");
                out.openBlock("node");
                if (agent.getNode() != null && agent.getNode().getLabel() != null) {
                    out.line("label " + quoteValue(agent.getNode().getLabel()));
                }
                if (agent.getNode() != null && agent.getNode().getCustomWorkspace() != null) {
                    out.line("customWorkspace " + quoteValue(agent.getNode().getCustomWorkspace()));
                }
                out.closeBlock();
                out.closeBlock();
            }
            case DOCKER -> {
                out.openBlock("agent");
                out.openBlock("docker");
                var docker = agent.getDocker();
                if (docker.getImage() != null) out.line("image " + quoteValue(docker.getImage()));
                if (docker.getLabel() != null) out.line("label " + quoteValue(docker.getLabel()));
                if (docker.getArgs() != null) out.line("args " + quoteValue(docker.getArgs()));
                if (docker.getRegistryUrl() != null) out.line("registryUrl " + quoteValue(docker.getRegistryUrl()));
                if (docker.getRegistryCredentialsId() != null) out.line("registryCredentialsId " + quoteValue(docker.getRegistryCredentialsId()));
                if (docker.getAlwaysPull() != null) out.line("alwaysPull " + docker.getAlwaysPull());
                if (docker.getReuseNode() != null) out.line("reuseNode " + docker.getReuseNode());
                out.closeBlock();
                out.closeBlock();
            }
            case DOCKERFILE -> {
                out.openBlock("agent");
                out.openBlock("dockerfile");
                var df = agent.getDockerfile();
                if (df.getFilename() != null) out.line("filename " + quoteValue(df.getFilename()));
                if (df.getDir() != null) out.line("dir " + quoteValue(df.getDir()));
                if (df.getLabel() != null) out.line("label " + quoteValue(df.getLabel()));
                if (df.getAdditionalBuildArgs() != null) out.line("additionalBuildArgs " + quoteValue(df.getAdditionalBuildArgs()));
                if (df.getArgs() != null) out.line("args " + quoteValue(df.getArgs()));
                out.closeBlock();
                out.closeBlock();
            }
            case KUBERNETES -> {
                out.openBlock("agent");
                out.openBlock("kubernetes");
                var k8s = agent.getKubernetes();
                emitStringField("label", k8s.getLabel());
                emitStringField("defaultContainer", k8s.getDefaultContainer());
                emitStringField("inheritFrom", k8s.getInheritFrom());
                emitStringField("namespace", k8s.getNamespace());
                emitStringField("cloud", k8s.getCloud());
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
            case UNKNOWN -> {
                // Pitfall #92 passthrough: regenerate `agent { <type>(props...) }` (or block-form
                // with named args) for plugin-contributed agent types not in the typed enum
                // (ec2, crumb, ...). Block form is preferred to match Groovy declarative agent
                // shape; fall back to call form when no props.
                String type = agent.getUnknownType() == null ? "agent" : agent.getUnknownType();
                java.util.Map<String, Object> props = agent.getUnknownProps();
                out.openBlock("agent");
                if (props == null || props.isEmpty()) {
                    out.line(type + "()");
                } else if (props.size() == 1 && props.containsKey("value")) {
                    out.line(type + " " + formatGroovyValue(props.get("value")));
                } else {
                    out.openBlock(type);
                    for (java.util.Map.Entry<String, Object> e : props.entrySet()) {
                        out.line(e.getKey() + " " + formatGroovyValue(e.getValue()));
                    }
                    out.closeBlock();
                }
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
                if (opt.getNumToKeep() != null || opt.getDaysToKeep() != null
                        || opt.getArtifactNumToKeep() != null || opt.getArtifactDaysToKeep() != null) {
                    StringBuilder sb = new StringBuilder("buildDiscarder(logRotator(");
                    boolean first = true;
                    if (opt.getNumToKeep() != null) { sb.append("numToKeepStr: '").append(opt.getNumToKeep()).append("'"); first = false; }
                    if (opt.getDaysToKeep() != null) { if (!first) sb.append(", "); sb.append("daysToKeepStr: '").append(opt.getDaysToKeep()).append("'"); first = false; }
                    if (opt.getArtifactNumToKeep() != null) { if (!first) sb.append(", "); sb.append("artifactNumToKeepStr: '").append(opt.getArtifactNumToKeep()).append("'"); first = false; }
                    if (opt.getArtifactDaysToKeep() != null) { if (!first) sb.append(", "); sb.append("artifactDaysToKeepStr: '").append(opt.getArtifactDaysToKeep()).append("'"); }
                    sb.append("))");
                    out.line(sb.toString());
                }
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
            case UNKNOWN -> {
                // Pitfall #92 passthrough: regenerate `<type>(props...)` for plugin-contributed
                // option types not in the typed enum (lock, disableRestartFromStage, ...).
                String type = opt.getUnknownType() == null ? "option" : opt.getUnknownType();
                java.util.Map<String, Object> props = opt.getUnknownProps();
                if (props == null || props.isEmpty()) {
                    // Bare option (e.g. `disableRestartFromStage()`).
                    out.line(type + "()");
                } else if (props.size() == 1 && props.containsKey("value")) {
                    out.line(type + "(" + formatGroovyValue(props.get("value")) + ")");
                } else {
                    StringBuilder sb = new StringBuilder(type).append('(');
                    boolean first = true;
                    for (java.util.Map.Entry<String, Object> e : props.entrySet()) {
                        if (!first) sb.append(", ");
                        first = false;
                        sb.append(e.getKey()).append(": ").append(formatGroovyValue(e.getValue()));
                    }
                    sb.append(')');
                    out.line(sb.toString());
                }
            }
            default -> { } // unknown option - skip
        }
    }

    // -----------------------------------------------------------------------
    // Environment
    // -----------------------------------------------------------------------

    private void writeEnvironment(Map<String, Object> env) {
        out.openBlock("environment");
        // R1: must preserve YAML insertion order. Jackson deserializes into LinkedHashMap;
        // alphabetizing breaks GString chains where one var references another (e.g.
        // BAR = "${FOO}_x" must come AFTER FOO = "abc"). Iterate the map directly.
        env.forEach((key, value) -> {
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
                case UNKNOWN -> {
                    // GAP-AST-PARAMETER-LINKEDHASH: regenerate `<type>(key: val, ...)` from
                    // the raw inner property map captured at parse time. Preserves unknown
                    // plugin parameter types (separator, cascadeChoiceParameter, ...) round-trip.
                    String type = param.getUnknownType() == null ? "param" : param.getUnknownType();
                    StringBuilder sb = new StringBuilder(type).append('(');
                    java.util.Map<String, Object> props = param.getUnknownProps();
                    if (props != null) {
                        boolean first = true;
                        for (java.util.Map.Entry<String, Object> e : props.entrySet()) {
                            if (!first) sb.append(", ");
                            first = false;
                            sb.append(e.getKey()).append(": ").append(formatGroovyValue(e.getValue()));
                        }
                    }
                    sb.append(')');
                    out.line(sb.toString());
                }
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
                case UNKNOWN -> {
                    // Pitfall #92 passthrough: regenerate `<type>(props...)` for plugin-contributed
                    // trigger types not in the typed enum (gitlabPush, bitbucketPush, ...).
                    String type = t.getUnknownType() == null ? "trigger" : t.getUnknownType();
                    java.util.Map<String, Object> props = t.getUnknownProps();
                    if (props != null && props.size() == 1 && props.containsKey("value")) {
                        // Scalar-form input: emit as `type(value)` not `type(value: ...)`.
                        out.line(type + "(" + formatGroovyValue(props.get("value")) + ")");
                    } else {
                        StringBuilder sb = new StringBuilder(type).append('(');
                        if (props != null) {
                            boolean first = true;
                            for (java.util.Map.Entry<String, Object> e : props.entrySet()) {
                                if (!first) sb.append(", ");
                                first = false;
                                sb.append(e.getKey()).append(": ").append(formatGroovyValue(e.getValue()));
                            }
                        }
                        sb.append(')');
                        out.line(sb.toString());
                    }
                }
            }
        }
        out.closeBlock();
    }

    // -----------------------------------------------------------------------
    // Libraries  (@Library annotation, before pipeline block)
    // -----------------------------------------------------------------------

    void writeLibraries(List<Map<String, Object>> libraries) {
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

    void writeHelpers(List<Map<String, Object>> helpers) {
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

    void writeVars(java.util.Map<String, Object> vars) {
        for (java.util.Map.Entry<String, Object> entry : vars.entrySet()) {
            // Phase 1.5 step 1.5.4: when the value is a String that is clearly Groovy
            // source (contains newlines, or starts with `[`/`{`/`(`, or is a method-call
            // expression like `foo.bar(...)`), emit it verbatim rather than re-quoting
            // it as a string literal. The forward direction captures multi-line collection
            // literals, GStrings, and method calls into a `vars: name: |` block scalar
            // exactly so the reverse can re-emit `def name = <source>` byte-identical.
            Object value = entry.getValue();
            String groovyRhs = (value instanceof String s && looksLikeGroovyExpression(s))
                    ? s.trim()
                    : groovyValue(value);
            // Multi-line RHS: keep line breaks so the original layout survives.
            if (groovyRhs.contains("\n")) {
                String[] split = groovyRhs.split("\n", -1);
                out.line("def " + entry.getKey() + " = " + split[0]);
                for (int i = 1; i < split.length; i++) {
                    out.line(split[i]);
                }
            } else {
                out.line("def " + entry.getKey() + " = " + groovyRhs);
            }
        }
        out.blank();
    }

    /**
     * Phase 1.5 step 1.5.4: heuristic to decide whether a YAML scalar value should be
     * emitted as a verbatim Groovy expression instead of as a Groovy string literal.
     * True when the trimmed string starts with `[`, `{`, `(`, contains a newline,
     * or matches a method-call shape (`identifier.identifier(`). This mirrors how
     * the forward converter promotes complex `def NAME = ...` RHS into a `|` scalar.
     */
    private static boolean looksLikeGroovyExpression(String s) {
        if (s == null || s.isEmpty()) return false;
        String t = s.trim();
        if (t.contains("\n")) return true;
        char c = t.charAt(0);
        if (c == '[' || c == '{' || c == '(') return true;
        // method call (e.g. `['a','b'].join('\n')`) or qualified ref (`Constants.X.toMap()`).
        // Single-quote / double-quote prefixed strings are NOT expressions; they're literals.
        if (c == '\'' || c == '"') return false;
        // Bare identifier path with parens or dots: treat as expression.
        if (t.matches("[A-Za-z_$][A-Za-z0-9_$.]*\\s*[(.].*")) return true;
        return false;
    }

    // -----------------------------------------------------------------------
    // Commands: reusable step sequences as closures (Step 16)
    // -----------------------------------------------------------------------

    @SuppressWarnings("unchecked")
    void writeCommands(List<Map<String, Object>> commands) {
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
                    if (rawStep instanceof io.jenkins.plugins.pipeline.yaml.model.step.Step) {
                        ((io.jenkins.plugins.pipeline.yaml.model.step.Step) rawStep).accept(this);
                    } else {
                        // raw map from YAML - deserialize through StepDeserializer
                        try {
                            Object resolved = resolveCommandInputPlaceholders(rawStep);
                            com.fasterxml.jackson.databind.JsonNode node = om.valueToTree(resolved);
                            com.fasterxml.jackson.core.JsonParser jp = node.traverse(om);
                            jp.nextToken();
                            io.jenkins.plugins.pipeline.yaml.model.step.StepDeserializer sd =
                                    new io.jenkins.plugins.pipeline.yaml.model.step.StepDeserializer();
                            io.jenkins.plugins.pipeline.yaml.model.step.Step s =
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

    private static final java.util.regex.Pattern COMMAND_INPUT_PLACEHOLDER = java.util.regex.Pattern.compile(
            "\\$\\{\\{\\s*inputs\\.([A-Za-z_][A-Za-z0-9_]*)\\s*\\}\\}");

    /** Replace {@code ${{ inputs.X }}} with {@code ${X}} in command step maps so
     *  the generated Groovy closure references the closure parameter directly. */
    @SuppressWarnings("unchecked")
    private static Object resolveCommandInputPlaceholders(Object obj) {
        if (obj instanceof String s) {
            return COMMAND_INPUT_PLACEHOLDER.matcher(s).replaceAll("\\${$1}");
        } else if (obj instanceof Map<?, ?> map) {
            Map<String, Object> result = new java.util.LinkedHashMap<>();
            for (Map.Entry<?, ?> e : map.entrySet()) {
                result.put(e.getKey().toString(), resolveCommandInputPlaceholders(e.getValue()));
            }
            return result;
        } else if (obj instanceof List<?> list) {
            return list.stream().map(DeclarativeForwardConverter::resolveCommandInputPlaceholders)
                    .collect(java.util.stream.Collectors.toList());
        }
        return obj;
    }

    // -----------------------------------------------------------------------
    // Properties preamble: properties([...]) before pipeline {} (Step 13)
    // -----------------------------------------------------------------------

    @SuppressWarnings("unchecked")
    void writePropertiesPreamble(List<Map<String, Object>> props) {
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
        return mapToNamedParams(map, null);
    }

    /**
     * Renders {@code key: value} pairs for a step call. When {@code entry} is non-null, each
     * key's {@link io.jenkins.plugins.pipeline.yaml.registry.ArgKind} is consulted so that
     * {@code LIST_OF_DESCRIBABLE} values render as typed function calls
     * ({@code [string(variable: 'X'), usernamePassword(...)]}) rather than plain map literals.
     */
    private String mapToNamedParams(java.util.Map<String, Object> map,
            io.jenkins.plugins.pipeline.yaml.registry.StepRegistry.StepDescriptorEntry entry) {
        StringBuilder sb = new StringBuilder();
        boolean first = true;
        for (java.util.Map.Entry<String, Object> e : map.entrySet()) {
            if (!first) sb.append(", ");
            first = false;
            String key = e.getKey();
            Object value = e.getValue();
            if (entry != null
                    && entry.getArgKind(key) == io.jenkins.plugins.pipeline.yaml.registry.ArgKind.LIST_OF_DESCRIBABLE
                    && value instanceof List<?> list) {
                sb.append(key).append(": ").append(describableListLiteral(list, entry.getListItemSymbol(key)));
            } else {
                sb.append(key).append(": ").append(groovyValue(value));
            }
        }
        return sb.toString();
    }

    /**
     * Renders a list of describables as {@code [symbol(args), ...]}.
     * When {@code fixedSymbol} is non-null, every item is wrapped under that fixed Groovy
     * symbol (homogeneous list, e.g. configFileProvider's managedFiles -> all configFile).
     * When null, each item must be a single-key map whose key is the variant's @Symbol name
     * (heterogeneous list, e.g. withCredentials.bindings: string, usernamePassword, file).
     * Items that don't match either shape fall back to {@link #groovyValue}.
     */
    @SuppressWarnings("unchecked")
    private String describableListLiteral(List<?> list, String fixedSymbol) {
        StringBuilder sb = new StringBuilder("[");
        boolean first = true;
        for (Object item : list) {
            if (!first) sb.append(", ");
            first = false;
            if (fixedSymbol != null && item instanceof Map<?, ?> argMap) {
                sb.append(fixedSymbol).append("(")
                  .append(mapToNamedParams((Map<String, Object>) argMap))
                  .append(")");
            } else if (item instanceof Map<?, ?> m && m.size() == 1) {
                Map.Entry<String, Object> only = ((Map<String, Object>) m).entrySet().iterator().next();
                String symbol = only.getKey();
                Object args = only.getValue();
                sb.append(symbol).append("(");
                if (args instanceof Map<?, ?> argMap) {
                    sb.append(mapToNamedParams((Map<String, Object>) argMap));
                } else if (args != null) {
                    sb.append(groovyValue(args));
                }
                sb.append(")");
            } else {
                sb.append(groovyValue(item));
            }
        }
        sb.append("]");
        return sb.toString();
    }

    /**
     * Variant of {@link #mapToNamedParams} that uses {@link #quoteScript} for the {@code script:}
     * key so multi-line shell bodies remain readable as triple-quoted Groovy strings.
     */
    private String mapToNamedParamsWithScript(java.util.Map<String, Object> map) {
        StringBuilder sb = new StringBuilder();
        boolean first = true;
        for (java.util.Map.Entry<String, Object> e : map.entrySet()) {
            if (!first) sb.append(", ");
            if ("script".equals(e.getKey()) && e.getValue() instanceof String s) {
                sb.append("script: ").append(quoteScript(s));
            } else {
                sb.append(e.getKey()).append(": ").append(groovyValue(e.getValue()));
            }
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
        // each: at stage level - wrap in a parent stage with script {} so the
        // dynamic stage generation is valid declarative pipeline.
        if (stage.getEach() != null) {
            Stage.EachDirective each = stage.getEach();
            String asVar = each.getAs() != null ? each.getAs() : "it";
            String itemsExpr = each.getItems() != null ? each.getItems().toGroovy() : "[]";
            // Use stage name if provided, otherwise generate a synthetic name
            String stageName = stage.getName() != null && !stage.getName().isBlank()
                ? stage.getName() : "Dynamic Stages";
            out.openBlock("stage(" + quoteValue(stageName) + ")");
            out.openBlock("steps");
            out.openBlock("script");
            out.line(itemsExpr + ".each { " + asVar + " ->");
            out.indent();
            if (stage.getStages() != null && !stage.getStages().isEmpty()) {
                for (Stage s : stage.getStages()) {
                    // Inside script {}, emit stages as scripted pipeline stage() calls
                    writeScriptedStage(s);
                }
            } else if (stage.getSteps() != null && !stage.getSteps().isEmpty()) {
                for (Step step : stage.getSteps()) step.accept(this);
            }
            out.dedent();
            out.line("}");
            out.closeBlock(); // script
            out.closeBlock(); // steps
            out.closeBlock(); // stage
            return;
        }

        out.openBlock("stage('" + escape(stage.getName()) + "')");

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

    /**
     * Emits a stage as a scripted-pipeline {@code stage(name) { ... }} call,
     * used inside {@code script {}} blocks for dynamic stage generation.
     */
    private void writeScriptedStage(Stage stage) {
        // Handle nested each: inside scripted context
        if (stage.getEach() != null) {
            Stage.EachDirective each = stage.getEach();
            String asVar = each.getAs() != null ? each.getAs() : "it";
            String itemsExpr = each.getItems() != null ? each.getItems().toGroovy() : "[]";
            out.line(itemsExpr + ".each { " + asVar + " ->");
            out.indent();
            if (stage.getStages() != null && !stage.getStages().isEmpty()) {
                for (Stage s : stage.getStages()) writeScriptedStage(s);
            } else if (stage.getSteps() != null && !stage.getSteps().isEmpty()) {
                for (Step step : stage.getSteps()) step.accept(this);
            }
            out.dedent();
            out.line("}");
            return;
        }
        out.openBlock("stage(" + quoteValue(stage.getName()) + ")");
        if (stage.getSteps() != null) {
            for (Step step : stage.getSteps()) step.accept(this);
        }
        if (stage.getStages() != null) {
            for (Stage s : stage.getStages()) writeScriptedStage(s);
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
                            .orElse("");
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
                                    .orElse("");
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

    // sh, bat, echo, powershell/pwsh migrated to generic path. visitGeneric handles
    // multi-line scripts via emitMultilineScript and ${...} interpolation via quoteScript.
    // checkout also migrated; visitGeneric special-cases the bare `scm` identifier.
    // withCredentials migrated to generic path (bindings = ArgKind.LIST_OF_DESCRIBABLE).
    // script {} migrated to generic path: registry seeds bodyKind=RAW_GROOVY_BODY and the
    // emitter detects GenericStep.rawBody to paste the user's Groovy verbatim.

    // -----------------------------------------------------------------------
    // Phase 1 step visitors
    // -----------------------------------------------------------------------

    // sleep, error migrated to generic path (registry-driven positional shorthand).
    // withEnv migrated to generic path (paramAliases: vars -> overrides; sole-positional shorthand).
    // git migrated to generic path (scalar `git: URL` rewritten by deserializer to {url: URL}).

    // --- File I/O: migrated to generic path. ---

    // --- Notifications: migrated to generic path. ---

    // --- Reporting: migrated to generic path. ---

    // --- Build: migrated to generic path (parameters = ArgKind.LIST_OF_DESCRIBABLE). ---

    // --- Utilities: lock migrated to generic path. ---

    // --- Control flow ---

    /** Wraps the given code in {@code script {}} if we are inside declarative
     *  {@code steps {}} (i.e. not already inside a script block). */
    private void wrapInScript(Runnable body) {
        if (inScriptBlock) {
            body.run();
        } else {
            out.openBlock("script");
            inScriptBlock = true;
            body.run();
            inScriptBlock = false;
            out.closeBlock();
        }
    }

    @Override
    public void visitIf(IfStep step) {
        wrapInScript(() -> {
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
        });
    }

    @Override
    public void visitTryCatch(TryCatchStep step) {
        wrapInScript(() -> {
            out.line("try {");
            out.indent();
            if (step.getSteps() != null) {
                for (Step s : step.getSteps()) s.accept(this);
            }
            out.dedent();
            if (step.getCatchClause() != null) {
                String var = step.getCatchClause().getVariable() != null ? step.getCatchClause().getVariable() : "err";
                String type = step.getCatchClause().getExceptionType();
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
        });
    }

    // waitUntil migrated to generic path. Boolean coercion of the closure body is driven by
    // the registry flag StepDescriptorEntry.bodyReturnsBoolean (Phase C). The legacy YAML shape
    // (`waitUntil: { condition: <step> }`) is rewritten by StepDeserializer into the standard
    // block form (`waitUntil: { steps: [<step>] }`) before the generic emitter runs.

    @Override
    public void visitWhile(WhileStep step) {
        wrapInScript(() -> {
            out.line("while (" + step.getCondition() + ") {");
            out.indent();
            if (step.getSteps() != null) {
                for (Step s : step.getSteps()) s.accept(this);
            }
            out.dedent();
            out.line("}");
        });
    }

    @Override
    public void visitSwitch(SwitchStep step) {
        wrapInScript(() -> {
            out.line("switch (" + step.getOn() + ") {");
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
                }
            }
            if (step.getDefaultSteps() != null && !step.getDefaultSteps().isEmpty()) {
                out.line("default:");
                out.indent();
                for (Step s : step.getDefaultSteps()) s.accept(this);
                out.dedent();
            }
            out.line("}");
        });
    }

    // sshagent migrated to generic path (positional credentials list, sole-positional shorthand).

    // configFileProvider migrated to generic path (managedFiles = LIST_OF_DESCRIBABLE).

    // withDockerContainer migrated to FluentEmitter registry (Phase 6): visitGeneric detects
    // the registry entry and emits docker.image('x').inside('y') { body } with no typed visitor.

    // withDockerRegistry migrated to generic path (paramAliases: url/credentialsId nest under registry).

    // podTemplate migrated to generic path (named args, multi-line yaml: via quoteScript).

    // wrap migrated to generic path (paramAliases: wrapperClass -> $class).

    @Override
    public void visitEach(EachStep step) {
        wrapInScript(() -> {
            String as = step.getAs() != null ? step.getAs() : "it";
            String items = step.getItems() != null ? step.getItems().toGroovy() : "[]";
            out.line(items + ".each { " + as + " ->");
            out.indent();
            if (step.getSteps() != null) {
                for (Step s : step.getSteps()) s.accept(this);
            }
            out.dedent();
            out.line("}");
        });
    }

    /** Steps whose primary {@code script:} parameter is a multi-line shell/script body. */
    private static final java.util.Set<String> HEREDOC_STEPS = java.util.Set.of("sh", "bat", "powershell", "pwsh");

    /**
     * Returns true when the step's positional or {@code script:} parameter has
     * {@link io.jenkins.plugins.pipeline.yaml.registry.ArgKind#HEREDOC_STRING} kind.
     * Driven by registry data so heredoc handling adds no per-step branches in the emitter.
     * Falls back to the hardcoded shell-step set when the registry has no entry (offline tests
     * or steps not yet introspected via DescribableModel).
     */
    private static boolean isHeredocStep(io.jenkins.plugins.pipeline.yaml.registry.StepRegistry.StepDescriptorEntry entry, String stepName) {
        if (entry != null) {
            String pos = entry.getPositionalArgName();
            if (pos != null && entry.getArgKind(pos) == io.jenkins.plugins.pipeline.yaml.registry.ArgKind.HEREDOC_STRING) return true;
            if (entry.getArgKind("script") == io.jenkins.plugins.pipeline.yaml.registry.ArgKind.HEREDOC_STRING) return true;
        }
        return HEREDOC_STEPS.contains(stepName);
    }

    /**
     * Universal Groovy escape hatch handler. Returns true and emits the captured
     * Groovy text verbatim when {@link Step#getGroovy()} is non-null. Called from
     * the top of every visitor (typed and generic) so {@code groovy:} can sit at any
     * step-bearing YAML position. See {@link Step#getGroovy()} for the schema rationale.
     */
    private boolean emitGroovyEscape(io.jenkins.plugins.pipeline.yaml.model.step.Step step) {
        String g = step.getGroovy();
        if (g == null) return false;
        // Strip a single trailing newline so the verbatim block doesn't leave a blank
        // line in the generated Groovy. Multi-line content keeps its internal newlines.
        while (g.endsWith("\n")) g = g.substring(0, g.length() - 1);
        final String code = g;
        wrapInScript(() -> {
            for (String line : code.split("\n", -1)) {
                out.line(line);
            }
        });
        return true;
    }

    @SuppressWarnings("unchecked")
    @Override
    public void visitGeneric(GenericStep step) {
        // Command closures (defined in commands:) are plain Groovy calls and
        // need script {} when called inside declarative steps {}.
        if (commandNames.contains(step.getStepName())) {
            wrapInScript(() -> visitGenericInner(step));
            return;
        }
        visitGenericInner(step);
    }

    @SuppressWarnings("unchecked")
    private void visitGenericInner(GenericStep step) {
        // Universal Groovy escape hatch (`- groovy: |`): emit the captured Groovy text
        // verbatim, no wrapper, no quoting. Intercepted before any other branch so the
        // escape can sit at any step-bearing position.
        if (emitGroovyEscape(step)) return;
        // Raw-Groovy body shortcut (registry bodyKind=RAW_GROOVY_BODY, currently `script`).
        // The YAML scalar was captured verbatim; emit it inside `name { ... }` without any
        // step-list interpretation. Replaces the legacy ScriptStep typed visitor.
        if (step.getRawBody() != null) {
            out.openBlock(step.getStepName());
            String body = step.getRawBody();
            while (body.endsWith("\n")) body = body.substring(0, body.length() - 1);
            for (String line : body.split("\n", -1)) {
                out.line(line);
            }
            out.closeBlock();
            return;
        }
        // Fluent step shortcut (Phase 6): YAML steps that map to a Groovy method-chain on a
        // global script binding (e.g. `withDockerContainer` -> `docker.image('x').inside('y')`).
        // Driven entirely by the FluentEmitter registry; no per-step branches.
        var fluent = io.jenkins.plugins.pipeline.yaml.registry.FluentEmitter.instance().forStep(step.getStepName());
        if (fluent != null) {
            Map<String, Object> params = (step.getRawValue() instanceof Map<?, ?> m)
                    ? (Map<String, Object>) m : java.util.Collections.emptyMap();
            emitWrapperBlock(fluent.emit(params), step.getBody());
            return;
        }
        Object raw = step.getRawValue();
        boolean hasBody = step.getBody() != null;
        // Steps registered as block-bearing always emit parenthesized call form, even when no
        // body steps were captured from YAML (e.g. shorthand `withSonarQubeEnv: SonarQube` with
        // no nested `steps:`). Otherwise the call would degenerate to positional shorthand
        // `withSonarQubeEnv 'SonarQube'` which Jenkins won't accept for block steps.
        var entry = io.jenkins.plugins.pipeline.yaml.registry.StepRegistry.instance().get(step.getStepName());
        boolean forceParens = hasBody || (entry != null && entry.takesBlock());
        boolean isHeredoc = isHeredocStep(entry, step.getStepName());
        String positionalArg = entry != null ? entry.getPositionalArgName() : null;
        // Multi-line script shorthand: `sh: |- ...` -> triple-quoted block with .stripIndent().
        if (isHeredoc && raw instanceof String script && script.contains("\n") && !hasBody && step.getCaptureAs() == null) {
            emitMultilineScript(step.getStepName(), script);
            return;
        }
        String expr;
        if (raw == null) {
            // Block-bearing with no args -> Groovy shorthand `step { body }`.
            expr = hasBody ? step.getStepName() : step.getStepName() + "()";
        } else if (raw instanceof String s) {
            // Bare identifier: registry says this value for the positional param is a Groovy
            // identifier (script binding), not a string literal. Emit unquoted in shorthand form.
            if (!hasBody && entry != null && entry.isBareIdentifier(positionalArg, s)) {
                emitStep(step, step.getStepName() + " " + s);
                return;
            }
            // Heredoc steps use script-aware quoting (handles ${...} as GString).
            String quoted = isHeredoc ? quoteScript(s) : quoteValue(s);
            // Block-bearing positional shorthand: `step('value') { body }`.
            // Capturing form: `def x = step('value')`.
            // Otherwise plain positional shorthand: `step 'value'`.
            expr = (forceParens || step.getCaptureAs() != null)
                    ? step.getStepName() + "(" + quoted + ")"
                    : step.getStepName() + " " + quoted;
        } else if (raw instanceof Boolean b) {
            // YAML convention: `stepName: true` means "call with no args" (e.g. cleanWs: true).
            // Only pass the boolean as an actual argument if the step's positional param is
            // truly boolean-typed (e.g. `echo: true` would never make sense; `retry: true` neither).
            if (b && !hasBody) {
                expr = step.getStepName() + "()";
            } else {
                expr = step.getStepName() + "(" + raw + ")";
            }
        } else if (raw instanceof Number) {
            expr = step.getStepName() + "(" + raw + ")";
        } else if (raw instanceof Map<?, ?> map) {
            Map<String, Object> m = (Map<String, Object>) map;
            // Apply YAML->Groovy param-name aliases (registry data, not per-step branches).
            // Alias values may be dotted paths (e.g. `registry.url`) which build nested map
            // structure - lets the flat YAML schema target deeply nested Snippetizer args.
            if (entry != null && !entry.getParamAliases().isEmpty()) {
                Map<String, Object> aliased = new java.util.LinkedHashMap<>();
                for (Map.Entry<String, Object> e : m.entrySet()) {
                    String alias = entry.getParamAliases().get(e.getKey());
                    if (alias == null) {
                        aliased.put(e.getKey(), e.getValue());
                    } else if (alias.contains(".")) {
                        String[] parts = alias.split("\\.");
                        @SuppressWarnings("unchecked")
                        Map<String, Object> cursor = (Map<String, Object>) aliased.computeIfAbsent(
                                parts[0], k -> new java.util.LinkedHashMap<String, Object>());
                        for (int i = 1; i < parts.length - 1; i++) {
                            @SuppressWarnings("unchecked")
                            Map<String, Object> next = (Map<String, Object>) cursor.computeIfAbsent(
                                    parts[i], k -> new java.util.LinkedHashMap<String, Object>());
                            cursor = next;
                        }
                        cursor.put(parts[parts.length - 1], e.getValue());
                    } else {
                        aliased.put(alias, e.getValue());
                    }
                }
                m = aliased;
            }
            if (m.containsKey("$class")) {
                // $class-based config: emit as a Groovy map literal argument
                expr = step.getStepName() + "(" + groovyMapLiteral(m) + ")";
            } else if (m.isEmpty()) {
                // Block-bearing with no args -> Groovy shorthand `step { body }`.
                expr = hasBody ? step.getStepName() : step.getStepName() + "()";
            } else if (entry != null && positionalArg != null
                    && entry.isBareIdentifier(positionalArg, m.get(positionalArg))) {
                // Positional bare-identifier with extras: `step(ident, named: val, ...)`.
                expr = step.getStepName() + "(" + positionalFirstWithExtras(m, positionalArg, (String) m.get(positionalArg)) + ")";
            } else if (entry != null && positionalArg != null
                    && m.size() == 1 && m.containsKey(positionalArg)) {
                // Sole positional arg: Snippetizer drops the param name and emits the value
                // alone (e.g. withCredentials([...]) instead of withCredentials(bindings: [...])).
                Object posValue = m.get(positionalArg);
                String rendered;
                if (entry.getArgKind(positionalArg) == io.jenkins.plugins.pipeline.yaml.registry.ArgKind.LIST_OF_DESCRIBABLE
                        && posValue instanceof List<?> posList) {
                    rendered = describableListLiteral(posList, entry.getListItemSymbol(positionalArg));
                } else {
                    rendered = groovyValue(posValue);
                }
                expr = step.getStepName() + "(" + rendered + ")";
            } else if (isHeredoc && m.get("script") instanceof String) {
                // sh(script: '...', returnStdout: true): script value gets multi-line aware quoting.
                expr = step.getStepName() + "(" + mapToNamedParamsWithScript(m) + ")";
            } else {
                // Phase 8a: Snippetizer fallback for shapes our registry/curation can't render
                // correctly. Only triggers when at least one nested (Map/List) arg has an
                // UNKNOWN ArgKind, signalling that the curated heuristics in mapToNamedParams
                // would emit a degenerate form. Existing curated paths (positional bare-ident,
                // LIST_OF_DESCRIBABLE with symbols, $class, heredoc) take precedence above so
                // the fallback only sees long-tail / uncurated shapes.
                String snippetized = trySnippetizerDelegate(step.getStepName(), m, entry, hasBody);
                expr = (snippetized != null)
                        ? snippetized
                        : step.getStepName() + "(" + mapToNamedParams(m, entry) + ")";
            }
        } else if (raw instanceof List<?> list) {
            expr = step.getStepName() + "(" + groovyListLiteral(list) + ")";
        } else {
            expr = step.getStepName() + "(" + groovyValue(raw) + ")";
        }
        if (hasBody) {
            // Block-bearing wrapper: emit `stepName(args) { body }` or `stepName { body }`.
            // captureAs is meaningless on a block-bearing call, so we skip emitStep.
            if (entry != null && entry.bodyReturnsBoolean()) {
                // Steps whose closure must return Boolean (e.g. waitUntil) need `def` and
                // `return` inside the closure body. These are Groovy statements that the
                // declarative pipeline validator rejects ("Expected a step"). Wrapping the
                // entire step call in `script {}` moves it into CPS Groovy context where
                // `def`/`return` are legal.
                final String blockExpr = expr;
                wrapInScript(() -> {
                    out.openBlock(blockExpr);
                    emitBooleanCoercedBody(step.getBody());
                    out.closeBlock();
                });
            } else {
                out.openBlock(expr);
                for (Step s : step.getBody()) s.accept(this);
                out.closeBlock();
            }
            return;
        }
        // Captured-output trim convention: registry-driven (e.g. sh + returnStdout=true gets
        // .trim() appended). Other shell atoms preserve raw output (CRLF semantics).
        boolean trim = entry != null
                && entry.autoTrimReturnStdout()
                && raw instanceof Map<?, ?> m
                && Boolean.TRUE.equals(((Map<?, ?>) m).get("returnStdout"));
        emitStep(step, expr, trim);
    }

    /**
     * Renders a positional-first call form: {@code identValue, key: val, ...}. The positional
     * value is emitted as a bare Groovy identifier (registry-driven, see
     * {@link io.jenkins.plugins.pipeline.yaml.registry.StepRegistry.StepDescriptorEntry#isBareIdentifier}).
     */
    private String positionalFirstWithExtras(Map<String, Object> m, String positionalKey, String identValue) {
        StringBuilder sb = new StringBuilder(identValue);
        for (Map.Entry<String, Object> e : m.entrySet()) {
            if (positionalKey.equals(e.getKey())) continue;
            sb.append(", ").append(e.getKey()).append(": ").append(groovyValue(e.getValue()));
        }
        return sb.toString();
    }

    /**
     * Phase 8a: delegates rendering to Jenkins's own Snippetizer for shapes our registry-driven
     * emission can't handle. Targets HeterogeneousObjectType describables with {@code @Symbol}
     * annotations, nested describables, and enum-typed parameters - cases the long tail of
     * pre-2017 Jenkins plugins exercise but our curated {@code ArgKind}s don't capture.
     *
     * <p>Triggers only when at least one nested (Map / List) arg has an UNKNOWN
     * {@link io.jenkins.plugins.pipeline.yaml.registry.ArgKind} on its parameter. This
     * keeps the existing curated paths byte-identical for the 400+ steps already covered by
     * tests; only long-tail / uncurated shapes reach this code.
     *
     * <p>All reflection failures (Snippetizer not on classpath, descriptor not registered,
     * {@code DescribableModel.instantiate} rejecting the args, etc.) return {@code null} so
     * the caller falls through to the hand-rolled {@code mapToNamedParams} emission. This
     * mirrors the silent-fallback contract used throughout {@code StepRegistry}.
     *
     * @return the rendered Groovy expression (without trailing {@code { body }}), or
     *         {@code null} when delegation should be skipped
     */
    private String trySnippetizerDelegate(String stepName,
                                          Map<String, Object> args,
                                          io.jenkins.plugins.pipeline.yaml.registry.StepRegistry.StepDescriptorEntry entry,
                                          boolean hasBody) {
        if (hasBody) return null;          // block body needs separate handling; defer to curated path
        if (entry == null) return null;     // no model class to instantiate
        if (args == null || args.isEmpty()) return null;
        if (args.containsKey("$class")) return null;

        // Heuristic gate: only delegate when at least one nested arg has UNKNOWN kind.
        // Steps the registry has fully classified produce correct output via the curated path.
        boolean needsFallback = false;
        for (Map.Entry<String, Object> e : args.entrySet()) {
            Object v = e.getValue();
            boolean nonScalar = v instanceof Map || v instanceof List;
            if (nonScalar && entry.getArgKind(e.getKey()) == io.jenkins.plugins.pipeline.yaml.registry.ArgKind.UNKNOWN) {
                needsFallback = true;
                break;
            }
        }
        if (!needsFallback) return null;

        try {
            Class<?> stepDescClass = Class.forName("org.jenkinsci.plugins.workflow.steps.StepDescriptor");
            Object descriptor = stepDescClass.getMethod("byFunctionName", String.class).invoke(null, stepName);
            if (descriptor == null) return null;
            Class<?> stepClass = (Class<?>) stepDescClass.getField("clazz").get(descriptor);
            if (stepClass == null) return null;

            Class<?> dmClass = Class.forName("org.jenkinsci.plugins.structs.describable.DescribableModel");
            Object model = dmClass.getMethod("of", Class.class).invoke(null, stepClass);
            Object stepInstance = dmClass.getMethod("instantiate", Map.class).invoke(model, args);

            Class<?> snippetizerClass = Class.forName("org.jenkinsci.plugins.workflow.cps.Snippetizer");
            StringBuilder sb = new StringBuilder();
            snippetizerClass.getMethod("object2Groovy", StringBuilder.class, Object.class, boolean.class)
                    .invoke(null, sb, stepInstance, false);
            String rendered = sb.toString();
            // Snippetizer renders block-bearing steps with a placeholder " { ... }" body. We
            // own block emission elsewhere, so strip from the first " {" onward.
            int braceIdx = rendered.indexOf(" {");
            if (braceIdx >= 0) rendered = rendered.substring(0, braceIdx);
            return rendered.trim();
        } catch (Throwable t) {
            return null; // any failure -> caller uses the curated emission
        }
    }

    // -----------------------------------------------------------------------
    // Helpers
    // -----------------------------------------------------------------------

    /**
     * Escapes single quotes for Groovy string literals.
     * The value is embedded inside single-quoted Groovy strings.
     */
    static String escape(String value) {
        if (value == null) return "";
        return value.replace("\\", "\\\\").replace("'", "\\'");
    }

    /**
     * Heuristic: is this string value a Groovy expression that should be emitted
     * verbatim (NOT single-quote-wrapped)?
     *
     * Triggered when the value was preserved from a YAML {@code |} block scalar
     * (pitfall #99 / GAP-AST-MULTILINE-FIELD-VALUE) or is otherwise shaped like
     * a Groovy expression (ternary, GString, Elvis, method call).
     *
     * Single-line plain-string template names always return false so existing
     * round-trips are unaffected.
     */
    static boolean isGroovyExpressionValue(String value) {
        if (value == null) return false;
        if (value.contains("\n")) return true;
        if (value.contains("${")) return true;
        if (value.contains(" ? ") && value.contains(" : ")) return true;
        if (value.contains("?:")) return true;
        // Method call shape: starts with identifier followed by `(`
        if (value.matches("(?s)^\\s*\\w[\\w.]*\\s*\\(.*")) return true;
        // Property access expression: `params.foo`, `env.BAR` (no quotes around)
        if (value.matches("(?s)^\\s*(params|env|build|currentBuild)\\.\\w.*")) return true;
        return false;
    }

    /**
     * Emits {@code key '<value>'} for plain strings, or {@code key <value>}
     * (raw, multi-line preserving) for Groovy expressions per
     * {@link #isGroovyExpressionValue}.
     *
     * Closes the forward-direction half of GAP-AST-MULTILINE-FIELD-VALUE
     * (pitfall #99): YAML {@code |} block-scalar values produced by the AST
     * forward parser now round-trip back to executable Groovy expressions
     * instead of being silently coerced into literal strings.
     */
    private void emitStringField(String key, String value) {
        if (value == null) return;
        if (isGroovyExpressionValue(value)) {
            // Strip a trailing newline added by `|` block scalars; preserve internal breaks.
            String v = value;
            while (v.endsWith("\n")) v = v.substring(0, v.length() - 1);
            out.raw(key + " " + v);
        } else {
            out.line(key + " '" + escape(value) + "'");
        }
    }

    /**
     * Escapes double quotes for Groovy GString literals.
     * Also encodes actual newlines as {@code \n} so the output stays on one line.
     * Escapes {@code $} signs that are NOT part of {@code ${...}} interpolation
     * (e.g. shell {@code $(cmd)} or {@code $VAR}) to prevent Groovy parse errors.
     */
    private String escapeDouble(String value) {
        if (value == null) return "";
        return value.replace("\\", "\\\\").replace("\"", "\\\"")
                    .replaceAll("\\$(?!\\{)", "\\\\\\$")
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
        // Bare expression reference: "${identifier}" or "${prop.access}" from the reverse
        // converter's VariableExpression/PropertyExpression extraction. Emit as a bare Groovy
        // expression (no quotes) so that node(agentLabel) round-trips correctly.
        // Only in scripted pipeline mode - in declarative, ${...} means GString interpolation.
        if (scriptedPipelineMode && isBareExpressionRef(value)) return value.substring(2, value.length() - 1);
        if (needsGString(value) || value.contains("'")) return "\"" + escapeDouble(value) + "\"";
        // Encode actual newlines as \n for single-quoted strings
        String safe = escape(value).replace("\r\n", "\\n").replace("\n", "\\n").replace("\r", "");
        return "'" + safe + "'";
    }

    /**
     * Returns true when the string is exactly {@code ${expr}} where expr is a simple
     * Groovy identifier or dotted property access (e.g. {@code ${agentLabel}},
     * {@code ${params.agent}}). These represent variable references from the scripted
     * reverse converter and should be emitted as bare Groovy without quoting.
     */
    private static boolean isBareExpressionRef(String s) {
        if (s == null || s.length() < 4) return false;
        if (!s.startsWith("${") || !s.endsWith("}")) return false;
        // Must be ONLY ${expr} with nothing before/after
        String inner = s.substring(2, s.length() - 1);
        // Reject if there are nested ${} or it's empty
        if (inner.isEmpty() || inner.contains("${") || inner.contains("}")) return false;
        // Must be a valid Groovy identifier or dotted property path
        return inner.matches("[a-zA-Z_$][a-zA-Z0-9_$.]*");
    }

    /**
     * Formats an arbitrary deserialised JSON/YAML value as a Groovy literal. Used by the
     * {@code UNKNOWN} parameter passthrough (GAP-AST-PARAMETER-LINKEDHASH) and any other
     * generic-passthrough emitter that needs to round-trip a captured property tree.
     * <ul>
     *   <li>String   -> {@link #quoteScript} (handles GString and multiline)</li>
     *   <li>Number   -> raw decimal</li>
     *   <li>Boolean  -> {@code true}/{@code false}</li>
     *   <li>List     -> {@code [a, b, c]}</li>
     *   <li>Map      -> {@code [k1: v1, k2: v2]} (Groovy map literal)</li>
     *   <li>null     -> {@code null}</li>
     * </ul>
     */
    private String formatGroovyValue(Object v) {
        if (v == null) return "null";
        if (v instanceof Boolean) return v.toString();
        if (v instanceof Number) return v.toString();
        if (v instanceof java.util.List<?> list) {
            StringBuilder sb = new StringBuilder("[");
            boolean first = true;
            for (Object item : list) {
                if (!first) sb.append(", ");
                first = false;
                sb.append(formatGroovyValue(item));
            }
            return sb.append(']').toString();
        }
        if (v instanceof java.util.Map<?, ?> map) {
            if (map.isEmpty()) return "[:]";
            StringBuilder sb = new StringBuilder("[");
            boolean first = true;
            for (java.util.Map.Entry<?, ?> e : map.entrySet()) {
                if (!first) sb.append(", ");
                first = false;
                sb.append(e.getKey()).append(": ").append(formatGroovyValue(e.getValue()));
            }
            return sb.append(']').toString();
        }
        return quoteScript(v.toString());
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
                String escaped = value.replace("\"\"\"", "\\\"\\\"\\\"")
                                      .replaceAll("\\$(?!\\{)", "\\\\\\$");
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
                        .replaceAll("\\$(?!\\{)", "\\\\\\$")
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
     * Emits a body whose closure must return a {@code Boolean} (registry flag
     * {@code bodyReturnsBoolean=true}, e.g. {@code waitUntil}). Captures every body step
     * into a temporary writer, then re-emits all but the last verbatim and assigns the
     * last to {@code __bodyResult} before appending the coercion {@code return}. The
     * coercion accepts: {@code Boolean} as-is; {@code Number} where {@code 0} means ready
     * (true); {@code null}/{@code false} mean not ready; anything else means ready.
     *
     * <p>This handles the common YAML idiom {@code sh: { script: '...', returnStatus: true }}
     * which returns {@code Integer} and would otherwise throw {@code ClassCastException} in
     * {@code workflow-basic-steps WaitForConditionStep.Callback.onSuccess}.
     */
    private void emitBooleanCoercedBody(java.util.List<Step> body) {
        if (body == null || body.isEmpty()) {
            out.line("return true");
            return;
        }
        // Emit all but the last step normally.
        int last = body.size() - 1;
        for (int i = 0; i < last; i++) {
            body.get(i).accept(this);
        }
        // Capture the last step's emission so we can prepend `def __bodyResult = `.
        IndentedWriter saved = this.out;
        IndentedWriter capture = IndentedWriter.forStringWriter();
        this.out = capture;
        try {
            body.get(last).accept(this);
        } finally {
            this.out = saved;
        }
        String lastEmission = capture.toString();
        while (lastEmission.endsWith("\n")) {
            lastEmission = lastEmission.substring(0, lastEmission.length() - 1);
        }
        if (!lastEmission.contains("\n")) {
            out.line("def __bodyResult = " + lastEmission.stripLeading());
        } else {
            out.line("def __bodyResult = ({ ->");
            out.indent();
            for (String line : lastEmission.split("\n", -1)) {
                out.line(line);
            }
            out.dedent();
            out.line("})()");
        }
        out.line("return __bodyResult instanceof Boolean ? __bodyResult"
                + " : (__bodyResult instanceof Number"
                + " ? ((Number) __bodyResult).intValue() == 0"
                + " : __bodyResult != null)");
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
            String name = step.getCaptureAs();
            Step.CaptureScope scope = step.getCaptureScope();
            wrapInScript(() -> {
                switch (scope) {
                    case ENV:
                        // env.NAME = expr - visible as ${env.NAME} and as $NAME inside sh/bat.
                        out.line("env." + name + " = " + rhs);
                        break;
                    case BOTH:
                        // Binding assignment first, then mirror to env. Avoids re-evaluating expr.
                        out.line(name + " = " + rhs);
                        out.line("env." + name + " = " + name);
                        break;
                    case BINDING:
                    default:
                        // Binding assignment (no 'def') so the variable is visible
                        // across stages and outside the script {} block.
                        out.line(name + " = " + rhs);
                        break;
                }
            });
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
