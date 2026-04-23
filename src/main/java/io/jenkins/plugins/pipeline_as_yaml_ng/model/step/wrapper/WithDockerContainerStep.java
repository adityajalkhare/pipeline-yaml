package io.jenkins.plugins.pipeline_as_yaml_ng.model.step.wrapper;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.Step;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.StepDeserializer;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.StepVisitor;

import java.util.List;

/**
 * {@code withDockerContainer:} step - runs steps inside a Docker container.
 *
 * <pre>
 * - withDockerContainer:
 *     image: maven:3.9-eclipse-temurin-21
 *     args: "-v /tmp:/tmp"
 *     steps:
 *       - sh: mvn clean package
 * </pre>
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class WithDockerContainerStep extends Step {
    @JsonProperty("image") private String image;
    @JsonProperty("args") private String args;
    @JsonProperty("toolName") private String toolName;
    @JsonProperty("steps")
    @JsonDeserialize(contentUsing = StepDeserializer.class)
    private List<Step> steps;

    public String getImage() { return image; }
    public void setImage(String image) { this.image = image; }
    public String getArgs() { return args; }
    public void setArgs(String args) { this.args = args; }
    public String getToolName() { return toolName; }
    public void setToolName(String toolName) { this.toolName = toolName; }
    public List<Step> getSteps() { return steps; }
    public void setSteps(List<Step> steps) { this.steps = steps; }

    @Override public void accept(StepVisitor visitor) { visitor.visitWithDockerContainer(this); }
}
