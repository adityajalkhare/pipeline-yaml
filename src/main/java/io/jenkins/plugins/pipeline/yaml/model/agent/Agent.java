package io.jenkins.plugins.pipeline.yaml.model.agent;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;

/**
 * Represents the {@code agent:} directive.
 *
 * The agent field can be:
 * <ul>
 *   <li>The string {@code "any"}</li>
 *   <li>The string {@code "none"}</li>
 *   <li>The string {@code "label-name"} (shorthand for label agent)</li>
 *   <li>An object with one of: {@code label}, {@code node}, {@code docker},
 *       {@code dockerfile}, {@code kubernetes}</li>
 * </ul>
 *
 * The custom deserializer normalises all these forms into this class.
 */
@JsonDeserialize(using = AgentDeserializer.class)
public class Agent {

    public enum Type {
        ANY, NONE, LABEL, NODE, DOCKER, DOCKERFILE, KUBERNETES, UNKNOWN
    }

    private Type type;
    private String label;
    private KubernetesAgent kubernetes;
    private DockerAgent docker;
    private DockerfileAgent dockerfile;
    private NodeAgent node;
    /** For {@link Type#UNKNOWN}: original Groovy step name (e.g. {@code ec2}). */
    private String unknownType;
    /** For {@link Type#UNKNOWN}: raw inner property tree preserved verbatim for round-trip. */
    private java.util.Map<String, Object> unknownProps;

    public Type getType() {
        return type;
    }

    public void setType(Type type) {
        this.type = type;
    }

    public String getLabel() {
        return label;
    }

    public void setLabel(String label) {
        this.label = label;
    }

    public KubernetesAgent getKubernetes() {
        return kubernetes;
    }

    public void setKubernetes(KubernetesAgent kubernetes) {
        this.kubernetes = kubernetes;
    }

    public DockerAgent getDocker() {
        return docker;
    }

    public void setDocker(DockerAgent docker) {
        this.docker = docker;
    }

    public DockerfileAgent getDockerfile() {
        return dockerfile;
    }

    public void setDockerfile(DockerfileAgent dockerfile) {
        this.dockerfile = dockerfile;
    }

    public NodeAgent getNode() {
        return node;
    }

    public void setNode(NodeAgent node) {
        this.node = node;
    }

    public String getUnknownType() { return unknownType; }
    public void setUnknownType(String unknownType) { this.unknownType = unknownType; }

    public java.util.Map<String, Object> getUnknownProps() { return unknownProps; }
    public void setUnknownProps(java.util.Map<String, Object> unknownProps) { this.unknownProps = unknownProps; }
}
