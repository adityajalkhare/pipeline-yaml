package io.jenkins.plugins.pipeline.yaml.model.parameter;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import com.fasterxml.jackson.databind.deser.std.StdDeserializer;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Represents a single parameter definition under {@code parameters:}.
 *
 * Supports: string, booleanParam, choice, text, password.
 *
 * <pre>
 * parameters:
 *   - string:
 *       name: VERSION
 *       defaultValue: latest
 *   - booleanParam:
 *       name: DRY_RUN
 *       defaultValue: false
 *   - choice:
 *       name: ENV
 *       choices: [dev, staging, prod]
 * </pre>
 */
@JsonDeserialize(using = ParameterDefinition.Deserializer.class)
public class ParameterDefinition {

    public enum Kind { STRING, BOOLEAN_PARAM, CHOICE, TEXT, PASSWORD, UNKNOWN }

    private Kind kind;
    private String name;
    private String defaultValue;
    private String description;
    private List<String> choices;
    /** For {@link Kind#UNKNOWN}: the original Groovy step name (e.g. {@code separator}). */
    private String unknownType;
    /** For {@link Kind#UNKNOWN}: raw inner property map preserved verbatim for round-trip. */
    private Map<String, Object> unknownProps;

    public Kind getKind() { return kind; }
    public void setKind(Kind kind) { this.kind = kind; }

    public String getName() { return name; }
    public void setName(String name) { this.name = name; }

    public String getDefaultValue() { return defaultValue; }
    public void setDefaultValue(String defaultValue) { this.defaultValue = defaultValue; }

    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }

    public List<String> getChoices() { return choices; }
    public void setChoices(List<String> choices) { this.choices = choices; }

    public String getUnknownType() { return unknownType; }
    public void setUnknownType(String unknownType) { this.unknownType = unknownType; }

    public Map<String, Object> getUnknownProps() { return unknownProps; }
    public void setUnknownProps(Map<String, Object> unknownProps) { this.unknownProps = unknownProps; }

    public static class Deserializer extends StdDeserializer<ParameterDefinition> {

        public Deserializer() {
            super(ParameterDefinition.class);
        }

        @Override
        public ParameterDefinition deserialize(JsonParser p, DeserializationContext ctx) throws IOException {
            JsonNode node = p.getCodec().readTree(p);
            ParameterDefinition param = new ParameterDefinition();

            JsonNode inner;
            if ((inner = node.get("string")) != null) {
                param.setKind(Kind.STRING);
                populate(param, inner);
            } else if ((inner = node.get("booleanParam")) != null) {
                param.setKind(Kind.BOOLEAN_PARAM);
                populate(param, inner);
            } else if ((inner = node.get("choice")) != null) {
                param.setKind(Kind.CHOICE);
                populate(param, inner);
                if (inner.has("choices")) {
                    List<String> choices = new ArrayList<>();
                    inner.get("choices").forEach(c -> choices.add(c.asText()));
                    param.setChoices(choices);
                }
            } else if ((inner = node.get("text")) != null) {
                param.setKind(Kind.TEXT);
                populate(param, inner);
            } else if ((inner = node.get("password")) != null) {
                param.setKind(Kind.PASSWORD);
                populate(param, inner);
            } else {
                // GAP-AST-PARAMETER-LINKEDHASH: preserve unknown plugin parameter types
                // (e.g. `separator`, `cascadeChoiceParameter`) by capturing the type name and
                // raw inner property map. Reverse converter regenerates `<type>(props...)`.
                Iterator<String> it = node.fieldNames();
                if (it.hasNext()) {
                    String typeName = it.next();
                    JsonNode inner2 = node.get(typeName);
                    if (inner2 != null && inner2.isObject() && !it.hasNext()) {
                        param.setKind(Kind.UNKNOWN);
                        param.setUnknownType(typeName);
                        Map<String, Object> props = new LinkedHashMap<>();
                        inner2.fields().forEachRemaining(e -> props.put(e.getKey(), jsonNodeToObject(e.getValue())));
                        param.setUnknownProps(props);
                        return param;
                    }
                }
                throw new IOException("Unknown parameter type. Supported: string, booleanParam, choice, text, password. Got keys: " + iteratorToList(node.fieldNames()));
            }

            return param;
        }

        private static List<String> iteratorToList(Iterator<String> it) {
            List<String> out = new ArrayList<>();
            it.forEachRemaining(out::add);
            return out;
        }

        private static Object jsonNodeToObject(JsonNode n) {
            if (n == null || n.isNull()) return null;
            if (n.isTextual()) return n.asText();
            if (n.isBoolean()) return n.asBoolean();
            if (n.isInt() || n.isLong()) return n.asLong();
            if (n.isFloatingPointNumber()) return n.asDouble();
            if (n.isArray()) {
                List<Object> list = new ArrayList<>();
                n.forEach(c -> list.add(jsonNodeToObject(c)));
                return list;
            }
            if (n.isObject()) {
                Map<String, Object> map = new LinkedHashMap<>();
                n.fields().forEachRemaining(e -> map.put(e.getKey(), jsonNodeToObject(e.getValue())));
                return map;
            }
            return n.asText();
        }

        private void populate(ParameterDefinition param, JsonNode inner) {
            if (inner.has("name")) param.setName(inner.get("name").asText());
            if (inner.has("defaultValue")) param.setDefaultValue(inner.get("defaultValue").asText());
            if (inner.has("description")) param.setDescription(inner.get("description").asText());
        }
    }
}
