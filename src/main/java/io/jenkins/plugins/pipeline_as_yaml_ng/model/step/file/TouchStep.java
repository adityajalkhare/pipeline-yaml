package io.jenkins.plugins.pipeline_as_yaml_ng.model.step.file;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.Step;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.StepVisitor;

/** {@code touch:} step - creates or updates a file's timestamp. */
@JsonIgnoreProperties(ignoreUnknown = true)
public class TouchStep extends Step {
    @JsonProperty("file") private String file;
    @JsonProperty("timestamp") private Long timestamp;

    public String getFile() { return file; }
    public void setFile(String file) { this.file = file; }
    public Long getTimestamp() { return timestamp; }
    public void setTimestamp(Long timestamp) { this.timestamp = timestamp; }

    @Override public void accept(StepVisitor visitor) { visitor.visitTouch(this); }
}
