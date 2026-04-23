package io.jenkins.plugins.pipeline_as_yaml_ng.model.step.wrapper;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.Step;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.StepVisitor;

/**
 * {@code waitForQualityGate:} step - waits for SonarQube analysis result and optionally aborts the build.
 *
 * <pre>
 * - waitForQualityGate:
 *     abortPipeline: true
 * </pre>
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class WaitForQualityGateStep extends Step {
    @JsonProperty("abortPipeline") private Boolean abortPipeline;
    @JsonProperty("webhookSecretId") private String webhookSecretId;
    @JsonProperty("credentialsId") private String credentialsId;

    public Boolean getAbortPipeline() { return abortPipeline; }
    public void setAbortPipeline(Boolean abortPipeline) { this.abortPipeline = abortPipeline; }
    public String getWebhookSecretId() { return webhookSecretId; }
    public void setWebhookSecretId(String webhookSecretId) { this.webhookSecretId = webhookSecretId; }
    public String getCredentialsId() { return credentialsId; }
    public void setCredentialsId(String credentialsId) { this.credentialsId = credentialsId; }

    @Override public void accept(StepVisitor visitor) { visitor.visitWaitForQualityGate(this); }
}
