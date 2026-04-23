package io.jenkins.plugins.pipeline_as_yaml_ng.model.step.core;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.Step;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.StepVisitor;

import java.util.List;

/** Changes the current directory. */
@JsonIgnoreProperties(ignoreUnknown = true)
public class DirStep extends Step {
    @JsonProperty("path") private String path;
    @JsonProperty("steps") private List<Step> steps;

    public String getPath() { return path; }
    public void setPath(String path) { this.path = path; }
    public List<Step> getSteps() { return steps; }
    public void setSteps(List<Step> steps) { this.steps = steps; }

    @Override public void accept(StepVisitor visitor) { visitor.visitDir(this); }
}
