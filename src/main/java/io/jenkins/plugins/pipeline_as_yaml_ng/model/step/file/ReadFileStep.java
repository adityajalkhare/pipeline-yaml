package io.jenkins.plugins.pipeline_as_yaml_ng.model.step.file;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.Step;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.StepVisitor;

@JsonIgnoreProperties(ignoreUnknown = true)
public class ReadFileStep extends Step {
    @JsonProperty("file") private String file;
    @JsonProperty("encoding") private String encoding;

    public String getFile() { return file; }
    public void setFile(String file) { this.file = file; }
    public String getEncoding() { return encoding; }
    public void setEncoding(String encoding) { this.encoding = encoding; }

    @Override public void accept(StepVisitor visitor) { visitor.visitReadFile(this); }
}
