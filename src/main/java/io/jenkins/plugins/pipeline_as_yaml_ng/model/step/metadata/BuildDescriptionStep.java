package io.jenkins.plugins.pipeline_as_yaml_ng.model.step.metadata;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.Step;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.StepVisitor;

/** {@code buildDescription:} step - sets the build description text. */
@JsonIgnoreProperties(ignoreUnknown = true)
public class BuildDescriptionStep extends Step {
    @JsonProperty("description") private String description;

    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }

    @Override public void accept(StepVisitor visitor) { visitor.visitBuildDescription(this); }
}
