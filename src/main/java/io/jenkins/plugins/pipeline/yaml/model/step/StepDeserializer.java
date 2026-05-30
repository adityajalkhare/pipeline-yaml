package io.jenkins.plugins.pipeline.yaml.model.step;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.deser.std.StdDeserializer;
import io.jenkins.plugins.pipeline.yaml.model.step.control.EachStep;
import io.jenkins.plugins.pipeline.yaml.model.step.control.IfStep;
import io.jenkins.plugins.pipeline.yaml.model.step.control.ItemsExpression;
import io.jenkins.plugins.pipeline.yaml.model.step.control.SwitchStep;
import io.jenkins.plugins.pipeline.yaml.model.step.control.TryCatchStep;
import io.jenkins.plugins.pipeline.yaml.model.step.control.WhileStep;
import io.jenkins.plugins.pipeline.yaml.model.step.generic.GenericStep;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Deserializes a step entry from a YAML list.
 *
 * Each step is a map with a single key identifying the step type. The value
 * is either a scalar (shorthand) or a map of parameters.
 */
public class StepDeserializer extends StdDeserializer<Step> {

    public StepDeserializer() {
        super(Step.class);
    }

    @Override
    public Step deserialize(JsonParser p, DeserializationContext ctx) throws IOException {
        JsonNode node = p.getCodec().readTree(p);

        if (!node.isObject() || node.size() == 0) {
            throw new IOException("A step must be a YAML map with exactly one key identifying the step type. Got: " + node);
        }

        String stepKey = node.fieldNames().next();
        JsonNode value = node.get(stepKey);

        return switch (stepKey) {
            // --- Universal Groovy escape hatch ---
            // `- groovy: |` at any step-bearing position carries opaque Groovy text.
            // Becomes a GenericStep with stepName=null and Step.groovy populated; the
            // visitor emits the captured text verbatim. See Step.groovy javadoc for the
            // Tier-1 typed-script-fallback rationale.
            case "groovy" -> {
                GenericStep gs = new GenericStep();
                if (value != null && value.isTextual()) {
                    gs.setGroovy(value.asText());
                } else if (value != null && value.isObject()) {
                    // YAML treats unquoted { ... } as a flow mapping, e.g.
                    // `groovy: { this.sh(echo done) }` parses as {key: null}.
                    // Reconstruct as a Groovy closure wrapping the key text.
                    if (value.size() == 1) {
                        String key = value.fieldNames().next();
                        JsonNode val = value.get(key);
                        if (val == null || val.isNull()) {
                            gs.setGroovy("{ " + key + " }");
                        } else {
                            gs.setGroovy("{ " + key + ": " + val.asText() + " }");
                        }
                    } else {
                        // Multiple keys - reconstruct as best we can
                        StringBuilder sb = new StringBuilder("{ ");
                        var fields = value.fields();
                        while (fields.hasNext()) {
                            var entry = fields.next();
                            sb.append(entry.getKey());
                            if (entry.getValue() != null && !entry.getValue().isNull()) {
                                sb.append(": ").append(entry.getValue().asText());
                            }
                            if (fields.hasNext()) sb.append("; ");
                        }
                        sb.append(" }");
                        gs.setGroovy(sb.toString());
                    }
                } else if (value != null && !value.isNull()) {
                    throw new IOException("`groovy:` must be a YAML string. Got: " + value.getNodeType());
                }
                yield gs;
            }
            // --- Phase 0 core ---
            // sh, bat, echo, powershell/pwsh: routed through generic path. Multi-line
            // scripts are detected by the generator using the step name.
            case "sh", "bat", "echo", "powershell", "pwsh" -> deserializeGeneric(p, ctx, stepKey, value);
            // checkout: generic path. visitGeneric special-cases the bare `scm` identifier
            // and the `$class:` map form is already handled by groovyMapLiteral.
            case "checkout" -> deserializeGeneric(p, ctx, stepKey, value);
            // withCredentials: generic path. bindings handled via ArgKind.LIST_OF_DESCRIBABLE
            // in the registry; deserializer keeps the YAML map shape (`- string: {...}`).
            case "withCredentials" -> deserializeGeneric(p, ctx, stepKey, value);
            // script: generic path. Registry seeds bodyKind=RAW_GROOVY_BODY so the textual YAML
            // value is captured into GenericStep.rawBody and emitted verbatim inside `script {}`.
            // --- Phase 1 core additions ---
            // see sh/bat: powershell/pwsh routed through generic path above.
            case "node" -> {
                // Generic path: textual shorthand `node: 'label'` becomes the label field.
                if (value.isTextual()) {
                    com.fasterxml.jackson.databind.node.ObjectNode obj = com.fasterxml.jackson.databind.node.JsonNodeFactory.instance.objectNode();
                    obj.put("label", value.asText());
                    yield deserializeGeneric(p, ctx, stepKey, obj);
                }
                yield deserializeGeneric(p, ctx, stepKey, value);
            }
            case "dir" -> {
                // Generic path: textual shorthand `dir: 'path'` becomes the path field.
                if (value.isTextual()) {
                    com.fasterxml.jackson.databind.node.ObjectNode obj = com.fasterxml.jackson.databind.node.JsonNodeFactory.instance.objectNode();
                    obj.put("path", value.asText());
                    yield deserializeGeneric(p, ctx, stepKey, obj);
                }
                yield deserializeGeneric(p, ctx, stepKey, value);
            }
            case "ws" -> {
                // Generic path: textual shorthand `ws: 'dir'` becomes the dir field.
                if (value.isTextual()) {
                    com.fasterxml.jackson.databind.node.ObjectNode obj = com.fasterxml.jackson.databind.node.JsonNodeFactory.instance.objectNode();
                    obj.put("dir", value.asText());
                    yield deserializeGeneric(p, ctx, stepKey, obj);
                }
                yield deserializeGeneric(p, ctx, stepKey, value);
            }
            case "retry" -> {
                // Generic path: numeric shorthand `retry: 3` becomes the count field.
                if (value.isInt() || value.isNumber()) {
                    com.fasterxml.jackson.databind.node.ObjectNode obj = com.fasterxml.jackson.databind.node.JsonNodeFactory.instance.objectNode();
                    obj.put("count", value.asInt());
                    yield deserializeGeneric(p, ctx, stepKey, obj);
                }
                yield deserializeGeneric(p, ctx, stepKey, value);
            }
            // timeout migrated to generic path.
            // sleep / error: generic path. Numeric / textual shorthand handled by the generic
            // deserializer (raw=Number / raw=String) with positional arg from the registry.
            case "sleep" -> deserializeGeneric(p, ctx, stepKey, value);
            // withEnv: generic path. paramAlias remaps `vars` -> `overrides`.
            case "withEnv" -> deserializeGeneric(p, ctx, stepKey, value);
            case "error" -> deserializeGeneric(p, ctx, stepKey, value);
            // catchError migrated to generic path.
            // --- SCM ---
            case "git" -> {
                // Generic path. Textual shorthand `git: URL` is rewritten to `{ url: URL }` so the
                // generic emitter renders `git(url: '...')` from registry data.
                if (value.isTextual()) {
                    com.fasterxml.jackson.databind.node.ObjectNode obj = com.fasterxml.jackson.databind.node.JsonNodeFactory.instance.objectNode();
                    obj.put("url", value.asText());
                    yield deserializeGeneric(p, ctx, stepKey, obj);
                }
                yield deserializeGeneric(p, ctx, stepKey, value);
            }
            // --- File I/O: migrated to generic path. ---
            // --- Notifications: migrated to generic path (Snippetizer-style). ---
            // --- Reporting: migrated to generic path. ---
            // --- SCM (readTrusted, library): migrated to generic path. ---
            // --- Build ---
            // build: generic path. parameters handled via ArgKind.LIST_OF_DESCRIBABLE.
            case "build" -> deserializeGeneric(p, ctx, stepKey, value);
            // --- Utilities: lock migrated to generic path. ---
            // --- Metadata: migrated to generic path. ---
            // --- Wrapper steps (subset migrated to generic path). ---
            // sshagent / sshAgent: generic path. Both YAML keys normalize to canonical `sshagent`.
            case "sshagent", "sshAgent" -> deserializeGeneric(p, ctx, "sshagent", value);
            case "configFileProvider" -> deserializeGeneric(p, ctx, stepKey, value);
            case "withDockerContainer" -> deserializeGeneric(p, ctx, stepKey, value);
            case "withDockerRegistry" -> deserializeGeneric(p, ctx, stepKey, value);
            case "podTemplate" -> deserializeGeneric(p, ctx, stepKey, value);
            // wrap: generic path. wrapperClass aliases to $class via registry paramAliases.
            case "wrap" -> deserializeGeneric(p, ctx, stepKey, value);
            // --- Control flow ---
            case "if" -> deserializeIfStep(p, ctx, value);
            case "each" -> deserializeEachStep(p, ctx, value);
            case "tryCatch", "try" -> deserializeTryCatchStep(p, ctx, value);
            case "waitUntil" -> {
                // Generic path. Legacy YAML shape `waitUntil: { condition: <step> }` is rewritten
                // to the standard block form `waitUntil: { steps: [<step>] }` so the generic
                // emitter renders `waitUntil(...) { <body> }`. Boolean coercion of the body is
                // handled by the registry flag StepDescriptorEntry.bodyReturnsBoolean.
                yield deserializeGeneric(p, ctx, stepKey, rewriteLegacyWaitUntil(value));
            }
            case "while" -> deserializeWhileStep(p, ctx, value);
            case "switch" -> deserializeSwitchStep(p, ctx, value);
            // --- Generic fallback ---
            default -> deserializeGeneric(p, ctx, stepKey, value);
        };
    }

    // -----------------------------------------------------------------------
    // Shared helper: deserialize a JSON array node into List<Step>
    // -----------------------------------------------------------------------

    private List<Step> deserializeStepList(JsonParser p, DeserializationContext ctx, JsonNode arrayNode) throws IOException {
        List<Step> list = new ArrayList<>();
        if (arrayNode == null || !arrayNode.isArray()) return list;
        for (JsonNode stepNode : arrayNode) {
            JsonParser sp = stepNode.traverse(p.getCodec());
            sp.nextToken();
            list.add(deserialize(sp, ctx));
        }
        return list;
    }

    // -----------------------------------------------------------------------
    // Phase 1 deserializers
    // -----------------------------------------------------------------------

    /** Generic wrapper step with a single string field (e.g. label) and nested steps. */
    private <T> T deserializeWrapperStep(JsonParser p, DeserializationContext ctx, JsonNode value, T step, String scalarField) throws IOException {
        // No-op; callers handle their own specialization. Used as target for node:.
        // Delegate to specific helpers instead.
        return step;
    }

    // sleep, error, git migrated to generic path. The dispatcher handles textual / numeric
    // shorthand by promoting the scalar into a single-key object node before delegating to
    // deserializeGeneric, so registry-driven positional/named arg rendering applies.

    /**
     * Rewrites the legacy {@code waitUntil: { condition: <step>, ... }} YAML shape into the
     * standard block form {@code waitUntil: { steps: [<step>], ... }} so the generic emitter
     * can render it as a normal block-bearing step. Other shapes pass through unchanged.
     */
    private static JsonNode rewriteLegacyWaitUntil(JsonNode value) {
        if (value == null || !value.isObject() || !value.has("condition") || value.has("steps")) {
            return value;
        }
        com.fasterxml.jackson.databind.node.ObjectNode rewritten =
                com.fasterxml.jackson.databind.node.JsonNodeFactory.instance.objectNode();
        java.util.Iterator<java.util.Map.Entry<String, JsonNode>> fields = value.fields();
        com.fasterxml.jackson.databind.node.ArrayNode steps =
                com.fasterxml.jackson.databind.node.JsonNodeFactory.instance.arrayNode();
        while (fields.hasNext()) {
            java.util.Map.Entry<String, JsonNode> e = fields.next();
            if ("condition".equals(e.getKey())) {
                steps.add(e.getValue());
            } else {
                rewritten.set(e.getKey(), e.getValue());
            }
        }
        rewritten.set("steps", steps);
        return rewritten;
    }

    // withEnv migrated to generic path (paramAliases: vars -> overrides).

    private IfStep deserializeIfStep(JsonParser p, DeserializationContext ctx, JsonNode value) throws IOException {
        IfStep step = new IfStep();
        if (value.isObject()) {
            if (value.has("condition")) step.setCondition(value.get("condition").asText());
            // Accept both "then" and "steps" as the body
            if (value.has("then")) step.setThen(deserializeStepList(p, ctx, value.get("then")));
            else if (value.has("steps")) step.setThen(deserializeStepList(p, ctx, value.get("steps")));
            // elseIf chains
            if (value.has("elseIf")) {
                List<IfStep.ElseIfClause> clauses = new java.util.ArrayList<>();
                for (JsonNode clauseNode : value.get("elseIf")) {
                    IfStep.ElseIfClause clause = new IfStep.ElseIfClause();
                    if (clauseNode.has("condition")) clause.setCondition(clauseNode.get("condition").asText());
                    if (clauseNode.has("then")) clause.setThen(deserializeStepList(p, ctx, clauseNode.get("then")));
                    else if (clauseNode.has("steps")) clause.setThen(deserializeStepList(p, ctx, clauseNode.get("steps")));
                    clauses.add(clause);
                }
                step.setElseIf(clauses);
            }
            if (value.has("else")) step.setOtherwise(deserializeStepList(p, ctx, value.get("else")));
        }
        return step;
    }

    private TryCatchStep deserializeTryCatchStep(JsonParser p, DeserializationContext ctx, JsonNode value) throws IOException {
        TryCatchStep step = new TryCatchStep();
        if (value.isObject()) {
            if (value.has("steps")) step.setSteps(deserializeStepList(p, ctx, value.get("steps")));
            if (value.has("catch")) {
                JsonNode catchNode = value.get("catch");
                TryCatchStep.CatchClause clause = new TryCatchStep.CatchClause();
                if (catchNode.isArray()) {
                    // catch: [step list] shorthand
                    clause.setSteps(deserializeStepList(p, ctx, catchNode));
                } else if (catchNode.isObject()) {
                    if (catchNode.has("type")) clause.setExceptionType(catchNode.get("type").asText());
                    if (catchNode.has("variable")) clause.setVariable(catchNode.get("variable").asText());
                    if (catchNode.has("steps")) clause.setSteps(deserializeStepList(p, ctx, catchNode.get("steps")));
                }
                step.setCatchClause(clause);
            }
            if (value.has("finally")) step.setFinallySteps(deserializeStepList(p, ctx, value.get("finally")));
        }
        return step;
    }

    private WhileStep deserializeWhileStep(JsonParser p, DeserializationContext ctx, JsonNode value) throws IOException {
        WhileStep step = new WhileStep();
        if (value.isObject()) {
            if (value.has("condition")) step.setCondition(value.get("condition").asText());
            if (value.has("steps")) step.setSteps(deserializeStepList(p, ctx, value.get("steps")));
        }
        return step;
    }

    private SwitchStep deserializeSwitchStep(JsonParser p, DeserializationContext ctx, JsonNode value) throws IOException {
        SwitchStep step = new SwitchStep();
        if (value.isObject()) {
            if (value.has("on")) step.setOn(value.get("on").asText());
            if (value.has("cases")) {
                List<SwitchStep.CaseClause> cases = new java.util.ArrayList<>();
                for (JsonNode caseNode : value.get("cases")) {
                    // Handle "default:" inside cases array
                    if (caseNode.has("default")) {
                        JsonNode defaultBody = caseNode.get("default");
                        if (defaultBody.isObject() && defaultBody.has("steps")) {
                            step.setDefaultSteps(deserializeStepList(p, ctx, defaultBody.get("steps")));
                        } else if (defaultBody.isArray()) {
                            step.setDefaultSteps(deserializeStepList(p, ctx, defaultBody));
                        }
                        continue;
                    }
                    SwitchStep.CaseClause clause = new SwitchStep.CaseClause();
                    if (caseNode.has("case")) clause.setValue(caseNode.get("case").asText());
                    if (caseNode.has("steps")) clause.setSteps(deserializeStepList(p, ctx, caseNode.get("steps")));
                    if (caseNode.has("terminator")) clause.setTerminator(caseNode.get("terminator").asText());
                    cases.add(clause);
                }
                step.setCases(cases);
            }
            // Also support top-level "default:" key
            if (value.has("default")) step.setDefaultSteps(deserializeStepList(p, ctx, value.get("default")));
        }
        return step;
    }

    // -----------------------------------------------------------------------
    // New helper methods for Steps 10-12
    // -----------------------------------------------------------------------


    // sshagent, configFileProvider, withDockerRegistry, podTemplate migrated to generic path.
    // withDockerContainer migrated to FluentEmitter (Phase 6) - flows through deserializeGeneric.

    // wrap migrated to generic path (paramAliases handles wrapperClass -> $class).

    private EachStep deserializeEachStep(JsonParser p, DeserializationContext ctx, JsonNode value) throws IOException {
        EachStep step = new EachStep();
        if (value.isObject()) {
            if (value.has("items")) {
                JsonParser ip = value.get("items").traverse(p.getCodec());
                ip.nextToken();
                step.setItems(ctx.readValue(ip, ItemsExpression.class));
            }
            if (value.has("as")) step.setAs(value.get("as").asText());
            if (value.has("steps")) step.setSteps(deserializeStepList(p, ctx, value.get("steps")));
        }
        return step;
    }

    private GenericStep deserializeGeneric(JsonParser p, DeserializationContext ctx, String stepKey, JsonNode value) throws IOException {
        GenericStep step = new GenericStep();
        step.setStepName(stepKey);
        // Steps whose body is opaque Groovy source text (registry bodyKind=RAW_GROOVY_BODY,
        // currently only `script`) capture the YAML scalar verbatim into rawBody. The emitter
        // pastes the lines straight into `script { ... }` without any step-list interpretation.
        var rawBodyEntry = io.jenkins.plugins.pipeline.yaml.registry.StepRegistry.instance().get(stepKey);
        if (rawBodyEntry != null && rawBodyEntry.getBodyKind() == io.jenkins.plugins.pipeline.yaml.registry.ArgKind.RAW_GROOVY_BODY) {
            if (value != null && value.isTextual()) {
                step.setRawBody(value.asText());
                return step;
            }
            if (value != null && value.isObject() && value.has("body") && value.get("body").isTextual()) {
                step.setRawBody(value.get("body").asText());
                return step;
            }
        }
        if (value == null || value.isNull() || value.isMissingNode()) {
            step.setRawValue(null);
        } else if (value.isTextual()) {
            step.setRawValue(value.asText());
        } else if (value.isNumber()) {
            step.setRawValue(value.numberValue());
        } else if (value.isBoolean()) {
            step.setRawValue(value.booleanValue());
        } else if (value.isObject()) {
            // Extract `as:` (capture target) so it does not leak as a named param.
            if (value.has("as")) {
                step.setCaptureAs(value.get("as").asText());
            }
            // Extract optional `scope:` (binding|env|both) - sibling of `as:`.
            if (value.has("scope")) {
                step.setCaptureScope(Step.CaptureScope.fromString(value.get("scope").asText()));
            }
            // Extract `steps:` (block body) when the registry says this step takes a block,
            // or, when the registry has no entry, when `steps:` is structurally a step list.
            JsonNode stepsNode = value.get("steps");
            boolean treatAsBlock = false;
            if (stepsNode != null && stepsNode.isArray()) {
                var entry = io.jenkins.plugins.pipeline.yaml.registry.StepRegistry.instance().get(stepKey);
                if (entry != null) {
                    treatAsBlock = entry.takesBlock();
                } else {
                    // Structural fallback: array of single-key objects looks like a step list.
                    treatAsBlock = isStepListShape(stepsNode);
                }
            }
            Map<String, Object> map = jsonNodeToMap(value);
            map.remove("as");
            map.remove("scope");
            if (treatAsBlock) {
                map.remove("steps");
                step.setBody(deserializeStepList(p, ctx, stepsNode));
            }
            step.setRawValue(map);
        } else if (value.isArray()) {
            step.setRawValue(jsonNodeToList(value));
        } else {
            step.setRawValue(value.toString());
        }
        return step;
    }

    private static boolean isStepListShape(JsonNode arrayNode) {
        if (arrayNode == null || !arrayNode.isArray() || arrayNode.size() == 0) return false;
        for (JsonNode el : arrayNode) {
            if (!el.isObject() || el.size() != 1) return false;
        }
        return true;
    }

    /** Recursively converts a JsonNode object to a Map preserving nested structure. */
    @SuppressWarnings("unchecked")
    private static Map<String, Object> jsonNodeToMap(JsonNode node) {
        Map<String, Object> map = new LinkedHashMap<>();
        Iterator<Map.Entry<String, JsonNode>> fields = node.fields();
        while (fields.hasNext()) {
            Map.Entry<String, JsonNode> field = fields.next();
            map.put(field.getKey(), jsonNodeToObject(field.getValue()));
        }
        return map;
    }

    private static List<Object> jsonNodeToList(JsonNode node) {
        List<Object> list = new ArrayList<>();
        for (JsonNode element : node) {
            list.add(jsonNodeToObject(element));
        }
        return list;
    }

    private static Object jsonNodeToObject(JsonNode node) {
        if (node.isTextual()) return node.asText();
        if (node.isBoolean()) return node.asBoolean();
        if (node.isInt()) return node.asInt();
        if (node.isLong()) return node.asLong();
        if (node.isDouble() || node.isFloat()) return node.asDouble();
        if (node.isObject()) return jsonNodeToMap(node);
        if (node.isArray()) return jsonNodeToList(node);
        if (node.isNull()) return null;
        return node.toString();
    }

}
