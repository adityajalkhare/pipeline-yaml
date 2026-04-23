package io.jenkins.plugins.pipeline_as_yaml_ng.model.step.control;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.Step;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.StepVisitor;

import java.util.List;

/**
 * Busy-waits until the condition step succeeds (returns true / 0).
 *
 * <pre>
 * - waitUntil:
 *     condition:
 *       sh:
 *         script: "./check.sh"
 *         returnStatus: true
 * </pre>
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class WaitUntilStep extends Step {
    @JsonProperty("condition") private Step condition;
    @JsonProperty("initialRecurrencePeriod") private Long initialRecurrencePeriod;
    @JsonProperty("quiet") private Boolean quiet;

    public Step getCondition() { return condition; }
    public void setCondition(Step condition) { this.condition = condition; }
    public Long getInitialRecurrencePeriod() { return initialRecurrencePeriod; }
    public void setInitialRecurrencePeriod(Long initialRecurrencePeriod) { this.initialRecurrencePeriod = initialRecurrencePeriod; }
    public Boolean getQuiet() { return quiet; }
    public void setQuiet(Boolean quiet) { this.quiet = quiet; }

    @Override public void accept(StepVisitor visitor) { visitor.visitWaitUntil(this); }
}
