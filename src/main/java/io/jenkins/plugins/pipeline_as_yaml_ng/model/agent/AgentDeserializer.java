package io.jenkins.plugins.pipeline_as_yaml_ng.model.agent;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.deser.std.StdDeserializer;

import java.io.IOException;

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
                agent.setNode(p.getCodec().treeToValue(node.get("node"), NodeAgent.class));
            } else if (node.has("any")) {
                agent.setType(Agent.Type.ANY);
            } else if (node.has("none")) {
                agent.setType(Agent.Type.NONE);
            } else {
                throw new IOException("Unrecognised agent type. Supported: any, none, label, node, docker, dockerfile, kubernetes. Got: " + node);
            }
            return agent;
        }

        throw new IOException("agent: must be a string (any/none/label) or an object. Got: " + node.getNodeType());
    }
}
