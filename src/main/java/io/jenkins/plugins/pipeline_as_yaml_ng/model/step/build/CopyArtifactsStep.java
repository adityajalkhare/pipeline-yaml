package io.jenkins.plugins.pipeline_as_yaml_ng.model.step.build;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.Step;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.StepVisitor;

@JsonIgnoreProperties(ignoreUnknown = true)
public class CopyArtifactsStep extends Step {
    @JsonProperty("projectName") private String projectName;
    @JsonProperty("filter") private String filter;
    @JsonProperty("target") private String target;
    @JsonProperty("selector") private java.util.Map<String, Object> selector;
    @JsonProperty("flatten") private Boolean flatten;
    @JsonProperty("optional") private Boolean optional;
    @JsonProperty("fingerprintArtifacts") private Boolean fingerprintArtifacts;
    @JsonProperty("excludes") private String excludes;

    public String getProjectName() { return projectName; }
    public void setProjectName(String projectName) { this.projectName = projectName; }
    public String getFilter() { return filter; }
    public void setFilter(String filter) { this.filter = filter; }
    public String getTarget() { return target; }
    public void setTarget(String target) { this.target = target; }
    public java.util.Map<String, Object> getSelector() { return selector; }
    public void setSelector(java.util.Map<String, Object> selector) { this.selector = selector; }
    public Boolean getFlatten() { return flatten; }
    public void setFlatten(Boolean flatten) { this.flatten = flatten; }
    public Boolean getOptional() { return optional; }
    public void setOptional(Boolean optional) { this.optional = optional; }
    public Boolean getFingerprintArtifacts() { return fingerprintArtifacts; }
    public void setFingerprintArtifacts(Boolean fingerprintArtifacts) { this.fingerprintArtifacts = fingerprintArtifacts; }
    public String getExcludes() { return excludes; }
    public void setExcludes(String excludes) { this.excludes = excludes; }

    @Override public void accept(StepVisitor visitor) { visitor.visitCopyArtifacts(this); }
}
