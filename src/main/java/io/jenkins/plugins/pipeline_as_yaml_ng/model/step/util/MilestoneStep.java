package io.jenkins.plugins.pipeline_as_yaml_ng.model.step.util;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.Step;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.StepVisitor;

@JsonIgnoreProperties(ignoreUnknown = true)
public class MilestoneStep extends Step {
    @JsonProperty("ordinal") private Integer ordinal;
    @JsonProperty("label") private String label;

    public Integer getOrdinal() { return ordinal; }
    public void setOrdinal(Integer ordinal) { this.ordinal = ordinal; }
    public String getLabel() { return label; }
    public void setLabel(String label) { this.label = label; }

    @Override public void accept(StepVisitor visitor) { visitor.visitMilestone(this); }
}
