package io.jenkins.plugins.pipeline_as_yaml_ng.model.step.generic;

import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.Step;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.StepVisitor;

import java.util.Map;

/**
 * Fallback step for any YAML key not explicitly known.
 *
 * The generator emits a best-effort Groovy call using the step name and value.
 * For auto-discovery via {@code StepDescriptor.all()} see the StepRegistry (Phase 1 step 12).
 */
public class GenericStep extends Step {
    private String stepName;
    private Object rawValue;

    public String getStepName() { return stepName; }
    public void setStepName(String stepName) { this.stepName = stepName; }
    public Object getRawValue() { return rawValue; }
    public void setRawValue(Object rawValue) { this.rawValue = rawValue; }

    @Override public void accept(StepVisitor visitor) { visitor.visitGeneric(this); }
}
