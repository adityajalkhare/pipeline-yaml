package io.jenkins.plugins.pipeline.yaml.converter.forward;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import io.jenkins.plugins.pipeline.yaml.converter.IndentedWriter;
import io.jenkins.plugins.pipeline.yaml.model.PipelineRoot;
import io.jenkins.plugins.pipeline.yaml.model.ScriptedPipeline;
import io.jenkins.plugins.pipeline.yaml.model.ScriptedStage;
import io.jenkins.plugins.pipeline.yaml.model.step.Step;
import io.jenkins.plugins.pipeline.yaml.model.step.StepDeserializer;
import io.jenkins.plugins.pipeline.yaml.model.post.Post;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.List;
import java.util.Map;

/**
 * Generates Scripted Pipeline Groovy from a {@code scripted:} YAML model tree.
 *
 * <p>Output shape:
 * <pre>
 * // preamble: @Library, helpers, vars, commands, properties([...])
 *
 * node('label') {
 *     try {
 *         stage('S1') {
 *             // steps
 *         }
 *         // or: if (when.expression) { stage('S2') { ... } }
 *         // or: parallel(branch1: { ... }, branch2: { ... })
 *     } catch (err) {
 *         // failure steps
 *         throw err
 *     } finally {
 *         // always / success / unstable steps
 *     }
 * }
 * </pre>
 *
 * <p>Step emission delegates to {@link DeclarativeForwardConverter} (same package) via
 * {@code step.accept(stepEmitter)}, sharing preamble helpers and quoting utilities.
 */
public class ScriptedForwardConverter {

    private static final ObjectMapper YAML_MAPPER = new ObjectMapper(new YAMLFactory());

    /**
     * Generates Groovy source from a parsed YAML tree whose root has a non-null
     * {@link PipelineRoot#getScripted()} block.
     */
    public String generate(PipelineRoot root) {
        StringWriter sw = new StringWriter();
        IndentedWriter out = new IndentedWriter(new PrintWriter(sw));

        // Create a DeclarativeForwardConverter to delegate preamble + step emission.
        DeclarativeForwardConverter emitter = new DeclarativeForwardConverter();
        emitter.initEmitter(out, true, root);

        ScriptedPipeline scripted = root.getScripted();

        // Shared preamble: vars, commands, properties
        emitter.writeSharedPreamble(root);

        // Raw preamble code (helper functions, @Library, etc.) before node()
        List<String> preamble = root.getPreamble();
        if (preamble != null) {
            for (String code : preamble) {
                for (String line : code.split("\n")) {
                    out.line(line);
                }
            }
            out.blank();
        }

        // node('label') { ... }
        String agentLabel = resolveNodeLabel(scripted.getAgent());
        if (agentLabel != null && !agentLabel.isEmpty()) {
            out.openBlock("node('" + escapeGroovyString(agentLabel) + "')");
        } else {
            out.openBlock("node");
        }

        // options: emit as nested wrapper calls
        List<Object> options = scripted.getOptions();
        int optionCount = 0;
        if (options != null && !options.isEmpty()) {
            for (Object opt : options) {
                if (opt instanceof Map<?, ?> map && map.size() == 1) {
                    @SuppressWarnings("unchecked")
                    Map.Entry<String, Object> entry = ((Map<String, Object>) map).entrySet().iterator().next();
                    String call = buildOptionCall(entry.getKey(), entry.getValue());
                    out.openBlock(call);
                    optionCount++;
                }
            }
        }

        // init: code inside node() before stages
        List<String> init = scripted.getInit();
        if (init != null) {
            for (String code : init) {
                for (String line : code.split("\n")) {
                    out.line(line);
                }
            }
        }

        Post post = scripted.getPost();
        boolean hasPost = post != null && hasAnyPostSteps(post);

        if (hasPost) {
            out.line("try {");
            out.indent();
        }

        writeStages(scripted.getStages(), out, emitter);

        if (hasPost) {
            out.dedent();
            boolean hasFailure = hasSectionSteps(post.getFailure());
            boolean hasSuccess = hasSectionSteps(post.getSuccess());
            boolean hasUnstable = hasSectionSteps(post.getUnstable());
            boolean hasAlways = hasSectionSteps(post.getAlways())
                    || hasSuccess || hasUnstable
                    || hasSectionSteps(post.getAborted())
                    || hasSectionSteps(post.getChanged())
                    || hasSectionSteps(post.getCleanup());

            if (hasFailure) {
                out.line("} catch (err) {");
                out.indent();
                emitSteps(post.getFailure(), emitter);
                out.line("throw err");
                out.dedent();
            }

            if (hasAlways) {
                out.line("} finally {");
                out.indent();
                emitSteps(post.getAlways(), emitter);
                if (hasSuccess) {
                    out.line("if (currentBuild.result == null || currentBuild.result == 'SUCCESS') {");
                    out.indent();
                    emitSteps(post.getSuccess(), emitter);
                    out.dedent();
                    out.line("}");
                }
                if (hasUnstable) {
                    out.line("if (currentBuild.result == 'UNSTABLE') {");
                    out.indent();
                    emitSteps(post.getUnstable(), emitter);
                    out.dedent();
                    out.line("}");
                }
                if (hasSectionSteps(post.getAborted())) {
                    emitSteps(post.getAborted(), emitter);
                }
                if (hasSectionSteps(post.getChanged())) {
                    emitSteps(post.getChanged(), emitter);
                }
                if (hasSectionSteps(post.getCleanup())) {
                    emitSteps(post.getCleanup(), emitter);
                }
                out.dedent();
            }

            out.line("}");
        }

        // Close option wrapper blocks (reverse order of opening)
        for (int i = 0; i < optionCount; i++) {
            out.closeBlock();
        }

        out.closeBlock(); // node

        out.getPw().flush();
        String groovy = sw.toString();
        groovy = groovy.replace("${vars.", "${");
        return groovy;
    }

    @SuppressWarnings("unchecked")
    private void writeStages(List<ScriptedStage> stages, IndentedWriter out, DeclarativeForwardConverter emitter) {
        if (stages == null) return;
        for (ScriptedStage stage : stages) {
            writeStage(stage, out, emitter);
        }
    }

    @SuppressWarnings("unchecked")
    private void writeStage(ScriptedStage stage, IndentedWriter out, DeclarativeForwardConverter emitter) {
        String stageName = stage.getName() != null ? stage.getName() : "(unnamed)";

        boolean hasWhen = stage.getWhen() != null
                && stage.getWhen().getExpression() != null
                && !stage.getWhen().getExpression().isBlank();

        boolean hasStageAgent = stage.getAgent() != null;
        String stageLabel = hasStageAgent ? resolveNodeLabel(stage.getAgent()) : null;

        if (hasWhen) {
            out.line("if (" + stage.getWhen().getExpression() + ") {");
            out.indent();
        }

        if (hasStageAgent && stageLabel != null && !stageLabel.isEmpty()) {
            out.openBlock("node('" + escapeGroovyString(stageLabel) + "')");
        }

        out.openBlock("stage('" + escapeGroovyString(stageName) + "')");

        Map<String, Object> parallel = stage.getParallel();
        if (parallel != null && !parallel.isEmpty()) {
            // parallel(branch1: { step1; step2 }, branch2: { ... })
            // Each value is a List<Step> (or raw List of maps from Jackson, resolved on the fly)
            StringBuilder call = new StringBuilder("parallel(");
            boolean first = true;
            for (Map.Entry<String, Object> entry : parallel.entrySet()) {
                if (!first) call.append(",");
                first = false;
                String branchName = escapeGroovyString(entry.getKey());
                // Emit the parallel call with trailing open-brace on the same line
                out.line(call + "'" + branchName + "': {");
                call.setLength(0);
                out.indent();
                Object branchSteps = entry.getValue();
                emitRawStepList(branchSteps, emitter);
                out.dedent();
                out.line("}");
            }
            // Close the parallel() call
            out.line(")");
        } else {
            emitSteps(stage.getSteps(), emitter);
        }

        out.closeBlock(); // stage

        if (hasStageAgent && stageLabel != null && !stageLabel.isEmpty()) {
            out.closeBlock(); // node
        }

        if (hasWhen) {
            out.dedent();
            out.line("}");
        }
    }

    private void emitSteps(List<Step> steps, DeclarativeForwardConverter emitter) {
        if (steps == null) return;
        for (Step step : steps) {
            step.accept(emitter);
        }
    }

    /** Emits steps from a raw object that is either a List<Step> (already deserialized) or
     *  a raw List of maps (when coming from a Map<String,Object> value in parallel branches). */
    @SuppressWarnings("unchecked")
    private void emitRawStepList(Object rawList, DeclarativeForwardConverter emitter) {
        if (rawList == null) return;
        if (!(rawList instanceof List<?> list)) return;
        for (Object item : list) {
            if (item instanceof Step step) {
                step.accept(emitter);
            } else {
                try {
                    com.fasterxml.jackson.databind.JsonNode node = YAML_MAPPER.valueToTree(item);
                    com.fasterxml.jackson.core.JsonParser jp = node.traverse(YAML_MAPPER);
                    jp.nextToken();
                    StepDeserializer sd = new StepDeserializer();
                    Step step = sd.deserialize(jp, YAML_MAPPER.getDeserializationContext());
                    if (step != null) step.accept(emitter);
                } catch (Exception e) {
                    emitter.out.line("// Failed to emit parallel branch step: " + e.getMessage());
                }
            }
        }
    }

    /**
     * Resolves the {@code agent:} field on a {@link ScriptedPipeline} or
     * {@link ScriptedStage} to a node label string.
     *
     * <p>Supported shapes:
     * <ul>
     *   <li>{@code "label"} - plain string</li>
     *   <li>{@code "any"} or {@code null} - returns empty string (bare {@code node})</li>
     * </ul>
     */
    private String resolveNodeLabel(Object agent) {
        if (agent == null) return "";
        String s = agent.toString().trim();
        if (s.equalsIgnoreCase("any") || s.isEmpty()) return "";
        return s;
    }

    private static boolean hasAnyPostSteps(Post post) {
        return hasSectionSteps(post.getAlways())
                || hasSectionSteps(post.getFailure())
                || hasSectionSteps(post.getSuccess())
                || hasSectionSteps(post.getUnstable())
                || hasSectionSteps(post.getAborted())
                || hasSectionSteps(post.getChanged())
                || hasSectionSteps(post.getCleanup());
    }

    private static boolean hasSectionSteps(List<Step> steps) {
        return steps != null && !steps.isEmpty();
    }

    /**
     * Builds the Groovy call expression for an option wrapper.
     * E.g., {timeout: {time: 30, unit: MINUTES}} → "timeout(time: 30, unit: 'MINUTES')"
     *       {timestamps: true} → "timestamps"
     *       {retry: 3} → "retry(3)"
     */
    @SuppressWarnings("unchecked")
    private static String buildOptionCall(String name, Object value) {
        if (value instanceof Boolean && (Boolean) value) {
            return name;
        }
        if (value instanceof Number) {
            return name + "(" + value + ")";
        }
        if (value instanceof String s) {
            return name + "('" + escapeGroovyString(s) + "')";
        }
        if (value instanceof Map<?, ?> map) {
            StringBuilder sb = new StringBuilder(name).append("(");
            boolean first = true;
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                if (!first) sb.append(", ");
                first = false;
                sb.append(entry.getKey()).append(": ");
                sb.append(groovyLiteral(entry.getValue()));
            }
            sb.append(")");
            return sb.toString();
        }
        return name + "(" + value + ")";
    }

    /** Converts a value to a Groovy literal for option arguments. */
    @SuppressWarnings("unchecked")
    private static String groovyLiteral(Object value) {
        if (value == null) return "null";
        if (value instanceof Boolean || value instanceof Number) return value.toString();
        if (value instanceof String s) return "'" + escapeGroovyString(s) + "'";
        if (value instanceof List<?> list) {
            StringBuilder sb = new StringBuilder("[");
            boolean first = true;
            for (Object item : list) {
                if (!first) sb.append(", ");
                first = false;
                sb.append(groovyLiteral(item));
            }
            sb.append("]");
            return sb.toString();
        }
        if (value instanceof Map<?, ?> map) {
            StringBuilder sb = new StringBuilder("[");
            boolean first = true;
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                if (!first) sb.append(", ");
                first = false;
                sb.append(entry.getKey()).append(": ").append(groovyLiteral(entry.getValue()));
            }
            sb.append("]");
            return sb.toString();
        }
        return "'" + escapeGroovyString(value.toString()) + "'";
    }

    private static String escapeGroovyString(String s) {
        return DeclarativeForwardConverter.escape(s);
    }
}
