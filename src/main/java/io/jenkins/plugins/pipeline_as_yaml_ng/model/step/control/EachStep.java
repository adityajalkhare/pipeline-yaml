package io.jenkins.plugins.pipeline_as_yaml_ng.model.step.control;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.Step;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.StepDeserializer;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.StepVisitor;

import java.util.List;

/**
 * {@code each:} step - iterates over a list using Groovy's {@code .each {}}.
 *
 * Works at both step level (inside a {@code steps:} list) and stage level
 * (inside a {@code stages:} list, wrapping sub-stages).
 *
 * The {@code items:} field accepts four forms - pick whichever is clearest:
 *
 * <pre>
 * # Static list
 * - each:
 *     items: [api, ui, worker]
 *     as: svc
 *
 * # Jenkins parameter (tokenizes on comma by default)
 * - each:
 *     items:
 *       param: SRVC
 *       tokenize: ","
 *     as: svc
 *
 * # Environment variable
 * - each:
 *     items:
 *       env: MODULES
 *       tokenize: ":"
 *     as: m
 *
 * # Explicit Groovy expression (escape hatch)
 * - each:
 *     items:
 *       expr: "readFile('services.txt').trim().split('\\n')"
 *     as: f
 *
 * # Plain string (backward-compatible)
 * - each:
 *     items: "params.SRVC.split(',')"
 *     as: svc
 * </pre>
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class EachStep extends Step {
    @JsonProperty("items") private ItemsExpression items;
    @JsonProperty("as") private String as;
    @JsonProperty("steps")
    @JsonDeserialize(contentUsing = StepDeserializer.class)
    private List<Step> steps;

    public ItemsExpression getItems() { return items; }
    public void setItems(ItemsExpression items) { this.items = items; }
    public String getAs() { return as; }
    public void setAs(String as) { this.as = as; }
    public List<Step> getSteps() { return steps; }
    public void setSteps(List<Step> steps) { this.steps = steps; }

    @Override public void accept(StepVisitor visitor) { visitor.visitEach(this); }
}
