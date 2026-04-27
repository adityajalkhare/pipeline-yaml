package io.jenkins.plugins.pipeline.yaml.model.step;

import com.fasterxml.jackson.annotation.JsonCreator;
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

    /**
     * How to expose the captured value. Optional sibling of {@code as:}.
     *
     * <ul>
     *   <li>{@code binding} (default) - emit {@code NAME = expr} (script binding).
     *       Visible everywhere as {@code ${NAME}}. May trigger Jenkins's
     *       "did you forget the def keyword?" advisory.
     *   <li>{@code env} - emit {@code env.NAME = expr}. Visible as
     *       {@code ${env.NAME}} in GStrings and as {@code $NAME} inside
     *       {@code sh}/{@code bat} steps. Stored as a String by Jenkins.
     *   <li>{@code both} - emit both {@code NAME = expr} and {@code env.NAME = NAME}.
     * </ul>
     */
    public enum CaptureScope {
        BINDING, ENV, BOTH;

        @JsonCreator
        public static CaptureScope fromString(String s) {
            if (s == null) return BINDING;
            switch (s.toLowerCase(java.util.Locale.ROOT)) {
                case "binding": return BINDING;
                case "env":     return ENV;
                case "both":    return BOTH;
                default:
                    throw new IllegalArgumentException(
                        "Invalid 'scope:' value '" + s + "'. Expected one of: binding, env, both.");
            }
        }
    }

    @JsonProperty("scope")
    private CaptureScope captureScope;

    /**
     * Universal Groovy escape hatch.
     *
     * <p>Reserved on the {@link Step} base class so it can appear at any step-bearing
     * position (top-level {@code steps:}, control-flow {@code then:}/{@code else:}/
     * {@code body:}/{@code catch:} bodies, post {@code always:}/{@code success:}/
     * etc., and any nested wrapper-step body). When set, the generator emits the
     * captured Groovy text verbatim instead of any structured rendering.
     *
     * <p>YAML form:
     * <pre>
     * - groovy: |
     *     def x = computeThing()
     *     if (x &gt; 0) { sh "./run.sh ${x}" }
     * </pre>
     *
     * <p>This field exists so that future Tier-1 typed-script support can produce
     * {@code groovy:} fallbacks at any sub-position whose pattern the typed-script
     * extractor doesn't recognise, without a YAML schema-breaking change.
     */
    @JsonProperty("groovy")
    private String groovy;

    public String getCaptureAs() { return captureAs; }
    public void setCaptureAs(String captureAs) { this.captureAs = captureAs; }

    /** Never null in effect; returns {@link CaptureScope#BINDING} when unset. */
    public CaptureScope getCaptureScope() {
        return captureScope != null ? captureScope : CaptureScope.BINDING;
    }
    public void setCaptureScope(CaptureScope captureScope) { this.captureScope = captureScope; }

    public String getGroovy() { return groovy; }
    public void setGroovy(String groovy) { this.groovy = groovy; }

    /**
     * Accepts a {@link StepVisitor} for code generation.
     */
    public abstract void accept(StepVisitor visitor);
}

