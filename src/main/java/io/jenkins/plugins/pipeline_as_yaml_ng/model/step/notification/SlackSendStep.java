package io.jenkins.plugins.pipeline_as_yaml_ng.model.step.notification;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.Step;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.StepVisitor;

@JsonIgnoreProperties(ignoreUnknown = true)
public class SlackSendStep extends Step {
    @JsonProperty("message") private String message;
    @JsonProperty("channel") private String channel;
    @JsonProperty("color") private String color;
    @JsonProperty("teamDomain") private String teamDomain;
    @JsonProperty("token") private String token;
    @JsonProperty("tokenCredentialId") private String tokenCredentialId;
    @JsonProperty("notifyCommitters") private Boolean notifyCommitters;
    @JsonProperty("attachments") private String attachments;

    public String getMessage() { return message; }
    public void setMessage(String message) { this.message = message; }
    public String getChannel() { return channel; }
    public void setChannel(String channel) { this.channel = channel; }
    public String getColor() { return color; }
    public void setColor(String color) { this.color = color; }
    public String getTeamDomain() { return teamDomain; }
    public void setTeamDomain(String teamDomain) { this.teamDomain = teamDomain; }
    public String getToken() { return token; }
    public void setToken(String token) { this.token = token; }
    public String getTokenCredentialId() { return tokenCredentialId; }
    public void setTokenCredentialId(String tokenCredentialId) { this.tokenCredentialId = tokenCredentialId; }
    public Boolean getNotifyCommitters() { return notifyCommitters; }
    public void setNotifyCommitters(Boolean notifyCommitters) { this.notifyCommitters = notifyCommitters; }
    public String getAttachments() { return attachments; }
    public void setAttachments(String attachments) { this.attachments = attachments; }

    @Override public void accept(StepVisitor visitor) { visitor.visitSlackSend(this); }
}
