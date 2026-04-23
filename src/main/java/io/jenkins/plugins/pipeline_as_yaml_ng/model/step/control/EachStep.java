package io.jenkins.plugins.pipeline_as_yaml_ng.model.step.control;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.Step;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.StepDeserializer;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.StepVisitor;

import java.util.List;

/**
 * {@code each:} step - step-level iteration using Groovy's {@code .each {}}.
 *
 * This is the step-level counterpart to {@code forEach:} (which generates stage-level iteration).
 * Use {@code each:} when iterating over a list to execute steps for each item, inside an
 * existing step sequence.
 *
 * <pre>
 * - each:
 *     in: "${env.MODULES.split(',')}"
 *     var: module
 *     steps:
 *       - sh: "cd ${module} &amp;&amp; mvn test"
 * </pre>
 *
 * Generates:
 * <pre>
 * env.MODULES.split(',').each { module ->
 *     sh "cd ${module} &amp;&amp; mvn test"
 * }
 * </pre>
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class EachStep extends Step {
    @JsonProperty("in") private String in;
    @JsonProperty("var") private String var;
    @JsonProperty("steps")
    @JsonDeserialize(contentUsing = StepDeserializer.class)
    private List<Step> steps;

    public String getIn() { return in; }
    public void setIn(String in) { this.in = in; }
    public String getVar() { return var; }
    public void setVar(String var) { this.var = var; }
    public List<Step> getSteps() { return steps; }
    public void setSteps(List<Step> steps) { this.steps = steps; }

    @Override public void accept(StepVisitor visitor) { visitor.visitEach(this); }
}
