package io.jenkins.plugins.pipeline_as_yaml_ng.model.step.wrapper;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.Step;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.StepDeserializer;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.StepVisitor;

import java.util.List;

/**
 * {@code withDockerRegistry:} step - runs steps with Docker registry credentials configured.
 *
 * <pre>
 * - withDockerRegistry:
 *     url: "https://registry.example.com"
 *     credentialsId: registry-creds
 *     steps:
 *       - sh: docker push myimage:tag
 * </pre>
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class WithDockerRegistryStep extends Step {
    @JsonProperty("url") private String url;
    @JsonProperty("credentialsId") private String credentialsId;
    @JsonProperty("toolName") private String toolName;
    @JsonProperty("steps")
    @JsonDeserialize(contentUsing = StepDeserializer.class)
    private List<Step> steps;

    public String getUrl() { return url; }
    public void setUrl(String url) { this.url = url; }
    public String getCredentialsId() { return credentialsId; }
    public void setCredentialsId(String credentialsId) { this.credentialsId = credentialsId; }
    public String getToolName() { return toolName; }
    public void setToolName(String toolName) { this.toolName = toolName; }
    public List<Step> getSteps() { return steps; }
    public void setSteps(List<Step> steps) { this.steps = steps; }

    @Override public void accept(StepVisitor visitor) { visitor.visitWithDockerRegistry(this); }
}
