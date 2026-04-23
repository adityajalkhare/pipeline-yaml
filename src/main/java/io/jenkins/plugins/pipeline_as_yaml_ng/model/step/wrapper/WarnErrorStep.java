package io.jenkins.plugins.pipeline_as_yaml_ng.model.step.wrapper;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.Step;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.StepDeserializer;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.StepVisitor;

import java.util.List;

/**
 * {@code warnError:} step - runs steps, catches exceptions, and marks build UNSTABLE instead of FAILED.
 *
 * <pre>
 * - warnError:
 *     message: "Something was unstable"
 *     catchInterruptions: false
 *     steps:
 *       - sh: ./flaky-task.sh
 * </pre>
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class WarnErrorStep extends Step {
    @JsonProperty("message") private String message;
    @JsonProperty("catchInterruptions") private Boolean catchInterruptions;
    @JsonProperty("steps")
    @JsonDeserialize(contentUsing = StepDeserializer.class)
    private List<Step> steps;

    public String getMessage() { return message; }
    public void setMessage(String message) { this.message = message; }
    public Boolean getCatchInterruptions() { return catchInterruptions; }
    public void setCatchInterruptions(Boolean catchInterruptions) { this.catchInterruptions = catchInterruptions; }
    public List<Step> getSteps() { return steps; }
    public void setSteps(List<Step> steps) { this.steps = steps; }

    @Override public void accept(StepVisitor visitor) { visitor.visitWarnError(this); }
}
