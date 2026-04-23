package io.jenkins.plugins.pipeline_as_yaml_ng.model.step.wrapper;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.Step;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.StepDeserializer;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.StepVisitor;

import java.util.List;

/**
 * {@code sshagent:} step - runs steps with SSH credentials forwarded via ssh-agent.
 *
 * <pre>
 * - sshagent:
 *     credentials: [my-ssh-key]
 *     steps:
 *       - sh: git clone git@github.com:org/repo.git
 * </pre>
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class SshAgentStep extends Step {
    @JsonProperty("credentials") private List<String> credentials;
    @JsonProperty("ignoreMissing") private Boolean ignoreMissing;
    @JsonProperty("steps")
    @JsonDeserialize(contentUsing = StepDeserializer.class)
    private List<Step> steps;

    public List<String> getCredentials() { return credentials; }
    public void setCredentials(List<String> credentials) { this.credentials = credentials; }
    public Boolean getIgnoreMissing() { return ignoreMissing; }
    public void setIgnoreMissing(Boolean ignoreMissing) { this.ignoreMissing = ignoreMissing; }
    public List<Step> getSteps() { return steps; }
    public void setSteps(List<Step> steps) { this.steps = steps; }

    @Override public void accept(StepVisitor visitor) { visitor.visitSshAgent(this); }
}
