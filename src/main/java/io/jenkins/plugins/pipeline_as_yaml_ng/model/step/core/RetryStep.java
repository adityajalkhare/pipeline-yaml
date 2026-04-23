package io.jenkins.plugins.pipeline_as_yaml_ng.model.step.core;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.Step;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.StepVisitor;

import java.util.List;

@JsonIgnoreProperties(ignoreUnknown = true)
public class RetryStep extends Step {
    @JsonProperty("count") private int count = 3;
    @JsonProperty("steps") private List<Step> steps;

    public int getCount() { return count; }
    public void setCount(int count) { this.count = count; }
    public List<Step> getSteps() { return steps; }
    public void setSteps(List<Step> steps) { this.steps = steps; }

    @Override public void accept(StepVisitor visitor) { visitor.visitRetry(this); }
}
