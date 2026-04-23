package io.jenkins.plugins.pipeline_as_yaml_ng.model.step.core;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.Step;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.StepVisitor;

@JsonIgnoreProperties(ignoreUnknown = true)
public class SleepStep extends Step {
    @JsonProperty("time") private int time = 0;
    @JsonProperty("unit") private String unit;

    public int getTime() { return time; }
    public void setTime(int time) { this.time = time; }
    public String getUnit() { return unit; }
    public void setUnit(String unit) { this.unit = unit; }

    @Override public void accept(StepVisitor visitor) { visitor.visitSleep(this); }
}
