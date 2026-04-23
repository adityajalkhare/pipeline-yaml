package io.jenkins.plugins.pipeline_as_yaml_ng.model.step.notification;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.Step;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.StepVisitor;

/**
 * {@code office365ConnectorSend:} step - sends a message to Microsoft Teams.
 *
 * <pre>
 * - office365ConnectorSend:
 *     webhookUrl: "https://outlook.office.com/webhook/..."
 *     message: "Build ${currentBuild.result}"
 *     status: SUCCESS
 * </pre>
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class Office365ConnectorSendStep extends Step {
    @JsonProperty("webhookUrl") private String webhookUrl;
    @JsonProperty("message") private String message;
    @JsonProperty("status") private String status;
    @JsonProperty("color") private String color;
    @JsonProperty("factDefinitions") private java.util.List<java.util.Map<String, Object>> factDefinitions;

    public String getWebhookUrl() { return webhookUrl; }
    public void setWebhookUrl(String webhookUrl) { this.webhookUrl = webhookUrl; }
    public String getMessage() { return message; }
    public void setMessage(String message) { this.message = message; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public String getColor() { return color; }
    public void setColor(String color) { this.color = color; }
    public java.util.List<java.util.Map<String, Object>> getFactDefinitions() { return factDefinitions; }
    public void setFactDefinitions(java.util.List<java.util.Map<String, Object>> v) { this.factDefinitions = v; }

    @Override public void accept(StepVisitor visitor) { visitor.visitOffice365ConnectorSend(this); }
}
