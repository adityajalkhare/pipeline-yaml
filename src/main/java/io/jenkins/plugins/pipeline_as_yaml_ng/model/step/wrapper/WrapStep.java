package io.jenkins.plugins.pipeline_as_yaml_ng.model.step.wrapper;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.Step;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.StepDeserializer;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.StepVisitor;

import java.util.List;
import java.util.Map;

/**
 * {@code wrap:} step - generic escape hatch for any Jenkins {@code BuildWrapper} class.
 *
 * Use this for legacy build wrappers that don't have a dedicated Groovy step function.
 *
 * <pre>
 * - wrap:
 *     $class: BuildUser
 *     steps:
 *       - sh: "echo ${BUILD_USER}"
 * </pre>
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class WrapStep extends Step {
    @JsonProperty("$class") private String wrapperClass;
    @JsonProperty("steps")
    @JsonDeserialize(contentUsing = StepDeserializer.class)
    private List<Step> steps;

    /** Additional named parameters passed to the wrapper (everything except $class and steps). */
    private Map<String, Object> params;

    public String getWrapperClass() { return wrapperClass; }
    public void setWrapperClass(String wrapperClass) { this.wrapperClass = wrapperClass; }
    public List<Step> getSteps() { return steps; }
    public void setSteps(List<Step> steps) { this.steps = steps; }
    public Map<String, Object> getParams() { return params; }
    public void setParams(Map<String, Object> params) { this.params = params; }

    @Override public void accept(StepVisitor visitor) { visitor.visitWrap(this); }
}
