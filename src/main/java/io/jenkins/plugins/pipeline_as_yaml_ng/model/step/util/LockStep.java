package io.jenkins.plugins.pipeline_as_yaml_ng.model.step.util;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.Step;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.StepVisitor;

import java.util.List;

@JsonIgnoreProperties(ignoreUnknown = true)
public class LockStep extends Step {
    @JsonProperty("resource") private String resource;
    @JsonProperty("label") private String label;
    @JsonProperty("quantity") private Integer quantity;
    @JsonProperty("inversePrecedence") private Boolean inversePrecedence;
    @JsonProperty("skipIfLocked") private Boolean skipIfLocked;
    @JsonProperty("variable") private String variable;
    @JsonProperty("steps") private List<Step> steps;

    public String getResource() { return resource; }
    public void setResource(String resource) { this.resource = resource; }
    public String getLabel() { return label; }
    public void setLabel(String label) { this.label = label; }
    public Integer getQuantity() { return quantity; }
    public void setQuantity(Integer quantity) { this.quantity = quantity; }
    public Boolean getInversePrecedence() { return inversePrecedence; }
    public void setInversePrecedence(Boolean inversePrecedence) { this.inversePrecedence = inversePrecedence; }
    public Boolean getSkipIfLocked() { return skipIfLocked; }
    public void setSkipIfLocked(Boolean skipIfLocked) { this.skipIfLocked = skipIfLocked; }
    public String getVariable() { return variable; }
    public void setVariable(String variable) { this.variable = variable; }
    public List<Step> getSteps() { return steps; }
    public void setSteps(List<Step> steps) { this.steps = steps; }

    @Override public void accept(StepVisitor visitor) { visitor.visitLock(this); }
}
