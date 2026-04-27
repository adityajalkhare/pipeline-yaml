package io.jenkins.plugins.pipeline.yaml.model.step;

import io.jenkins.plugins.pipeline.yaml.model.step.control.EachStep;
import io.jenkins.plugins.pipeline.yaml.model.step.control.IfStep;
import io.jenkins.plugins.pipeline.yaml.model.step.control.SwitchStep;
import io.jenkins.plugins.pipeline.yaml.model.step.control.TryCatchStep;
import io.jenkins.plugins.pipeline.yaml.model.step.control.WhileStep;
import io.jenkins.plugins.pipeline.yaml.model.step.generic.GenericStep;

/**
 * Visitor interface for step code generation.
 *
 * <p>Per Rule 6 of the plugin SKILL ("NO HARDCODED STEP NAMES") this interface
 * carries visitors ONLY for Groovy LANGUAGE constructs that have no
 * {@code StepDescriptor} (the Groovy compiler, not Jenkins, parses them):
 * {@code if/else}, {@code try/catch/finally}, {@code while}, {@code each}, {@code switch}.
 * Every real Jenkins step (sh, error, sleep, git, waitUntil, retry, ...)
 * routes through {@link #visitGeneric(GenericStep)} and is rendered from
 * {@link io.jenkins.plugins.pipeline.yaml.registry.StepRegistry} data.
 */
public interface StepVisitor {

    // --- Control flow (Groovy language constructs only) ---
    void visitIf(IfStep step);
    void visitEach(EachStep step);
    void visitTryCatch(TryCatchStep step);
    void visitWhile(WhileStep step);
    void visitSwitch(SwitchStep step);

    // --- Generic fallback for every real Jenkins step ---
    void visitGeneric(GenericStep step);
}


