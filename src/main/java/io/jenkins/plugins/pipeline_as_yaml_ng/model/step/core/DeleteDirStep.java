package io.jenkins.plugins.pipeline_as_yaml_ng.model.step.core;

import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.Step;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.StepVisitor;

public class DeleteDirStep extends Step {
    @Override public void accept(StepVisitor visitor) { visitor.visitDeleteDir(this); }
}
