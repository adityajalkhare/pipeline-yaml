package io.jenkins.plugins.pipeline_as_yaml_ng.model.step.core;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.Step;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.StepVisitor;

import java.util.List;

@JsonIgnoreProperties(ignoreUnknown = true)
public class CatchErrorStep extends Step {
    @JsonProperty("buildResult") private String buildResult;
    @JsonProperty("stageResult") private String stageResult;
    @JsonProperty("catchInterruptions") private Boolean catchInterruptions;
    @JsonProperty("message") private String message;
    @JsonProperty("steps") private List<Step> steps;

    public String getBuildResult() { return buildResult; }
    public void setBuildResult(String buildResult) { this.buildResult = buildResult; }
    public String getStageResult() { return stageResult; }
    public void setStageResult(String stageResult) { this.stageResult = stageResult; }
    public Boolean getCatchInterruptions() { return catchInterruptions; }
    public void setCatchInterruptions(Boolean catchInterruptions) { this.catchInterruptions = catchInterruptions; }
    public String getMessage() { return message; }
    public void setMessage(String message) { this.message = message; }
    public List<Step> getSteps() { return steps; }
    public void setSteps(List<Step> steps) { this.steps = steps; }

    @Override public void accept(StepVisitor visitor) { visitor.visitCatchError(this); }
}
