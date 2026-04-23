package io.jenkins.plugins.pipeline_as_yaml_ng.model.step.control;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.Step;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.StepVisitor;

import java.util.List;

/**
 * Iterates over a list expression.
 *
 * <pre>
 * - forEach:
 *     items: "[1, 2, 3]"
 *     variable: n
 *     steps:
 *       - echo: "${n}"
 * </pre>
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class ForEachStep extends Step {
    @JsonProperty("items") private String items;
    @JsonProperty("variable") private String variable;
    @JsonProperty("steps") private List<Step> steps;

    public String getItems() { return items; }
    public void setItems(String items) { this.items = items; }
    public String getVariable() { return variable; }
    public void setVariable(String variable) { this.variable = variable; }
    public List<Step> getSteps() { return steps; }
    public void setSteps(List<Step> steps) { this.steps = steps; }

    @Override public void accept(StepVisitor visitor) { visitor.visitForEach(this); }
}
