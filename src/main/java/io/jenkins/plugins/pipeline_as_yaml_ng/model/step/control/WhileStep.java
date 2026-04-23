package io.jenkins.plugins.pipeline_as_yaml_ng.model.step.control;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.Step;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.StepVisitor;

import java.util.List;

/**
 * While loop - repeats steps as long as the condition expression is truthy.
 *
 * <pre>
 * - while:
 *     condition: "currentBuild.keepLog == false"
 *     steps:
 *       - sh: ./poll.sh
 *       - sleep:
 *           time: 30
 *           unit: SECONDS
 * </pre>
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class WhileStep extends Step {
    @JsonProperty("condition") private String condition;
    @JsonProperty("steps") private List<Step> steps;

    public String getCondition() { return condition; }
    public void setCondition(String condition) { this.condition = condition; }
    public List<Step> getSteps() { return steps; }
    public void setSteps(List<Step> steps) { this.steps = steps; }

    @Override public void accept(StepVisitor visitor) { visitor.visitWhile(this); }
}
