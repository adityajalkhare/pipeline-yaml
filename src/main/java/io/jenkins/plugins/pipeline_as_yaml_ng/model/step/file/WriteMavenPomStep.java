package io.jenkins.plugins.pipeline_as_yaml_ng.model.step.file;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.Step;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.StepVisitor;

/** {@code writeMavenPom:} step - writes a Maven pom object to a pom.xml file. */
@JsonIgnoreProperties(ignoreUnknown = true)
public class WriteMavenPomStep extends Step {
    @JsonProperty("file") private String file;
    @JsonProperty("model") private String model;

    public String getFile() { return file; }
    public void setFile(String file) { this.file = file; }
    public String getModel() { return model; }
    public void setModel(String model) { this.model = model; }

    @Override public void accept(StepVisitor visitor) { visitor.visitWriteMavenPom(this); }
}
