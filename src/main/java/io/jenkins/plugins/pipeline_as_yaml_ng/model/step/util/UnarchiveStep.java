package io.jenkins.plugins.pipeline_as_yaml_ng.model.step.util;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.Step;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.StepVisitor;

@JsonIgnoreProperties(ignoreUnknown = true)
public class UnarchiveStep extends Step {
    @JsonProperty("mapping") private java.util.Map<String, String> mapping;

    public java.util.Map<String, String> getMapping() { return mapping; }
    public void setMapping(java.util.Map<String, String> mapping) { this.mapping = mapping; }

    @Override public void accept(StepVisitor visitor) { visitor.visitUnarchive(this); }
}
