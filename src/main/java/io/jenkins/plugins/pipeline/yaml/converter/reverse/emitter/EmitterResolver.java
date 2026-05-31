package io.jenkins.plugins.pipeline.yaml.converter.reverse.emitter;

import edu.umd.cs.findbugs.annotations.CheckForNull;
import hudson.ExtensionList;
import org.jenkinsci.plugins.structs.describable.CustomDescribableModel;
import org.jenkinsci.plugins.structs.describable.UninstantiatedDescribable;
import org.jenkinsci.plugins.workflow.steps.StepDescriptor;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Dispatches step emission through the {@link StepYamlEmitter} extension chain.
 * Applies {@link CustomDescribableModel} canonicalization before dispatch.
 *
 * <p>This is the glue layer connecting {@code AstArgExtractor} (which produces
 * {@link UninstantiatedDescribable} from raw Groovy AST) to the emitter SPI
 * (which converts UD to YAML shapes).
 */
public final class EmitterResolver {

    private static final Logger LOGGER = Logger.getLogger(EmitterResolver.class.getName());

    private EmitterResolver() {}

    /**
     * Emit a YAML shape for the given step.
     *
     * @param ud        the step as an UninstantiatedDescribable (symbol + args + model)
     * @param bodySteps nested steps if this is a block wrapper; null otherwise
     * @return YAML-model shape (String for scalar, Map for named, etc.)
     *         or null if no emitter can handle the step (caller falls to groovy: escape)
     */
    @CheckForNull
    public static Object emitStep(UninstantiatedDescribable ud, @CheckForNull List<Object> bodySteps) {
        if (ud.getSymbol() == null) return null;

        ud = applyCdm(ud);

        List<StepYamlEmitter> emitters = new ArrayList<>(ExtensionList.lookup(StepYamlEmitter.class));
        emitters.sort(Comparator.comparingInt(StepYamlEmitter::priority).reversed());

        for (StepYamlEmitter emitter : emitters) {
            Object result = emitter.emit(ud, bodySteps);
            if (result != null) return result;
        }
        return null;
    }

    /**
     * Applies CustomDescribableModel canonicalization if the step's Descriptor
     * implements CDM. This normalizes deprecated param aliases and non-standard
     * DataBound patterns to their canonical form.
     *
     * <p>CDM was designed for UDs produced by {@code DescribableModel.uninstantiate2()}.
     * AST-extracted UDs may have different shapes, so any CDM failure is caught and
     * the original UD is returned unchanged.
     */
    private static UninstantiatedDescribable applyCdm(UninstantiatedDescribable ud) {
        StepDescriptor sd = StepDescriptor.byFunctionName(ud.getSymbol());
        if (sd == null) return ud;
        CustomDescribableModel cdm = CustomDescribableModel.of(sd.clazz);
        if (cdm == null) return ud;
        try {
            return cdm.customUninstantiate(ud);
        } catch (Exception e) {
            LOGGER.log(Level.FINE, "CDM.customUninstantiate failed for " + ud.getSymbol()
                    + ", using original UD", e);
            return ud;
        }
    }
}
