package io.jenkins.plugins.pipeline_as_yaml_ng.model.agent;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

@JsonIgnoreProperties(ignoreUnknown = true)
public class DockerAgent {

    @JsonProperty("image")
    private String image;

    @JsonProperty("label")
    private String label;

    @JsonProperty("args")
    private String args;

    @JsonProperty("registryUrl")
    private String registryUrl;

    @JsonProperty("registryCredentialsId")
    private String registryCredentialsId;

    @JsonProperty("alwaysPull")
    private Boolean alwaysPull;

    @JsonProperty("reuseNode")
    private Boolean reuseNode;

    public String getImage() { return image; }
    public void setImage(String image) { this.image = image; }

    public String getLabel() { return label; }
    public void setLabel(String label) { this.label = label; }

    public String getArgs() { return args; }
    public void setArgs(String args) { this.args = args; }

    public String getRegistryUrl() { return registryUrl; }
    public void setRegistryUrl(String registryUrl) { this.registryUrl = registryUrl; }

    public String getRegistryCredentialsId() { return registryCredentialsId; }
    public void setRegistryCredentialsId(String registryCredentialsId) { this.registryCredentialsId = registryCredentialsId; }

    public Boolean getAlwaysPull() { return alwaysPull; }
    public void setAlwaysPull(Boolean alwaysPull) { this.alwaysPull = alwaysPull; }

    public Boolean getReuseNode() { return reuseNode; }
    public void setReuseNode(Boolean reuseNode) { this.reuseNode = reuseNode; }
}
