package io.jenkins.plugins.pipeline_as_yaml_ng.model.step.core;

import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.Step;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.StepVisitor;

/**
 * {@code isUnix:} step - returns true when the agent is Unix-like.
 *
 * <pre>
 * - isUnix:
 *     as: UNIX_AGENT
 * </pre>
 */
public class IsUnixStep extends Step {
    @Override public void accept(StepVisitor visitor) { visitor.visitIsUnix(this); }
}
