package io.jenkins.plugins.pipeline_as_yaml_ng.model.parameter;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import com.fasterxml.jackson.databind.deser.std.StdDeserializer;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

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

    public enum Kind { STRING, BOOLEAN_PARAM, CHOICE, TEXT, PASSWORD }

    private Kind kind;
    private String name;
    private String defaultValue;
    private String description;
    private List<String> choices;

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
                throw new IOException("Unknown parameter type. Supported: string, booleanParam, choice, text, password. Got keys: " + node.fieldNames());
            }

            return param;
        }

        private void populate(ParameterDefinition param, JsonNode inner) {
            if (inner.has("name")) param.setName(inner.get("name").asText());
            if (inner.has("defaultValue")) param.setDefaultValue(inner.get("defaultValue").asText());
            if (inner.has("description")) param.setDescription(inner.get("description").asText());
        }
    }
}
