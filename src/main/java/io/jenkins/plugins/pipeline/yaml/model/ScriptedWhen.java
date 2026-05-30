package io.jenkins.plugins.pipeline.yaml.model;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Optional {@code when:} directive on a scripted stage.
 * When present, the stage body is wrapped in an {@code if (expression) { }} check.
 *
 * <pre>
 * - stage: Deploy
 *   when:
 *     expression: "env.BRANCH_NAME == 'main'"
 *   steps:
 *     - sh: "kubectl apply -f deploy.yaml"
 * </pre>
 */
public class ScriptedWhen {

    @JsonProperty("expression")
    private String expression;

    public String getExpression() { return expression; }
    public void setExpression(String expression) { this.expression = expression; }
}
