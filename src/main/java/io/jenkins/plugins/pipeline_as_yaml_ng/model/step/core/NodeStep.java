package io.jenkins.plugins.pipeline_as_yaml_ng.model.step.core;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.Step;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.StepVisitor;

import java.util.List;

/** Allocates a Jenkins node and runs nested steps on it. */
@JsonIgnoreProperties(ignoreUnknown = true)
public class NodeStep extends Step {
    @JsonProperty("label") private String label;
    @JsonProperty("steps") private List<Step> steps;

    public String getLabel() { return label; }
    public void setLabel(String label) { this.label = label; }
    public List<Step> getSteps() { return steps; }
    public void setSteps(List<Step> steps) { this.steps = steps; }

    @Override public void accept(StepVisitor visitor) { visitor.visitNode(this); }
}
