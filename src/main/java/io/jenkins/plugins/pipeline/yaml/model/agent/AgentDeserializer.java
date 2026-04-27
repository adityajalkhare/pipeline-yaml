package io.jenkins.plugins.pipeline.yaml.model.agent;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.deser.std.StdDeserializer;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Deserializes the flexible {@code agent:} field.
 *
 * Handles:
 * <ul>
 *   <li>{@code agent: any}</li>
 *   <li>{@code agent: none}</li>
 *   <li>{@code agent: my-label}  (bare string = label)</li>
 *   <li>{@code agent: { label: my-label }}</li>
 *   <li>{@code agent: { kubernetes: {...} }}</li>
 *   <li>{@code agent: { docker: {...} }}</li>
 *   <li>{@code agent: { dockerfile: {...} }}</li>
 *   <li>{@code agent: { node: {...} }}</li>
 * </ul>
 */
public class AgentDeserializer extends StdDeserializer<Agent> {

    public AgentDeserializer() {
        super(Agent.class);
    }

    @Override
    public Agent deserialize(JsonParser p, DeserializationContext ctx) throws IOException {
        JsonNode node = p.getCodec().readTree(p);
        Agent agent = new Agent();

        if (node.isTextual()) {
            String value = node.asText().trim();
            if ("any".equalsIgnoreCase(value)) {
                agent.setType(Agent.Type.ANY);
            } else if ("none".equalsIgnoreCase(value)) {
                agent.setType(Agent.Type.NONE);
            } else {
                agent.setType(Agent.Type.LABEL);
                agent.setLabel(value);
            }
            return agent;
        }

        if (node.isObject()) {
            if (node.has("label")) {
                agent.setType(Agent.Type.LABEL);
                agent.setLabel(node.get("label").asText());
            } else if (node.has("kubernetes")) {
                agent.setType(Agent.Type.KUBERNETES);
                agent.setKubernetes(p.getCodec().treeToValue(node.get("kubernetes"), KubernetesAgent.class));
            } else if (node.has("docker")) {
                agent.setType(Agent.Type.DOCKER);
                agent.setDocker(p.getCodec().treeToValue(node.get("docker"), DockerAgent.class));
            } else if (node.has("dockerfile")) {
                agent.setType(Agent.Type.DOCKERFILE);
                agent.setDockerfile(p.getCodec().treeToValue(node.get("dockerfile"), DockerfileAgent.class));
            } else if (node.has("node")) {
                agent.setType(Agent.Type.NODE);
                JsonNode nodeVal = node.get("node");
                if (nodeVal.isTextual()) {
                    // Tolerance: `agent: { node: 'label' }` is the natural YAML
                    // for the Groovy `agent { node 'label' }` shorthand.
                    // Treat it the same as `node: { label: 'label' }`.
                    // GAP-AST-NODE-AGENT-STRING-FORM.
                    NodeAgent na = new NodeAgent();
                    na.setLabel(nodeVal.asText());
                    agent.setNode(na);
                } else {
                    agent.setNode(p.getCodec().treeToValue(nodeVal, NodeAgent.class));
                }
            } else if (node.has("any")) {
                agent.setType(Agent.Type.ANY);
            } else if (node.has("none")) {
                agent.setType(Agent.Type.NONE);
            } else {
                // Per pitfall #92: typed extension-point deserializers MUST have an UNKNOWN
                // passthrough so plugin-contributed agent types (ec2, crumb, ...) round-trip
                // without code changes. Capture the wrapper key + raw inner property tree.
                Iterator<Map.Entry<String, JsonNode>> fields = node.fields();
                if (fields.hasNext()) {
                    Map.Entry<String, JsonNode> entry = fields.next();
                    agent.setType(Agent.Type.UNKNOWN);
                    agent.setUnknownType(entry.getKey());
                    JsonNode val = entry.getValue();
                    if (val != null && val.isObject()) {
                        Map<String, Object> props = new LinkedHashMap<>();
                        val.fields().forEachRemaining(
                                e -> props.put(e.getKey(), jsonNodeToObject(e.getValue())));
                        agent.setUnknownProps(props);
                    } else if (val != null && !val.isNull()) {
                        Map<String, Object> props = new LinkedHashMap<>();
                        props.put("value", jsonNodeToObject(val));
                        agent.setUnknownProps(props);
                    }
                    return agent;
                }
                throw new IOException("Unrecognised agent type. Supported: any, none, label, node, docker, dockerfile, kubernetes. Got: " + node);
            }
            return agent;
        }

        throw new IOException("agent: must be a string (any/none/label) or an object. Got: " + node.getNodeType());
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
}
