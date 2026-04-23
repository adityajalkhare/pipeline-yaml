package io.jenkins.plugins.pipeline_as_yaml_ng.model.step.build;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.Step;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.StepVisitor;

/**
 * {@code waitForBuild:} step - waits for a previously-triggered build to complete.
 *
 * <pre>
 * - waitForBuild:
 *     runId: "${TRIGGERED_RUN_ID}"
 *     propagate: true
 * </pre>
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class WaitForBuildStep extends Step {
    @JsonProperty("runId") private String runId;
    @JsonProperty("propagate") private Boolean propagate;

    public String getRunId() { return runId; }
    public void setRunId(String runId) { this.runId = runId; }
    public Boolean getPropagate() { return propagate; }
    public void setPropagate(Boolean propagate) { this.propagate = propagate; }

    @Override public void accept(StepVisitor visitor) { visitor.visitWaitForBuild(this); }
}
