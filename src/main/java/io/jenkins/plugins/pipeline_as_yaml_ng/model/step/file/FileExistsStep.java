package io.jenkins.plugins.pipeline_as_yaml_ng.model.step.file;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.Step;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.StepVisitor;

@JsonIgnoreProperties(ignoreUnknown = true)
public class FileExistsStep extends Step {
    @JsonProperty("file") private String file;

    public String getFile() { return file; }
    public void setFile(String file) { this.file = file; }

    @Override public void accept(StepVisitor visitor) { visitor.visitFileExists(this); }
}
