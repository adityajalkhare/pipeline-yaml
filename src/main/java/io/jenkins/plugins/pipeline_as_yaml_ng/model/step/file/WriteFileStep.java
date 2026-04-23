package io.jenkins.plugins.pipeline_as_yaml_ng.model.step.file;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.Step;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.StepVisitor;

@JsonIgnoreProperties(ignoreUnknown = true)
public class WriteFileStep extends Step {
    @JsonProperty("file") private String file;
    @JsonProperty("text") private String text;
    @JsonProperty("encoding") private String encoding;

    public String getFile() { return file; }
    public void setFile(String file) { this.file = file; }
    public String getText() { return text; }
    public void setText(String text) { this.text = text; }
    public String getEncoding() { return encoding; }
    public void setEncoding(String encoding) { this.encoding = encoding; }

    @Override public void accept(StepVisitor visitor) { visitor.visitWriteFile(this); }
}
