package io.jenkins.plugins.pipeline.yaml.converter.scripted;

import java.util.List;

import org.codehaus.groovy.ast.ModuleNode;
import org.codehaus.groovy.ast.expr.ArgumentListExpression;
import org.codehaus.groovy.ast.expr.ClosureExpression;
import org.codehaus.groovy.ast.expr.Expression;
import org.codehaus.groovy.ast.expr.MethodCallExpression;
import org.codehaus.groovy.ast.expr.TupleExpression;
import org.codehaus.groovy.ast.stmt.BlockStatement;
import org.codehaus.groovy.ast.stmt.ExpressionStatement;
import org.codehaus.groovy.ast.stmt.Statement;
import org.codehaus.groovy.control.CompilationFailedException;
import org.codehaus.groovy.control.CompilationUnit;
import org.codehaus.groovy.control.Phases;

/**
 * Reusable Groovy {@link CompilationUnit} / {@link ModuleNode} helpers
 * extracted from the now-retired {@code AstGroovyWalker} during Phase 2.0
 * Phase D. Engine for the upcoming {@code GroovyToYamlScriptedConverter}
 * (step 4.39) and for lifting typed sub-shapes out of {@code script {}}
 * blocks inside declarative pipelines (paired with the universal
 * {@code groovy:} escape hatch from {@code GAP-TIER1-RESERVATIONS}).
 *
 * <p>Package-private utility - no instances. The class is in a dedicated
 * {@code scripted} subpackage so the upcoming scripted converter can be
 * developed without re-coupling to the deleted declarative Block IR.
 */
public final class GroovyAstUtils {

    private GroovyAstUtils() {}

    /**
     * Compile {@code source} through {@link Phases#CONVERSION} and return the
     * first {@link ModuleNode}. Throws {@link IllegalStateException} on
     * compile failure or when no module is produced.
     */
    public static ModuleNode compile(String source) {
        CompilationUnit cu = new CompilationUnit();
        cu.addSource("input.groovy", source);
        try {
            cu.compile(Phases.CONVERSION);
        } catch (CompilationFailedException e) {
            throw new IllegalStateException("Groovy AST compilation failed: " + e.getMessage(), e);
        }
        var modules = cu.getAST() == null ? null : cu.getAST().getModules();
        if (modules == null || modules.isEmpty()) {
            throw new IllegalStateException("CompilationUnit produced no ModuleNodes.");
        }
        return modules.get(0);
    }

    /**
     * Find the first top-level {@link MethodCallExpression} in {@code module}
     * whose method name equals {@code methodName}. Returns {@code null} if no
     * matching call exists.
     */
    public static MethodCallExpression findTopLevelMethodCall(ModuleNode module, String methodName) {
        BlockStatement block = module.getStatementBlock();
        if (block == null) return null;
        for (Statement st : block.getStatements()) {
            MethodCallExpression mce = asMethodCall(st);
            if (mce != null && methodName.equals(mce.getMethodAsString())) {
                return mce;
            }
        }
        return null;
    }

    /**
     * Cast a {@link Statement} to a {@link MethodCallExpression} when it is an
     * {@link ExpressionStatement} wrapping one; {@code null} otherwise.
     */
    public static MethodCallExpression asMethodCall(Statement st) {
        if (!(st instanceof ExpressionStatement es)) return null;
        Expression expr = es.getExpression();
        return expr instanceof MethodCallExpression mce ? mce : null;
    }

    /**
     * Return the trailing {@link ClosureExpression} argument of {@code mce},
     * or {@code null} when the call has no closure-bearing tail (i.e. it's a
     * leaf invocation rather than a block-bearing DSL call).
     */
    public static ClosureExpression lastClosureArg(MethodCallExpression mce) {
        Expression args = mce.getArguments();
        List<Expression> argList = flattenArgs(args);
        if (argList.isEmpty()) return null;
        Expression last = argList.get(argList.size() - 1);
        return last instanceof ClosureExpression ce ? ce : null;
    }

    /**
     * Flatten the {@link MethodCallExpression#getArguments()} payload into a
     * uniform list, smoothing over the {@link ArgumentListExpression} vs raw
     * {@link TupleExpression} variants Groovy emits in different positions.
     */
    public static List<Expression> flattenArgs(Expression args) {
        if (args instanceof ArgumentListExpression ale) return ale.getExpressions();
        if (args instanceof TupleExpression te) return te.getExpressions();
        return List.of();
    }
}
