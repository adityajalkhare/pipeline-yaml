package io.jenkins.plugins.pipeline_as_yaml_ng.model.step.core;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.Step;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.StepVisitor;

@JsonIgnoreProperties(ignoreUnknown = true)
public class PwshStep extends Step {
    @JsonProperty("script") private String script;
    @JsonProperty("label") private String label;
    @JsonProperty("returnStatus") private boolean returnStatus;
    @JsonProperty("returnStdout") private boolean returnStdout;

    public String getScript() { return script; }
    public void setScript(String script) { this.script = script; }
    public String getLabel() { return label; }
    public void setLabel(String label) { this.label = label; }
    public boolean isReturnStatus() { return returnStatus; }
    public void setReturnStatus(boolean returnStatus) { this.returnStatus = returnStatus; }
    public boolean isReturnStdout() { return returnStdout; }
    public void setReturnStdout(boolean returnStdout) { this.returnStdout = returnStdout; }

    @Override public void accept(StepVisitor visitor) { visitor.visitPwsh(this); }
}
