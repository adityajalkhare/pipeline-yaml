package io.jenkins.plugins.pipeline_as_yaml_ng.model.step.wrapper;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.Step;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.StepDeserializer;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.StepVisitor;

import java.util.List;

/**
 * {@code withSonarQubeEnv:} step - provides SonarQube environment variables to nested steps.
 *
 * <pre>
 * - withSonarQubeEnv:
 *     installationName: "My SonarQube"
 *     steps:
 *       - sh: mvn sonar:sonar
 * </pre>
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class WithSonarQubeEnvStep extends Step {
    @JsonProperty("installationName") private String installationName;
    @JsonProperty("credentialsId") private String credentialsId;
    @JsonProperty("steps")
    @JsonDeserialize(contentUsing = StepDeserializer.class)
    private List<Step> steps;

    public String getInstallationName() { return installationName; }
    public void setInstallationName(String installationName) { this.installationName = installationName; }
    public String getCredentialsId() { return credentialsId; }
    public void setCredentialsId(String credentialsId) { this.credentialsId = credentialsId; }
    public List<Step> getSteps() { return steps; }
    public void setSteps(List<Step> steps) { this.steps = steps; }

    @Override public void accept(StepVisitor visitor) { visitor.visitWithSonarQubeEnv(this); }
}
