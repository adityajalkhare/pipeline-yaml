package io.jenkins.plugins.pipeline_as_yaml_ng.model.step.wrapper;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.Step;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.StepDeserializer;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.StepVisitor;

import java.util.List;

/**
 * {@code container:} step - runs steps inside a named container in a Kubernetes pod.
 *
 * <pre>
 * - container:
 *     name: maven
 *     steps:
 *       - sh: mvn clean package
 * </pre>
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class ContainerStep extends Step {
    @JsonProperty("name") private String name;
    @JsonProperty("steps")
    @JsonDeserialize(contentUsing = StepDeserializer.class)
    private List<Step> steps;

    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public List<Step> getSteps() { return steps; }
    public void setSteps(List<Step> steps) { this.steps = steps; }

    @Override public void accept(StepVisitor visitor) { visitor.visitContainer(this); }
}
