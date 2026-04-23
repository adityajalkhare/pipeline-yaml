package io.jenkins.plugins.pipeline_as_yaml_ng.model.step.core;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.Step;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.StepVisitor;

/**
 * {@code sh:} step.
 *
 * <pre>
 * - sh: "mvn clean package"
 * # or
 * - sh:
 *     script: "mvn clean package"
 *     returnStdout: true
 *     as: OUTPUT
 * </pre>
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class ShStep extends Step {

    @JsonProperty("script")
    private String script;

    @JsonProperty("returnStdout")
    private boolean returnStdout;

    @JsonProperty("returnStatus")
    private boolean returnStatus;

    @JsonProperty("label")
    private String label;

    @JsonProperty("encoding")
    private String encoding;

    public String getScript() { return script; }
    public void setScript(String script) { this.script = script; }

    public boolean isReturnStdout() { return returnStdout; }
    public void setReturnStdout(boolean returnStdout) { this.returnStdout = returnStdout; }

    public boolean isReturnStatus() { return returnStatus; }
    public void setReturnStatus(boolean returnStatus) { this.returnStatus = returnStatus; }

    public String getLabel() { return label; }
    public void setLabel(String label) { this.label = label; }

    public String getEncoding() { return encoding; }
    public void setEncoding(String encoding) { this.encoding = encoding; }

    @Override
    public void accept(StepVisitor visitor) {
        visitor.visitSh(this);
    }
}
