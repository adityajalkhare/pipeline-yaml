package io.jenkins.plugins.pipeline_as_yaml_ng.model.step.file;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.Step;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.StepVisitor;

/**
 * {@code pwd:} step - returns the current working directory.
 *
 * <pre>
 * - pwd:
 *     as: WORK_DIR
 * - pwd:
 *     tmp: true
 *     as: TMP_DIR
 * </pre>
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class PwdStep extends Step {
    @JsonProperty("tmp") private Boolean tmp;

    public Boolean getTmp() { return tmp; }
    public void setTmp(Boolean tmp) { this.tmp = tmp; }

    @Override public void accept(StepVisitor visitor) { visitor.visitPwd(this); }
}
