package io.jenkins.plugins.pipeline_as_yaml_ng.model.step.control;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.Step;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.StepVisitor;

import java.util.List;

/**
 * Try/catch/finally control flow.
 *
 * <pre>
 * - tryCatch:
 *     steps:
 *       - sh: ./risky.sh
 *     catch:
 *       variable: err
 *       steps:
 *         - echo: "caught: ${err}"
 *     finally:
 *       - cleanWs
 * </pre>
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class TryCatchStep extends Step {
    @JsonProperty("steps") private List<Step> steps;
    @JsonProperty("catch") private CatchClause catchClause;
    @JsonProperty("finally") private List<Step> finallySteps;

    public List<Step> getSteps() { return steps; }
    public void setSteps(List<Step> steps) { this.steps = steps; }
    public CatchClause getCatchClause() { return catchClause; }
    public void setCatchClause(CatchClause catchClause) { this.catchClause = catchClause; }
    public List<Step> getFinallySteps() { return finallySteps; }
    public void setFinallySteps(List<Step> finallySteps) { this.finallySteps = finallySteps; }

    @Override public void accept(StepVisitor visitor) { visitor.visitTryCatch(this); }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class CatchClause {
        @JsonProperty("variable") private String variable;
        /**
         * Optional exception type to catch. When omitted, catches any exception (bare catch).
         * Examples: "Exception", "IOException", "hudson.AbortException"
         *
         * <pre>
         * catch:
         *   type: IOException
         *   variable: e
         *   steps:
         *     - echo: "IO error"
         * </pre>
         */
        @JsonProperty("type") private String exceptionType;
        @JsonProperty("steps") private List<Step> steps;

        public String getVariable() { return variable; }
        public void setVariable(String variable) { this.variable = variable; }
        public String getExceptionType() { return exceptionType; }
        public void setExceptionType(String exceptionType) { this.exceptionType = exceptionType; }
        public List<Step> getSteps() { return steps; }
        public void setSteps(List<Step> steps) { this.steps = steps; }
    }
}
