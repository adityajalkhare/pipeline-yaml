package io.jenkins.plugins.pipeline_as_yaml_ng.model.tool;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import com.fasterxml.jackson.databind.deser.std.StdDeserializer;

import java.io.IOException;
import java.util.Iterator;
import java.util.Map;

/**
 * A single entry under {@code tools:}.
 *
 * <pre>
 * tools:
 *   - maven: "3.8.6"
 *   - jdk: "17"
 *   - gradle: "7.6"
 * </pre>
 */
@JsonDeserialize(using = ToolDefinition.Deserializer.class)
public class ToolDefinition {

    private String toolType;
    private String version;

    public String getToolType() { return toolType; }
    public void setToolType(String toolType) { this.toolType = toolType; }

    public String getVersion() { return version; }
    public void setVersion(String version) { this.version = version; }

    // -----------------------------------------------------------------------

    public static class Deserializer extends StdDeserializer<ToolDefinition> {

        public Deserializer() { super(ToolDefinition.class); }

        @Override
        public ToolDefinition deserialize(JsonParser p, DeserializationContext ctx) throws IOException {
            JsonNode node = p.getCodec().readTree(p);
            ToolDefinition tool = new ToolDefinition();

            if (node.isObject()) {
                Iterator<Map.Entry<String, JsonNode>> fields = node.fields();
                if (fields.hasNext()) {
                    Map.Entry<String, JsonNode> entry = fields.next();
                    tool.setToolType(entry.getKey());
                    tool.setVersion(entry.getValue().asText());
                }
            } else if (node.isTextual()) {
                tool.setToolType(node.asText());
            }
            return tool;
        }
    }
}
