package io.jenkins.plugins.pipeline.yaml.model.step.generic;

import io.jenkins.plugins.pipeline.yaml.model.step.Step;
import io.jenkins.plugins.pipeline.yaml.model.step.StepVisitor;

import java.util.List;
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
    /** When non-null, the step is a block-bearing wrapper and these are its body steps. */
    private List<Step> body;
    /**
     * Body for steps with {@code bodyKind == RAW_GROOVY_BODY} (currently only
     * {@code script {}}). Mutually exclusive with {@link #body}.
     *
     * <p>Typed as {@link Object} (not {@link String}) so the field can later carry a
     * structured representation (e.g. {@code List<ScriptStatement>}) for Tier-1 typed
     * script-block support without a YAML schema-breaking change. Today the
     * generator only knows how to render the {@link String} case; any other type is
     * a programming error.
     */
    private Object rawBody;

    public String getStepName() { return stepName; }
    public void setStepName(String stepName) { this.stepName = stepName; }
    public Object getRawValue() { return rawValue; }
    public void setRawValue(Object rawValue) { this.rawValue = rawValue; }
    public List<Step> getBody() { return body; }
    public void setBody(List<Step> body) { this.body = body; }
    /**
     * Returns the raw-body payload as a {@link String} when present, or {@code null}
     * if no raw body is set. Throws {@link IllegalStateException} if a non-String
     * payload is encountered (reserved for future structured types).
     */
    public String getRawBody() {
        if (rawBody == null) return null;
        if (rawBody instanceof String s) return s;
        throw new IllegalStateException(
                "GenericStep.rawBody is reserved for future structured script bodies; "
                + "current generator only supports String. Got: " + rawBody.getClass().getName());
    }
    public Object getRawBodyRaw() { return rawBody; }
    public void setRawBody(Object rawBody) { this.rawBody = rawBody; }

    @Override public void accept(StepVisitor visitor) { visitor.visitGeneric(this); }
}
