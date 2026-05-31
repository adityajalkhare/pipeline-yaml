package io.jenkins.plugins.pipeline.yaml.converter.reverse;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.logging.Level;
import java.util.logging.Logger;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;

import io.jenkins.plugins.pipeline.yaml.model.Pipeline;
import io.jenkins.plugins.pipeline.yaml.model.PipelineRoot;
import io.jenkins.plugins.pipeline.yaml.model.Stage;
import io.jenkins.plugins.pipeline.yaml.model.agent.Agent;
import io.jenkins.plugins.pipeline.yaml.model.agent.NodeAgent;
import io.jenkins.plugins.pipeline.yaml.model.option.PipelineOption;
import io.jenkins.plugins.pipeline.yaml.model.parameter.ParameterDefinition;
import io.jenkins.plugins.pipeline.yaml.model.post.Post;
import io.jenkins.plugins.pipeline.yaml.model.step.Step;
import io.jenkins.plugins.pipeline.yaml.model.step.generic.GenericStep;
import io.jenkins.plugins.pipeline.yaml.model.tool.ToolDefinition;
import io.jenkins.plugins.pipeline.yaml.model.trigger.TriggerDefinition;

import org.jenkinsci.plugins.pipeline.modeldefinition.ast.ModelASTPipelineDef;
import org.jenkinsci.plugins.pipeline.modeldefinition.parser.Converter;
import org.jenkinsci.plugins.structs.describable.DescribableModel;
import org.jenkinsci.plugins.structs.describable.DescribableParameter;
import org.jenkinsci.plugins.workflow.steps.StepDescriptor;

/**
 * Primary reverse-converter path: delegates to upstream
 * {@code pipeline-model-definition}'s {@code Converter.scriptToPipelineDef},
 * walks the typed {@link ModelASTPipelineDef} into our {@link PipelineRoot}
 * via {@link DeclarativeAstToModel}, then renders it back to YAML text using a
 * handwritten subset emitter.
 *
 * <p>Invoked automatically by {@link DeclarativeReverseConverter#convert(String)}.
 * When this path fails (plugin-specific extensions that the model-definition
 * parser does not understand), the caller falls back to the pattern-based
 * Block-IR parser.
 *
 * <p><b>Why a handwritten emitter</b>: our YAML model uses heavy custom
 * Jackson <em>deserializers</em> (Step, Agent, Triggers, Options, ...) but no
 * symmetric custom serializers; Jackson would write the typed shape rather
 * than the YAML shorthand (e.g. {@code sh: { rawValue: ... }} instead of
 * {@code sh: 'echo hi'}). For the Phase B coverage subset (agent + stages +
 * steps) a handwritten emitter is faster than wiring Jackson serializers for
 * every directive class.
 *
 * <p><b>Coverage</b>: see {@link DeclarativeAstToModel} for the directive list
 * the typed walker handles. Anything outside that subset falls under
 * {@code GAP-CONVERTER-FORWARD-PARTIAL} and is silently dropped from the
 * emitted YAML for now.
 *
 * <p><b>Failure mode</b>: if {@code Converter.scriptToPipelineDef} throws or
 * returns {@code null} (no parseable {@code pipeline { ... }} block), this
 * parser delegates to {@link DeclarativeReverseConverter#scriptedFallback(String, String)}
 * so corpus runs do not crash.
 */
public final class DeclarativeYamlEmitter {

    private static final Logger LOG = Logger.getLogger(DeclarativeYamlEmitter.class.getName());

    private DeclarativeYamlEmitter() {}

    /**
     * Reused mapper for unwinding typed agent POJOs (KubernetesAgent /
     * DockerAgent / DockerfileAgent) into a {@code Map<String,Object>} so the
     * handwritten emitter can render them without per-type special casing.
     * {@code WRITE_NULL_MAP_VALUES = false} keeps unset fields out of the YAML.
     */
    private static final ObjectMapper POJO_MAPPER = new ObjectMapper()
            .setSerializationInclusion(JsonInclude.Include.NON_NULL)
            .configure(SerializationFeature.WRITE_NULL_MAP_VALUES, false);

    public static String convertGroovyToYaml(String groovy) {
        ModelASTPipelineDef def;
        try {
            def = Converter.scriptToPipelineDef(groovy);
        } catch (Exception e) {
            // pipeline-model parser rejects scripted / malformed input.
            // Try the scripted converter with emitter chain (Phase 3).
            return tryScriptedOrFallback(groovy, e.getMessage());
        }
        if (def == null) {
            return tryScriptedOrFallback(groovy, "no pipeline block found");
        }
        // Strip source locations so any future round-trip (.toJSON / equals)
        // stays positional-noise-free; the AST walker doesn't depend on them.
        try { def.removeSourceLocation(); } catch (Exception ignored) { /* tolerant */ }

        PipelineRoot root = DeclarativeAstToModel.toPipelineRoot(def);
        return emit(root);
    }

    /**
     * Attempts scripted converter with emitter chain; falls back to sentinel on failure.
     */
    private static String tryScriptedOrFallback(String groovy, String reason) {
        try {
            return ScriptedReverseConverter.parse(groovy, true);
        } catch (Exception e) {
            return DeclarativeReverseConverter.scriptedFallback(groovy, reason);
        }
    }

    // ---- minimal YAML emitter --------------------------------------------

    private static String emit(PipelineRoot root) {
        StringBuilder sb = new StringBuilder();
        if (root.getPipeline() != null) {
            sb.append("pipeline:\n");
            emitPipeline(root.getPipeline(), sb, "  ");
        }
        return sb.toString();
    }

    private static void emitPipeline(Pipeline p, StringBuilder sb, String indent) {
        if (p.getAgent() != null) {
            String agentScalar = agentScalarShorthand(p.getAgent());
            if (agentScalar != null) {
                sb.append(indent).append("agent: ").append(agentScalar).append('\n');
            } else {
                sb.append(indent).append("agent:\n");
                emitAgent(p.getAgent(), sb, indent + "  ");
            }
        }
        if (p.getEnvironment() != null && !p.getEnvironment().isEmpty()) {
            sb.append(indent).append("environment:\n");
            emitMap(p.getEnvironment(), sb, indent + "  ");
        }
        if (p.getOptions() != null && !p.getOptions().isEmpty()) {
            sb.append(indent).append("options:\n");
            for (PipelineOption opt : p.getOptions()) {
                emitNamedCall(opt.getUnknownType(), opt.getUnknownProps(), sb, indent + "  ");
            }
        }
        if (p.getParameters() != null && !p.getParameters().isEmpty()) {
            sb.append(indent).append("parameters:\n");
            for (ParameterDefinition param : p.getParameters()) {
                emitNamedCall(param.getUnknownType(), param.getUnknownProps(), sb, indent + "  ");
            }
        }
        if (p.getTriggers() != null && !p.getTriggers().isEmpty()) {
            sb.append(indent).append("triggers:\n");
            for (TriggerDefinition trig : p.getTriggers()) {
                emitNamedCall(trig.getUnknownType(), trig.getUnknownProps(), sb, indent + "  ");
            }
        }
        if (p.getTools() != null && !p.getTools().isEmpty()) {
            sb.append(indent).append("tools:\n");
            for (ToolDefinition tool : p.getTools()) {
                if (tool.getToolType() == null) continue;
                // ToolDefinition.Deserializer accepts both `- maven: '3.9.0'` (object
                // form) and `- maven` (textual form when no version is configured).
                // We always emit the object form when a version is set so the
                // round-trip preserves it.
                if (tool.getVersion() != null) {
                    sb.append(indent).append("  - ").append(tool.getToolType())
                            .append(": ").append(yamlScalar(tool.getVersion())).append('\n');
                } else {
                    sb.append(indent).append("  - ").append(tool.getToolType()).append('\n');
                }
            }
        }
        if (p.getStages() != null && !p.getStages().isEmpty()) {
            sb.append(indent).append("stages:\n");
            for (Stage s : p.getStages()) {
                emitStage(s, sb, indent + "  ");
            }
        }
        if (p.getPost() != null) {
            emitPost(p.getPost(), sb, indent);
        }
        if (p.getLibraries() != null && !p.getLibraries().isEmpty()) {
            sb.append(indent).append("libraries:\n");
            for (Map<String, Object> lib : p.getLibraries()) {
                if (lib == null || lib.isEmpty()) continue;
                // First entry on the dash line, remaining keys at the deeper
                // indent. Matches the canonical 2-space block list shape that
                // Jackson reads via Pipeline.libraries (List<Map<String, Object>>).
                boolean first = true;
                for (Map.Entry<String, Object> e : lib.entrySet()) {
                    String prefix = first ? indent + "  - " : indent + "    ";
                    sb.append(prefix).append(e.getKey()).append(": ")
                            .append(yamlScalar(e.getValue())).append('\n');
                    first = false;
                }
            }
        }
        // GAP-CONVERTER-FORWARD-PARTIAL: helpers
        // not yet emitted.
    }

    /**
     * Emit a {@link Post} block. Each non-null condition list becomes a
     * {@code <condition>:} key with the steps inlined two indents deeper. The
     * order matches the {@link Post} field declaration so the output is stable
     * across runs.
     */
    private static void emitPost(Post post, StringBuilder sb, String indent) {
        java.util.LinkedHashMap<String, java.util.List<Step>> conds = new java.util.LinkedHashMap<>();
        if (post.getAlways() != null) conds.put("always", post.getAlways());
        if (post.getChanged() != null) conds.put("changed", post.getChanged());
        if (post.getFixed() != null) conds.put("fixed", post.getFixed());
        if (post.getRegression() != null) conds.put("regression", post.getRegression());
        if (post.getAborted() != null) conds.put("aborted", post.getAborted());
        if (post.getFailure() != null) conds.put("failure", post.getFailure());
        if (post.getSuccess() != null) conds.put("success", post.getSuccess());
        if (post.getUnstable() != null) conds.put("unstable", post.getUnstable());
        if (post.getUnsuccessful() != null) conds.put("unsuccessful", post.getUnsuccessful());
        if (post.getCleanup() != null) conds.put("cleanup", post.getCleanup());
        if (conds.isEmpty()) return;
        sb.append(indent).append("post:\n");
        for (Map.Entry<String, java.util.List<Step>> e : conds.entrySet()) {
            if (e.getValue().isEmpty()) continue;
            sb.append(indent).append("  ").append(e.getKey()).append(":\n");
            for (Step step : e.getValue()) emitStep(step, sb, indent + "    ");
        }
    }

    /**
     * Emit one element of a parameters / triggers / options list. The shape
     * mirrors {@code methodCallArgsToMap} in {@code DeclarativeAstToModel}:
     * <ul>
     *   <li>No props → {@code - <name>: {}} (no-arg call like {@code timestamps()}).</li>
     *   <li>Single {@code "value"} key → {@code - <name>: <scalar>} shorthand
     *       (the YamlParser's typed deserializers like {@code TriggerDefinition}
     *       route this back to {@code Kind.CRON} / {@code Kind.POLL_SCM} when
     *       the key is recognised).</li>
     *   <li>Otherwise → {@code - <name>:} block with each prop on its own line.</li>
     * </ul>
     * A null name is skipped silently so a partial mapping never produces an
     * unparseable YAML fragment.
     */
    private static void emitNamedCall(String name, Map<String, Object> props, StringBuilder sb, String indent) {
        if (name == null) return;
        if (props == null || props.isEmpty()) {
            sb.append(indent).append("- ").append(name).append(": {}\n");
            return;
        }
        if (props.size() == 1 && props.containsKey("value")) {
            sb.append(indent).append("- ").append(name).append(": ")
                    .append(yamlScalar(props.get("value"))).append('\n');
            return;
        }
        sb.append(indent).append("- ").append(name).append(":\n");
        emitMap(props, sb, indent + "    ");
    }

    /** Returns "any" or "none" when the agent can be expressed as a scalar shorthand. */
    private static String agentScalarShorthand(Agent a) {
        if (a.getType() == Agent.Type.ANY) return "any";
        if (a.getType() == Agent.Type.NONE) return "none";
        return null;
    }

    private static void emitAgent(Agent a, StringBuilder sb, String indent) {
        Agent.Type t = a.getType();
        if (t == null) return;
        switch (t) {
            case ANY:  sb.append(indent).append("any: true\n"); return;
            case NONE: sb.append(indent).append("none: true\n"); return;
            case LABEL: sb.append(indent).append("label: ").append(yamlScalar(a.getLabel())).append('\n'); return;
            case NODE: {
                NodeAgent n = a.getNode();
                sb.append(indent).append("node:\n");
                if (n != null && n.getLabel() != null) {
                    sb.append(indent).append("  label: ").append(yamlScalar(n.getLabel())).append('\n');
                }
                return;
            }
            case UNKNOWN:
                if (a.getUnknownType() != null) {
                    Map<?, ?> props = a.getUnknownProps();
                    if (props == null || props.isEmpty()) {
                        // No body fields - emit empty map (deserializer accepts).
                        sb.append(indent).append(a.getUnknownType()).append(": {}\n");
                    } else {
                        sb.append(indent).append(a.getUnknownType()).append(":\n");
                        emitMap(props, sb, indent + "  ");
                    }
                }
                return;
            case KUBERNETES: {
                Map<String, Object> m = pojoToMap(a.getKubernetes());
                if (m.isEmpty()) {
                    sb.append(indent).append("kubernetes: {}\n");
                } else {
                    sb.append(indent).append("kubernetes:\n");
                    emitMap(m, sb, indent + "  ");
                }
                return;
            }
            case DOCKER: {
                Map<String, Object> m = pojoToMap(a.getDocker());
                if (m.isEmpty()) {
                    sb.append(indent).append("docker: {}\n");
                } else {
                    sb.append(indent).append("docker:\n");
                    emitMap(m, sb, indent + "  ");
                }
                return;
            }
            case DOCKERFILE: {
                Map<String, Object> m = pojoToMap(a.getDockerfile());
                if (m.isEmpty()) {
                    sb.append(indent).append("dockerfile: {}\n");
                } else {
                    sb.append(indent).append("dockerfile:\n");
                    emitMap(m, sb, indent + "  ");
                }
                return;
            }
            default:
                // GAP-CONVERTER-FORWARD-PARTIAL: any future agent type added to
                // the enum but not handled above falls through to an empty map.
                sb.append(indent).append(t.name().toLowerCase()).append(": {}\n");
        }
    }

    /**
     * Convert a typed POJO (KubernetesAgent, DockerAgent, ...) into an
     * insertion-ordered map of populated (non-null) fields. Returns an empty
     * map when {@code pojo} is null or has no populated fields.
     */
    @SuppressWarnings("unchecked")
    private static Map<String, Object> pojoToMap(Object pojo) {
        if (pojo == null) return new LinkedHashMap<>();
        return POJO_MAPPER.convertValue(pojo, LinkedHashMap.class);
    }

    /**
     * Emit a map at the given indent. Nested maps recurse with `key:\n` headers;
     * scalar values use {@link #yamlScalar(Object)}. Lists of maps emit as YAML
     * block sequences (each element is a {@code -} prefixed entry with nested
     * keys); lists of scalars emit as {@code -} flow on their own line.
     */
    private static void emitMap(Map<?, ?> m, StringBuilder sb, String indent) {
        for (Map.Entry<?, ?> e : m.entrySet()) {
            Object v = e.getValue();
            if (v instanceof Map<?, ?> nested && !nested.isEmpty()) {
                sb.append(indent).append(e.getKey()).append(":\n");
                emitMap(nested, sb, indent + "  ");
            } else if (v instanceof Map<?, ?>) {
                sb.append(indent).append(e.getKey()).append(": {}\n");
            } else if (v instanceof java.util.List<?> list && !list.isEmpty()) {
                sb.append(indent).append(e.getKey()).append(":\n");
                emitList(list, sb, indent + "  ");
            } else if (v instanceof java.util.List<?>) {
                sb.append(indent).append(e.getKey()).append(": []\n");
            } else {
                sb.append(indent).append(e.getKey()).append(": ").append(yamlScalar(v)).append('\n');
            }
        }
    }

    /**
     * Emit a list as a YAML block sequence under {@code indent}. Map elements
     * become {@code - key: value} multi-line entries (first key on the dash
     * line, remaining keys at deeper indent); scalar elements emit as
     * {@code - <scalar>} on their own line.
     */
    private static void emitList(java.util.List<?> list, StringBuilder sb, String indent) {
        for (Object element : list) {
            if (element instanceof Map<?, ?> mapEl) {
                if (mapEl.isEmpty()) {
                    sb.append(indent).append("- {}\n");
                    continue;
                }
                boolean first = true;
                for (Map.Entry<?, ?> ee : mapEl.entrySet()) {
                    Object ev = ee.getValue();
                    String prefix = first ? indent + "- " : indent + "  ";
                    if (ev instanceof Map<?, ?> nested && !nested.isEmpty()) {
                        sb.append(prefix).append(ee.getKey()).append(":\n");
                        emitMap(nested, sb, indent + "    ");
                    } else if (ev instanceof java.util.List<?> nestedList && !nestedList.isEmpty()) {
                        sb.append(prefix).append(ee.getKey()).append(":\n");
                        emitList(nestedList, sb, indent + "    ");
                    } else {
                        sb.append(prefix).append(ee.getKey()).append(": ")
                                .append(yamlScalar(ev)).append('\n');
                    }
                    first = false;
                }
            } else if (element instanceof java.util.List<?> nestedList) {
                sb.append(indent).append("-\n");
                emitList(nestedList, sb, indent + "  ");
            } else {
                sb.append(indent).append("- ").append(yamlScalar(element)).append('\n');
            }
        }
    }

    private static void emitStage(Stage s, StringBuilder sb, String indent) {
        sb.append(indent).append("- stage: ").append(yamlScalar(s.getName())).append('\n');
        String childIndent = indent + "  ";
        // Stage-level directives mirror the pipeline-level emit order so the
        // YAML reads consistently regardless of nesting depth. Each block is
        // skipped silently when its model field is null/empty.
        if (s.getAgent() != null) {
            String agentScalar = agentScalarShorthand(s.getAgent());
            if (agentScalar != null) {
                sb.append(childIndent).append("agent: ").append(agentScalar).append('\n');
            } else {
                sb.append(childIndent).append("agent:\n");
                emitAgent(s.getAgent(), sb, childIndent + "  ");
            }
        }
        if (s.getEnvironment() != null && !s.getEnvironment().isEmpty()) {
            sb.append(childIndent).append("environment:\n");
            emitMap(s.getEnvironment(), sb, childIndent + "  ");
        }
        if (s.getOptions() != null && !s.getOptions().isEmpty()) {
            sb.append(childIndent).append("options:\n");
            for (PipelineOption opt : s.getOptions()) {
                emitNamedCall(opt.getUnknownType(), opt.getUnknownProps(), sb, childIndent + "  ");
            }
        }
        if (s.getTools() != null && !s.getTools().isEmpty()) {
            sb.append(childIndent).append("tools:\n");
            for (ToolDefinition tool : s.getTools()) {
                if (tool.getToolType() == null) continue;
                if (tool.getVersion() != null) {
                    sb.append(childIndent).append("  - ").append(tool.getToolType())
                            .append(": ").append(yamlScalar(tool.getVersion())).append('\n');
                } else {
                    sb.append(childIndent).append("  - ").append(tool.getToolType()).append('\n');
                }
            }
        }
        if (s.getStages() != null && !s.getStages().isEmpty()) {
            sb.append(childIndent).append("stages:\n");
            for (Stage child : s.getStages()) emitStage(child, sb, childIndent + "  ");
        }
        if (s.getParallel() != null && !s.getParallel().isEmpty()) {
            sb.append(childIndent).append("parallel:\n");
            for (Stage child : s.getParallel()) emitStage(child, sb, childIndent + "  ");
        }
        if (s.getMatrix() != null) {
            // Matrix is a typed mini-stage with axes / excludes / nested stages.
            // Render via POJO_MAPPER so axes (List<AxisContainer>) and excludes
            // (List<ExcludeContainer>) emit through the generic map / list path.
            sb.append(childIndent).append("matrix:\n");
            emitMap(pojoToMap(s.getMatrix()), sb, childIndent + "  ");
        }
        if (s.getWhen() != null) {
            sb.append(childIndent).append("when:\n");
            emitMap(pojoToMap(s.getWhen()), sb, childIndent + "  ");
        }
        if (s.getInput() != null) {
            sb.append(childIndent).append("input:\n");
            emitMap(pojoToMap(s.getInput()), sb, childIndent + "  ");
        }
        if (s.getSteps() != null && !s.getSteps().isEmpty()) {
            sb.append(childIndent).append("steps:\n");
            for (Step step : s.getSteps()) emitStep(step, sb, childIndent + "  ");
        }
        if (s.getPost() != null) {
            emitPost(s.getPost(), sb, childIndent);
        }
    }

    private static void emitStep(Step step, StringBuilder sb, String indent) {
        // Phase B handles GenericStep only; everything goes through the generic
        // path per Rule 6.
        if (!(step instanceof GenericStep g)) {
            sb.append(indent).append("- # GAP-CONVERTER-FORWARD-PARTIAL: non-generic step in path C\n");
            return;
        }
        if (g.getGroovy() != null) {
            // Universal escape hatch (added in Task 2). Path C never produces this
            // today (Converter parses everything to typed AST), but emit it if
            // future mappers fall back here for unmappable fragments.
            String body = g.getGroovy();
            if (body.indexOf('\n') < 0) {
                sb.append(indent).append("- groovy: ").append(yamlScalar(body)).append('\n');
            } else {
                sb.append(indent).append("- groovy: |\n");
                String childIndent = indent + "    ";
                for (String line : body.split("\n", -1)) {
                    sb.append(childIndent).append(line).append('\n');
                }
            }
            return;
        }
        String name = g.getStepName();
        Object raw = g.getRawBodyRaw();

        // --- Script block: `script:` with raw Groovy body ---
        if (raw != null && "script".equals(name)) {
            String bodyText = raw.toString();
            if (bodyText.indexOf('\n') < 0) {
                sb.append(indent).append("- script: ").append(yamlScalar(bodyText)).append('\n');
            } else {
                sb.append(indent).append("- script: |\n");
                String childIndent = indent + "    ";
                for (String line : bodyText.split("\n", -1)) {
                    sb.append(childIndent).append(line).append('\n');
                }
            }
            return;
        }

        // --- Block-wrapper step: step with nested steps body ---
        if (g.getBody() != null && !g.getBody().isEmpty()) {
            Object value = g.getRawValue();
            sb.append(indent).append("- ").append(name).append(":\n");
            String childIndent = indent + "    ";
            // Emit wrapper args first (e.g. time: 5, unit: MINUTES)
            if (value instanceof Map<?,?> m && !m.isEmpty()) {
                for (Map.Entry<?,?> e : m.entrySet()) {
                    sb.append(childIndent).append(e.getKey()).append(": ").append(yamlScalar(e.getValue())).append('\n');
                }
            } else if (value != null && !(value instanceof Map)) {
                // Sole-arg wrapper (e.g. dir('subdir') { ... }): use the real
                // parameter name via DescribableModel - works generically for
                // any step without per-step branches.
                String paramName = soleRequiredParamName(name);
                sb.append(childIndent).append(paramName).append(": ").append(yamlScalar(value)).append('\n');
            }
            // Emit nested steps
            sb.append(childIndent).append("steps:\n");
            for (Step child : g.getBody()) {
                emitStep(child, sb, childIndent + "  ");
            }
            return;
        }

        Object value = g.getRawValue();
        // No-arg step: `name: {}` shorthand.
        if (value instanceof Map<?,?> m && m.isEmpty() && raw == null) {
            sb.append(indent).append("- ").append(name).append(": {}\n");
            return;
        }
        // Sole positional value: `name: scalar` shorthand.
        if (value != null && !(value instanceof Map)) {
            sb.append(indent).append("- ").append(name).append(": ").append(yamlScalar(value)).append('\n');
            return;
        }
        // Named-args map: `name:\n  k: v` form. By this point `value` is either
        // null or a non-empty Map (earlier branches returned for empty-map and
        // non-Map cases), so a simple null check suffices.
        if (value != null) {
            Map<?,?> m = (Map<?,?>) value;
            sb.append(indent).append("- ").append(name).append(":\n");
            String childIndent = indent + "    ";
            for (Map.Entry<?,?> e : m.entrySet()) {
                sb.append(childIndent).append(e.getKey()).append(": ").append(yamlScalar(e.getValue())).append('\n');
            }
            return;
        }
        // Fallback when neither rawValue nor a known shape applies.
        sb.append(indent).append("- ").append(name).append(": {}\n");
    }

    /**
     * Finds the name of the sole required parameter for a step. When a step like
     * {@code sh} has one required param ({@code script}), callers can collapse
     * {@code sh: {script: "cmd"}} to the scalar shorthand {@code sh: cmd}.
     * Returns a fallback of {@code "value"} when the descriptor is unavailable.
     */
    private static String soleRequiredParamName(String stepName) {
        try {
            StepDescriptor desc = StepDescriptor.byFunctionName(stepName);
            if (desc == null) return "value";
            DescribableModel<?> model = DescribableModel.of(desc.clazz);
            DescribableParameter sole = null;
            for (DescribableParameter p : model.getParameters()) {
                if (p.isRequired()) {
                    if (sole != null) return "value"; // multiple required
                    sole = p;
                }
            }
            return sole != null ? sole.getName() : "value";
        } catch (Exception e) {
            LOG.log(Level.FINE, "Could not resolve param name for step: " + stepName, e);
            return "value";
        }
    }

    /**
     * Quote a YAML scalar conservatively. Booleans/numbers pass through bare;
     * strings that contain GString-ish {@code ${...}}, leading/trailing
     * whitespace, embedded newlines, or YAML-significant characters are
     * double-quoted. The leading-character check covers the full set of YAML
     * 1.2 indicators (asterisk, ampersand, exclamation, pipe, gt, at, percent,
     * backtick, question, hyphen, comma, square+curly braces, hash) plus
     * quotes, because a single one of those at position 0 (e.g. an env value
     * like {@code '*' + '/' + '0.4.0'}) would otherwise be parsed as an
     * alias / anchor / tag / flow-collection start by SnakeYAML and crash
     * {@code YamlParser}.
     */
    private static String yamlScalar(Object v) {
        if (v == null) return "null";
        if (v instanceof Number || v instanceof Boolean) return v.toString();
        String s = v.toString();
        boolean needsQuoting = s.isEmpty()
                || s.contains("${")
                || s.contains(":")
                || s.contains("#")
                || s.contains("\"")
                || s.contains("'")
                || s.contains("\n")
                || s.startsWith(" ")
                || s.endsWith(" ")
                || isYamlIndicatorStart(s.charAt(0));
        if (!needsQuoting) return s;
        // Double-quote so embedded `${...}` is preserved verbatim for the reverse
        // converter to detect via needsGString.
        return "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
    }

    /** YAML 1.2 reserved leading indicators that switch a scalar to a structural construct. */
    private static boolean isYamlIndicatorStart(char c) {
        switch (c) {
            case '*': case '&': case '!': case '|': case '>':
            case '@': case '%': case '`': case '?': case '-':
            case ',': case '[': case ']': case '{': case '}':
                return true;
            default: return false;
        }
    }
}
