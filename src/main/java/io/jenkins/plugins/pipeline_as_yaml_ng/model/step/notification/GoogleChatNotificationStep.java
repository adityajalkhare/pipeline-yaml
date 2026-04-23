package io.jenkins.plugins.pipeline_as_yaml_ng.model.step.notification;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.Step;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.StepVisitor;

/**
 * {@code googlechatnotification:} step - sends a Google Chat message.
 *
 * <pre>
 * - googlechatnotification:
 *     url: "https://chat.googleapis.com/v1/spaces/..."
 *     message: "Build ${currentBuild.result}"
 * </pre>
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class GoogleChatNotificationStep extends Step {
    @JsonProperty("url") private String url;
    @JsonProperty("message") private String message;
    @JsonProperty("notifyAborted") private Boolean notifyAborted;
    @JsonProperty("notifyFailure") private Boolean notifyFailure;
    @JsonProperty("notifyNotBuilt") private Boolean notifyNotBuilt;
    @JsonProperty("notifySuccess") private Boolean notifySuccess;
    @JsonProperty("notifyUnstable") private Boolean notifyUnstable;
    @JsonProperty("notifyBackToNormal") private Boolean notifyBackToNormal;

    public String getUrl() { return url; }
    public void setUrl(String url) { this.url = url; }
    public String getMessage() { return message; }
    public void setMessage(String message) { this.message = message; }
    public Boolean getNotifyAborted() { return notifyAborted; }
    public void setNotifyAborted(Boolean v) { this.notifyAborted = v; }
    public Boolean getNotifyFailure() { return notifyFailure; }
    public void setNotifyFailure(Boolean v) { this.notifyFailure = v; }
    public Boolean getNotifyNotBuilt() { return notifyNotBuilt; }
    public void setNotifyNotBuilt(Boolean v) { this.notifyNotBuilt = v; }
    public Boolean getNotifySuccess() { return notifySuccess; }
    public void setNotifySuccess(Boolean v) { this.notifySuccess = v; }
    public Boolean getNotifyUnstable() { return notifyUnstable; }
    public void setNotifyUnstable(Boolean v) { this.notifyUnstable = v; }
    public Boolean getNotifyBackToNormal() { return notifyBackToNormal; }
    public void setNotifyBackToNormal(Boolean v) { this.notifyBackToNormal = v; }

    @Override public void accept(StepVisitor visitor) { visitor.visitGoogleChatNotification(this); }
}
