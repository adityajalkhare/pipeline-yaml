package io.jenkins.plugins.pipeline_as_yaml_ng.model.step.file;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.Step;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.StepVisitor;

/**
 * {@code readMavenPom:} step - reads a Maven pom.xml and returns an object.
 *
 * <pre>
 * - readMavenPom:
 *     file: pom.xml
 *     as: POM
 * </pre>
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class ReadMavenPomStep extends Step {
    @JsonProperty("file") private String file;

    public String getFile() { return file; }
    public void setFile(String file) { this.file = file; }

    @Override public void accept(StepVisitor visitor) { visitor.visitReadMavenPom(this); }
}
