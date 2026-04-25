package io.jenkins.plugins.pipeline_as_yaml_ng.model.step.control;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.Step;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.StepVisitor;

import java.util.List;

/**
 * Switch/case control flow.
 *
 * <pre>
 * - switch:
 *     on: "${env.BRANCH_NAME}"
 *     cases:
 *       - case: main
 *         steps:
 *           - sh: ./deploy-prod.sh
 *         # terminator defaults to 'break'; use 'continue' to jump to next enclosing loop iteration
 *       - case: develop
 *         steps:
 *           - sh: ./deploy-dev.sh
 *       - case: staging    # no steps = fall-through to next case
 *       - case: preprod
 *         steps:
 *           - sh: ./deploy-staging.sh
 *         terminator: continue
 *     default:
 *       - echo: "unknown branch"
 * </pre>
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class SwitchStep extends Step {
    @JsonProperty("on") private String on;
    @JsonProperty("cases") private List<CaseClause> cases;
    @JsonProperty("default") private List<Step> defaultSteps;

    public String getOn() { return on; }
    public void setOn(String on) { this.on = on; }
    public List<CaseClause> getCases() { return cases; }
    public void setCases(List<CaseClause> cases) { this.cases = cases; }
    public List<Step> getDefaultSteps() { return defaultSteps; }
    public void setDefaultSteps(List<Step> defaultSteps) { this.defaultSteps = defaultSteps; }

    @Override public void accept(StepVisitor visitor) { visitor.visitSwitch(this); }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class CaseClause {
        @JsonProperty("case") private String value;
        @JsonProperty("steps") private List<Step> steps;
        /**
         * Controls the statement emitted after the case body.
         * Omit (or set to "break") for normal case exit.
         * Set to "continue" to jump to the next iteration of the enclosing loop.
         * No value needed on a fall-through label (a case with no steps).
         */
        @JsonProperty("terminator") private String terminator;

        public String getValue() { return value; }
        public void setValue(String value) { this.value = value; }
        public List<Step> getSteps() { return steps; }
        public void setSteps(List<Step> steps) { this.steps = steps; }
        public String getTerminator() { return terminator; }
        public void setTerminator(String terminator) { this.terminator = terminator; }
    }
}
