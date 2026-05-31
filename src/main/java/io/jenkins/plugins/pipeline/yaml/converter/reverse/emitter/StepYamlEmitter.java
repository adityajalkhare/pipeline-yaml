package io.jenkins.plugins.pipeline.yaml.converter.reverse.emitter;

import edu.umd.cs.findbugs.annotations.CheckForNull;
import hudson.ExtensionPoint;
import org.jenkinsci.plugins.structs.describable.UninstantiatedDescribable;

import java.util.List;

/**
 * SPI for plugins to contribute custom YAML representations of their steps.
 *
 * When the reverse converter encounters a Groovy step call, it iterates all
 * registered emitters by descending priority. The first one that returns
 * non-null wins.
 *
 * Default implementation ({@link DescribableModelEmitter}) handles all steps
 * using Jenkins runtime reflection. Plugin authors only need this SPI when
 * they want a YAML shape different from the auto-detected one.
 */
public abstract class StepYamlEmitter implements ExtensionPoint {

    /**
     * Priority for ordering. Higher = checked first.
     * Default generic emitter = 0. Plugin overrides should use 50-100.
     */
    public int priority() { return 0; }

    /**
     * Emit the YAML value for a step call.
     *
     * @param ud         the step as an UninstantiatedDescribable (symbol = function name,
     *                   arguments = named args extracted from AST, model = cached if available)
     * @param bodySteps  nested steps if this is a block wrapper; null otherwise
     * @return YAML-model shape (String for scalar, Map for named, List for sequence)
     *         or null if this emitter does not handle the step
     */
    @CheckForNull
    public abstract Object emit(UninstantiatedDescribable ud,
                                @CheckForNull List<Object> bodySteps);
}
