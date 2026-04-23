package io.jenkins.plugins.pipeline_as_yaml_ng.model.agent;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

@JsonIgnoreProperties(ignoreUnknown = true)
public class KubernetesAgent {

    @JsonProperty("defaultContainer")
    private String defaultContainer;

    @JsonProperty("inheritFrom")
    private String inheritFrom;

    @JsonProperty("label")
    private String label;

    @JsonProperty("yaml")
    private String yaml;

    @JsonProperty("namespace")
    private String namespace;

    @JsonProperty("cloud")
    private String cloud;

    public String getDefaultContainer() { return defaultContainer; }
    public void setDefaultContainer(String defaultContainer) { this.defaultContainer = defaultContainer; }

    public String getInheritFrom() { return inheritFrom; }
    public void setInheritFrom(String inheritFrom) { this.inheritFrom = inheritFrom; }

    public String getLabel() { return label; }
    public void setLabel(String label) { this.label = label; }

    public String getYaml() { return yaml; }
    public void setYaml(String yaml) { this.yaml = yaml; }

    public String getNamespace() { return namespace; }
    public void setNamespace(String namespace) { this.namespace = namespace; }

    public String getCloud() { return cloud; }
    public void setCloud(String cloud) { this.cloud = cloud; }
}
