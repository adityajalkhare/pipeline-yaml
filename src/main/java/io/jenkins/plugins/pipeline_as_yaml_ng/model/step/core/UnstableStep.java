package io.jenkins.plugins.pipeline_as_yaml_ng.model.step.core;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.Step;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.StepVisitor;

/**
 * {@code unstable:} step - marks the build as UNSTABLE with an optional message.
 *
 * <pre>
 * - unstable: "Test coverage below threshold"
 * # or
 * - unstable:
 *     message: "Flaky test detected"
 * </pre>
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class UnstableStep extends Step {
    @JsonProperty("message") private String message;

    public String getMessage() { return message; }
    public void setMessage(String message) { this.message = message; }

    @Override public void accept(StepVisitor visitor) { visitor.visitUnstable(this); }
}
