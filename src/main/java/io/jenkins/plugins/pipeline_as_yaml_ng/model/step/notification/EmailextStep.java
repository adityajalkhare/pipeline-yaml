package io.jenkins.plugins.pipeline_as_yaml_ng.model.step.notification;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.Step;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.StepVisitor;

@JsonIgnoreProperties(ignoreUnknown = true)
public class EmailextStep extends Step {
    @JsonProperty("to") private String to;
    @JsonProperty("subject") private String subject;
    @JsonProperty("body") private String body;
    @JsonProperty("recipientProviders") private java.util.List<java.util.Map<String, Object>> recipientProviders;
    @JsonProperty("attachLog") private Boolean attachLog;
    @JsonProperty("attachmentsPattern") private String attachmentsPattern;
    @JsonProperty("contentType") private String contentType;
    @JsonProperty("mimeType") private String mimeType;
    @JsonProperty("postsendScript") private String postsendScript;
    @JsonProperty("presendScript") private String presendScript;
    @JsonProperty("replyTo") private String replyTo;
    @JsonProperty("from") private String from;

    public String getTo() { return to; }
    public void setTo(String to) { this.to = to; }
    public String getSubject() { return subject; }
    public void setSubject(String subject) { this.subject = subject; }
    public String getBody() { return body; }
    public void setBody(String body) { this.body = body; }
    public java.util.List<java.util.Map<String, Object>> getRecipientProviders() { return recipientProviders; }
    public void setRecipientProviders(java.util.List<java.util.Map<String, Object>> recipientProviders) { this.recipientProviders = recipientProviders; }
    public Boolean getAttachLog() { return attachLog; }
    public void setAttachLog(Boolean attachLog) { this.attachLog = attachLog; }
    public String getAttachmentsPattern() { return attachmentsPattern; }
    public void setAttachmentsPattern(String attachmentsPattern) { this.attachmentsPattern = attachmentsPattern; }
    public String getContentType() { return contentType; }
    public void setContentType(String contentType) { this.contentType = contentType; }
    public String getMimeType() { return mimeType; }
    public void setMimeType(String mimeType) { this.mimeType = mimeType; }
    public String getPostsendScript() { return postsendScript; }
    public void setPostsendScript(String postsendScript) { this.postsendScript = postsendScript; }
    public String getPresendScript() { return presendScript; }
    public void setPresendScript(String presendScript) { this.presendScript = presendScript; }
    public String getReplyTo() { return replyTo; }
    public void setReplyTo(String replyTo) { this.replyTo = replyTo; }
    public String getFrom() { return from; }
    public void setFrom(String from) { this.from = from; }

    @Override public void accept(StepVisitor visitor) { visitor.visitEmailext(this); }
}
