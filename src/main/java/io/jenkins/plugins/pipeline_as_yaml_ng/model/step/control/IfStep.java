package io.jenkins.plugins.pipeline_as_yaml_ng.model.step.control;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.Step;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.StepVisitor;

import java.util.List;

/**
 * Inline if / elseIf / else control flow.
 *
 * <pre>
 * - if:
 *     condition: "params.ENV == 'prod'"
 *     then:
 *       - sh: ./deploy-prod.sh
 *     elseIf:
 *       - condition: "params.ENV == 'staging'"
 *         then:
 *           - sh: ./deploy-staging.sh
 *     else:
 *       - echo: "unknown environment"
 * </pre>
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class IfStep extends Step {
    @JsonProperty("condition") private String condition;
    @JsonProperty("then") private List<Step> then;
    @JsonProperty("elseIf") private List<ElseIfClause> elseIf;
    @JsonProperty("else") private List<Step> otherwise;

    public String getCondition() { return condition; }
    public void setCondition(String condition) { this.condition = condition; }
    public List<Step> getThen() { return then; }
    public void setThen(List<Step> then) { this.then = then; }
    public List<ElseIfClause> getElseIf() { return elseIf; }
    public void setElseIf(List<ElseIfClause> elseIf) { this.elseIf = elseIf; }
    public List<Step> getOtherwise() { return otherwise; }
    public void setOtherwise(List<Step> otherwise) { this.otherwise = otherwise; }

    @Override public void accept(StepVisitor visitor) { visitor.visitIf(this); }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class ElseIfClause {
        @JsonProperty("condition") private String condition;
        @JsonProperty("then") private List<Step> then;

        public String getCondition() { return condition; }
        public void setCondition(String condition) { this.condition = condition; }
        public List<Step> getThen() { return then; }
        public void setThen(List<Step> then) { this.then = then; }
    }
}

