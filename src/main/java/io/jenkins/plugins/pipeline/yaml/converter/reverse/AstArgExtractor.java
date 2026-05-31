package io.jenkins.plugins.pipeline.yaml.converter.reverse;

import org.codehaus.groovy.ast.expr.*;
import org.jenkinsci.plugins.structs.describable.DescribableModel;
import org.jenkinsci.plugins.structs.describable.DescribableParameter;
import org.jenkinsci.plugins.structs.describable.UninstantiatedDescribable;
import org.jenkinsci.plugins.workflow.steps.StepDescriptor;

import java.util.*;

/**
 * Extracts typed argument values from Groovy AST {@link MethodCallExpression} nodes
 * and wraps them as {@link UninstantiatedDescribable} for downstream emission.
 *
 * Uses {@link DescribableModel} at runtime to resolve positional parameter names.
 * {@code CustomDescribableModel} canonicalization is applied later in EmitterResolver (Phase 3).
 */
public final class AstArgExtractor {

    private AstArgExtractor() {}

    /**
     * Given a step function call, extract arguments and wrap as UD.
     * Returns null when the expression is too complex to extract cleanly
     * (caller falls back to script: block).
     */
    public static UninstantiatedDescribable extractAsUD(MethodCallExpression mce) {
        String funcName = mce.getMethodAsString();
        if (funcName == null) return null;

        // Resolve StepDescriptor (direct or meta-step)
        StepDescriptor sd = StepDescriptor.byFunctionName(funcName);
        DescribableModel<?> model = null;
        if (sd != null) {
            try { model = DescribableModel.of(sd.clazz); } catch (Exception ignored) {}
        } else {
            // Try meta-step resolution: symbol might be a @Symbol on a Describable
            List<StepDescriptor> metaSteps = StepDescriptor.metaStepsOf(funcName);
            if (metaSteps.size() == 1) {
                sd = metaSteps.get(0);
                try { model = DescribableModel.of(sd.clazz); } catch (Exception ignored) {}
            }
        }

        Map<String, Object> args = extractArgs(mce, model);
        if (args == null) return null;

        UninstantiatedDescribable ud = new UninstantiatedDescribable(funcName, null, args);
        if (model != null) {
            ud.setModel(model);
        }
        return ud;
    }

    /**
     * Raw argument extraction from AST - produces Map or null.
     * Positional arguments are resolved inline using the model's sole required parameter.
     * If positional can't resolve, returns null (triggers script fallback).
     */
    private static Map<String, Object> extractArgs(MethodCallExpression mce,
                                                   DescribableModel<?> model) {
        // Use flattenArgs to handle both ArgumentListExpression and TupleExpression
        List<Expression> exprs = GroovyAstUtils.flattenArgs(mce.getArguments());
        if (exprs.isEmpty()) return new LinkedHashMap<>();

        // Single closure arg = block wrapper with no params
        if (exprs.size() == 1 && exprs.get(0) instanceof ClosureExpression) {
            return new LinkedHashMap<>();
        }

        // Named args: first arg is a NamedArgumentListExpression or MapExpression
        Expression first = exprs.get(0);
        if (first instanceof NamedArgumentListExpression nale) {
            return extractFromMapEntries(nale.getMapEntryExpressions());
        }
        if (first instanceof MapExpression me && !(first instanceof NamedArgumentListExpression)) {
            return extractFromMapEntries(me.getMapEntryExpressions());
        }

        // Single positional arg (with or without trailing closure)
        if (exprs.size() == 1 || (exprs.size() == 2 && exprs.get(1) instanceof ClosureExpression)) {
            Object val = extractLiteral(exprs.get(0));
            if (val != null) {
                // Resolve positional to named param inline
                DescribableParameter sole = model != null ? model.getSoleRequiredParameter() : null;
                if (sole != null) {
                    LinkedHashMap<String, Object> result = new LinkedHashMap<>();
                    result.put(sole.getName(), val);
                    return result;
                }
                // No model or no sole param - can't determine param name
                return null;
            }
        }
        return null; // unparseable
    }

    private static Map<String, Object> extractFromMapEntries(List<MapEntryExpression> entries) {
        Map<String, Object> result = new LinkedHashMap<>();
        for (MapEntryExpression entry : entries) {
            String key = extractLiteralString(entry.getKeyExpression());
            if (key == null) return null;
            Object val = extractLiteral(entry.getValueExpression());
            if (val == null) val = entry.getValueExpression().getText();
            result.put(key, val);
        }
        return result;
    }

    /** Extract a literal value from a constant expression. */
    static Object extractLiteral(Expression expr) {
        if (expr instanceof ConstantExpression ce) return ce.getValue();
        if (expr instanceof GStringExpression gse) return gse.getText();
        if (expr instanceof ListExpression le) {
            List<Object> items = new ArrayList<>();
            for (Expression e : le.getExpressions()) {
                Object val = extractLiteral(e);
                items.add(val != null ? val : e.getText());
            }
            return items;
        }
        if (expr instanceof MapExpression me) {
            Map<String, Object> map = new LinkedHashMap<>();
            for (MapEntryExpression entry : me.getMapEntryExpressions()) {
                String key = extractLiteralString(entry.getKeyExpression());
                Object val = extractLiteral(entry.getValueExpression());
                if (key != null) map.put(key, val != null ? val : entry.getValueExpression().getText());
            }
            return map;
        }
        // Non-literal (method call, property access, binary expr, etc.)
        return null;
    }

    private static String extractLiteralString(Expression expr) {
        if (expr instanceof ConstantExpression ce && ce.getValue() instanceof String s) return s;
        return null;
    }
}
