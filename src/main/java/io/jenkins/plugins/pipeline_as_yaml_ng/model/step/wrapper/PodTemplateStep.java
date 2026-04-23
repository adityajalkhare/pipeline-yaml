package io.jenkins.plugins.pipeline_as_yaml_ng.model.step.wrapper;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.Step;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.StepDeserializer;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.StepVisitor;

import java.util.List;
import java.util.Map;

/**
 * {@code podTemplate:} step - defines and allocates a Kubernetes pod template for nested steps.
 *
 * <pre>
 * - podTemplate:
 *     label: my-pod
 *     yaml: |
 *       apiVersion: v1
 *       kind: Pod
 *       spec:
 *         containers:
 *           - name: maven
 *             image: maven:3.9
 *     defaultContainer: maven
 *     steps:
 *       - sh: mvn clean package
 * </pre>
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class PodTemplateStep extends Step {
    @JsonProperty("label") private String label;
    @JsonProperty("yaml") private String yaml;
    @JsonProperty("defaultContainer") private String defaultContainer;
    @JsonProperty("inheritFrom") private String inheritFrom;
    @JsonProperty("namespace") private String namespace;
    @JsonProperty("cloud") private String cloud;
    @JsonProperty("containers") private List<Map<String, Object>> containers;
    @JsonProperty("volumes") private List<Map<String, Object>> volumes;
    @JsonProperty("steps")
    @JsonDeserialize(contentUsing = StepDeserializer.class)
    private List<Step> steps;

    public String getLabel() { return label; }
    public void setLabel(String label) { this.label = label; }
    public String getYaml() { return yaml; }
    public void setYaml(String yaml) { this.yaml = yaml; }
    public String getDefaultContainer() { return defaultContainer; }
    public void setDefaultContainer(String defaultContainer) { this.defaultContainer = defaultContainer; }
    public String getInheritFrom() { return inheritFrom; }
    public void setInheritFrom(String inheritFrom) { this.inheritFrom = inheritFrom; }
    public String getNamespace() { return namespace; }
    public void setNamespace(String namespace) { this.namespace = namespace; }
    public String getCloud() { return cloud; }
    public void setCloud(String cloud) { this.cloud = cloud; }
    public List<Map<String, Object>> getContainers() { return containers; }
    public void setContainers(List<Map<String, Object>> containers) { this.containers = containers; }
    public List<Map<String, Object>> getVolumes() { return volumes; }
    public void setVolumes(List<Map<String, Object>> volumes) { this.volumes = volumes; }
    public List<Step> getSteps() { return steps; }
    public void setSteps(List<Step> steps) { this.steps = steps; }

    @Override public void accept(StepVisitor visitor) { visitor.visitPodTemplate(this); }
}
