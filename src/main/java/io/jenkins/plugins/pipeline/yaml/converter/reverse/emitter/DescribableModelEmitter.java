package io.jenkins.plugins.pipeline.yaml.converter.reverse.emitter;

import edu.umd.cs.findbugs.annotations.CheckForNull;
import hudson.Extension;
import org.jenkinsci.plugins.structs.describable.DescribableModel;
import org.jenkinsci.plugins.structs.describable.DescribableParameter;
import org.jenkinsci.plugins.structs.describable.HomogeneousObjectType;
import org.jenkinsci.plugins.structs.describable.HeterogeneousObjectType;
import org.jenkinsci.plugins.structs.describable.ParameterType;
import org.jenkinsci.plugins.structs.describable.UninstantiatedDescribable;

import java.util.*;

/**
 * Default emitter that uses {@link DescribableModel} reflection to produce YAML shapes.
 * Handles all steps generically via {@link UninstantiatedDescribable} introspection.
 * Plugin-specific emitters override by priority.
 *
 * <p>Decision logic mirrors {@code Snippetizer.functionCall()} in reverse:
 * <ul>
 *   <li>UD with sole required arg matching single provided arg → positional scalar</li>
 *   <li>UD with block body → map of args + nested steps</li>
 *   <li>Otherwise → named-argument map</li>
 * </ul>
 *
 * <p>Type coercion uses {@link ParameterType} hierarchy (not ArgKind).
 */
@Extension
public class DescribableModelEmitter extends StepYamlEmitter {

    @Override
    public int priority() { return 0; } // lowest - always overridable

    @Override
    public Object emit(UninstantiatedDescribable ud, @CheckForNull List<Object> bodySteps) {
        Map<String, ?> args = ud.getArguments();
        DescribableModel<?> model = ud.getModel();

        // Empty args + no body = bare option (e.g. timestamps())
        if (args.isEmpty() && bodySteps == null) {
            return Map.of();
        }

        // Positional shorthand: UD reports sole required argument matches
        if (bodySteps == null && ud.hasSoleRequiredArgument()) {
            Object val = args.values().iterator().next();
            String paramName = args.keySet().iterator().next();
            return coerceForYaml(val, findParam(model, paramName));
        }

        // Block wrapper: named args + nested steps
        if (bodySteps != null) {
            Map<String, Object> result = new LinkedHashMap<>();
            for (var entry : args.entrySet()) {
                result.put(entry.getKey(), coerceForYaml(entry.getValue(), findParam(model, entry.getKey())));
            }
            result.put("steps", bodySteps);
            return result;
        }

        // Named form: all args as map, type-coerced via ParameterType
        Map<String, Object> result = new LinkedHashMap<>();
        for (var entry : args.entrySet()) {
            result.put(entry.getKey(), coerceForYaml(entry.getValue(), findParam(model, entry.getKey())));
        }
        return result;
    }

    /**
     * Coerce a value to the correct Java type for YAML serialization.
     * Jackson-YAML handles quoting automatically based on the Java type.
     */
    private Object coerceForYaml(Object value, @CheckForNull DescribableParameter param) {
        if (param == null) return value;
        Class<?> erasedType = param.getErasedType();

        // String param: keep as Java String (Jackson auto-quotes numeric-looking strings)
        if (erasedType == String.class) {
            return value;
        }
        // Boolean coercion
        if ((erasedType == boolean.class || erasedType == Boolean.class) && value instanceof String s) {
            return Boolean.parseBoolean(s);
        }
        // Integer coercion
        if ((erasedType == int.class || erasedType == Integer.class) && value instanceof String s) {
            try { return Integer.parseInt(s); } catch (NumberFormatException e) { return value; }
        }
        // Long coercion
        if ((erasedType == long.class || erasedType == Long.class) && value instanceof String s) {
            try { return Long.parseLong(s); } catch (NumberFormatException e) { return value; }
        }
        // Nested describable types - pass through as-is for now
        ParameterType pt = param.getType();
        if (value instanceof Map<?,?> && (pt instanceof HomogeneousObjectType || pt instanceof HeterogeneousObjectType)) {
            return value;
        }
        return value;
    }

    private @CheckForNull DescribableParameter findParam(@CheckForNull DescribableModel<?> model, String name) {
        if (model == null) return null;
        return model.getParameter(name);
    }
}
