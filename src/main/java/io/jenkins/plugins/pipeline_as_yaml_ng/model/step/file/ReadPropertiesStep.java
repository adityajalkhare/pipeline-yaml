package io.jenkins.plugins.pipeline_as_yaml_ng.model.step.file;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.Step;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.StepVisitor;

@JsonIgnoreProperties(ignoreUnknown = true)
public class ReadPropertiesStep extends Step {
    @JsonProperty("file") private String file;
    @JsonProperty("text") private String text;
    @JsonProperty("defaults") private java.util.Map<String, Object> defaults;
    @JsonProperty("interpolate") private Boolean interpolate;

    public String getFile() { return file; }
    public void setFile(String file) { this.file = file; }
    public String getText() { return text; }
    public void setText(String text) { this.text = text; }
    public java.util.Map<String, Object> getDefaults() { return defaults; }
    public void setDefaults(java.util.Map<String, Object> defaults) { this.defaults = defaults; }
    public Boolean getInterpolate() { return interpolate; }
    public void setInterpolate(Boolean interpolate) { this.interpolate = interpolate; }

    @Override public void accept(StepVisitor visitor) { visitor.visitReadProperties(this); }
}
