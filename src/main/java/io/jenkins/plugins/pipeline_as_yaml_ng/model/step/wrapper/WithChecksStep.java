package io.jenkins.plugins.pipeline_as_yaml_ng.model.step.wrapper;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.Step;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.StepDeserializer;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.StepVisitor;

import java.util.List;

/**
 * {@code withChecks:} step - runs steps under a Checks API context with a given name.
 *
 * <pre>
 * - withChecks:
 *     name: "Integration Tests"
 *     steps:
 *       - sh: mvn verify
 * </pre>
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class WithChecksStep extends Step {
    @JsonProperty("name") private String name;
    @JsonProperty("steps")
    @JsonDeserialize(contentUsing = StepDeserializer.class)
    private List<Step> steps;

    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public List<Step> getSteps() { return steps; }
    public void setSteps(List<Step> steps) { this.steps = steps; }

    @Override public void accept(StepVisitor visitor) { visitor.visitWithChecks(this); }
}
