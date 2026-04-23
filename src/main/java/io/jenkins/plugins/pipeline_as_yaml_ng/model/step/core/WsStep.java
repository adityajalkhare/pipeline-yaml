package io.jenkins.plugins.pipeline_as_yaml_ng.model.step.core;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.Step;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.StepVisitor;

import java.util.List;

/** Allocates a custom workspace. */
@JsonIgnoreProperties(ignoreUnknown = true)
public class WsStep extends Step {
    @JsonProperty("dir") private String dir;
    @JsonProperty("steps") private List<Step> steps;

    public String getDir() { return dir; }
    public void setDir(String dir) { this.dir = dir; }
    public List<Step> getSteps() { return steps; }
    public void setSteps(List<Step> steps) { this.steps = steps; }

    @Override public void accept(StepVisitor visitor) { visitor.visitWs(this); }
}
