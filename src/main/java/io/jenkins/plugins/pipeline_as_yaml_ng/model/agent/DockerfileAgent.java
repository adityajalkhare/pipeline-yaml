package io.jenkins.plugins.pipeline_as_yaml_ng.model.agent;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

@JsonIgnoreProperties(ignoreUnknown = true)
public class DockerfileAgent {

    @JsonProperty("filename")
    private String filename;

    @JsonProperty("dir")
    private String dir;

    @JsonProperty("label")
    private String label;

    @JsonProperty("additionalBuildArgs")
    private String additionalBuildArgs;

    @JsonProperty("args")
    private String args;

    @JsonProperty("registryUrl")
    private String registryUrl;

    @JsonProperty("registryCredentialsId")
    private String registryCredentialsId;

    public String getFilename() { return filename; }
    public void setFilename(String filename) { this.filename = filename; }

    public String getDir() { return dir; }
    public void setDir(String dir) { this.dir = dir; }

    public String getLabel() { return label; }
    public void setLabel(String label) { this.label = label; }

    public String getAdditionalBuildArgs() { return additionalBuildArgs; }
    public void setAdditionalBuildArgs(String additionalBuildArgs) { this.additionalBuildArgs = additionalBuildArgs; }

    public String getArgs() { return args; }
    public void setArgs(String args) { this.args = args; }

    public String getRegistryUrl() { return registryUrl; }
    public void setRegistryUrl(String registryUrl) { this.registryUrl = registryUrl; }

    public String getRegistryCredentialsId() { return registryCredentialsId; }
    public void setRegistryCredentialsId(String registryCredentialsId) { this.registryCredentialsId = registryCredentialsId; }
}
