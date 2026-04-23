package io.jenkins.plugins.pipeline_as_yaml_ng.model.step;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Base class for all pipeline steps.
 *
 * Subclasses represent specific typed steps (sh, echo, checkout, etc.).
 * The {@link StepDeserializer} reads the YAML key to determine which subclass to instantiate.
 * It is registered via {@code @JsonDeserialize(contentUsing = StepDeserializer.class)} on each
 * {@code List<Step>} field rather than on this class, to avoid re-triggering the deserializer
 * when subclass fields are populated via {@code treeToValue}.
 *
 * Any step that returns a value can capture it into a Groovy variable via the {@code as:} field:
 * <pre>
 * - sh:
 *     script: "git rev-parse HEAD"
 *     returnStdout: true
 *     as: GIT_COMMIT
 * </pre>
 * generates: {@code def GIT_COMMIT = sh(script: 'git rev-parse HEAD', returnStdout: true).trim()}
 */
public abstract class Step {

    /** If set, wraps the generated Groovy call as {@code def NAME = <expression>}. */
    @JsonProperty("as")
    private String captureAs;

    public String getCaptureAs() { return captureAs; }
    public void setCaptureAs(String captureAs) { this.captureAs = captureAs; }

    /**
     * Accepts a {@link StepVisitor} for code generation.
     */
    public abstract void accept(StepVisitor visitor);
}

