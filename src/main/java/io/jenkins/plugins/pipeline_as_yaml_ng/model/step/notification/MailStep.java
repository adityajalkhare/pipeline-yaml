package io.jenkins.plugins.pipeline_as_yaml_ng.model.step.notification;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.Step;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.StepVisitor;

@JsonIgnoreProperties(ignoreUnknown = true)
public class MailStep extends Step {
    @JsonProperty("to") private String to;
    @JsonProperty("subject") private String subject;
    @JsonProperty("body") private String body;
    @JsonProperty("cc") private String cc;
    @JsonProperty("bcc") private String bcc;
    @JsonProperty("from") private String from;
    @JsonProperty("replyTo") private String replyTo;
    @JsonProperty("charset") private String charset;
    @JsonProperty("mimeType") private String mimeType;

    public String getTo() { return to; }
    public void setTo(String to) { this.to = to; }
    public String getSubject() { return subject; }
    public void setSubject(String subject) { this.subject = subject; }
    public String getBody() { return body; }
    public void setBody(String body) { this.body = body; }
    public String getCc() { return cc; }
    public void setCc(String cc) { this.cc = cc; }
    public String getBcc() { return bcc; }
    public void setBcc(String bcc) { this.bcc = bcc; }
    public String getFrom() { return from; }
    public void setFrom(String from) { this.from = from; }
    public String getReplyTo() { return replyTo; }
    public void setReplyTo(String replyTo) { this.replyTo = replyTo; }
    public String getCharset() { return charset; }
    public void setCharset(String charset) { this.charset = charset; }
    public String getMimeType() { return mimeType; }
    public void setMimeType(String mimeType) { this.mimeType = mimeType; }

    @Override public void accept(StepVisitor visitor) { visitor.visitMail(this); }
}
