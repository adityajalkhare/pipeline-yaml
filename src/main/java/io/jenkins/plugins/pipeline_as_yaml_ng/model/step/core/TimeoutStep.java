package io.jenkins.plugins.pipeline_as_yaml_ng.model.step.core;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.Step;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.StepVisitor;

import java.util.List;

@JsonIgnoreProperties(ignoreUnknown = true)
public class TimeoutStep extends Step {
    @JsonProperty("time") private int time = 1;
    @JsonProperty("unit") private String unit;
    @JsonProperty("steps") private List<Step> steps;

    public int getTime() { return time; }
    public void setTime(int time) { this.time = time; }
    public String getUnit() { return unit; }
    public void setUnit(String unit) { this.unit = unit; }
    public List<Step> getSteps() { return steps; }
    public void setSteps(List<Step> steps) { this.steps = steps; }

    @Override public void accept(StepVisitor visitor) { visitor.visitTimeout(this); }
}
