package io.jenkins.plugins.pipeline_as_yaml_ng.model.agent;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

@JsonIgnoreProperties(ignoreUnknown = true)
public class NodeAgent {

    @JsonProperty("label")
    private String label;

    @JsonProperty("customWorkspace")
    private String customWorkspace;

    public String getLabel() { return label; }
    public void setLabel(String label) { this.label = label; }

    public String getCustomWorkspace() { return customWorkspace; }
    public void setCustomWorkspace(String customWorkspace) { this.customWorkspace = customWorkspace; }
}
