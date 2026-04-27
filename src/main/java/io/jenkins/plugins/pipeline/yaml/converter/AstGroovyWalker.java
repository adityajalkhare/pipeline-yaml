package io.jenkins.plugins.pipeline.yaml.converter;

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
 * Phase 2 step 2.0 commit C2: AST-based forward parser.
 *
 * <p><b>Strategy:</b> hybrid AST-structural + source-text-leaves.
 * <ul>
 *   <li>Use {@link CompilationUnit} at {@link Phases#CONVERSION} to obtain a
 *       {@link ModuleNode} - reliably discovers block boundaries even when the
 *       source has inconsistent indentation (the failure mode the legacy parser
 *       cannot survive, see SKILL.md pitfall #78).</li>
 *   <li>For leaf statements (a {@code MethodCallExpression} with no trailing
 *       closure body), extract the original source line(s) verbatim using the
 *       AST node's {@code getLineNumber()} / {@code getLastLineNumber()} and
 *       store them as {@code String} children - matches the legacy IR contract
 *       exactly so downstream visitors ({@code convertPipelineBody},
 *       {@code convertStepChildren}, etc.) need zero changes.</li>
 *   <li>For nested blocks (a {@code MethodCallExpression} whose argument list
 *       ends with a {@link ClosureExpression}), recurse into the closure body
 *       and produce a child {@link GroovyToYamlConverter.Block}.</li>
 * </ul>
 *
 * <p><b>Out of scope for C2:</b>
 * <ul>
 *   <li>{@code script {}} body decomposition - downstream {@code RAW_GROOVY_BODY}
 *       registry routing handles it; the walker keeps the body as a single
 *       String child.</li>
 *   <li>Triple-quoted heredoc reconstitution inside step args - C2 captures the
 *       full source span so heredocs survive intact.</li>
 * </ul>
 *
 * <p><b>C3 addition:</b> {@link #parseScriptedNodeBlock(List)} adds top-level
 * {@code node('label') { ... }} detection for scripted-pipeline foundation
 * (consumed by step 2.14's reverse converter). Same hybrid AST+source-text
 * strategy; returns {@code null} when no top-level {@code node} is found.
 *
 * <p><b>Failure mode:</b> if Groovy compilation fails (unparseable source), the
 * walker throws so {@link GroovyToYamlConverter#convert(String)}'s outer
 * {@code sanitiseYamlOutput} post-pass can absorb the failure into a sentinel
 * pipeline. Legacy parser path was lossy-on-error (silently produced bad YAML);
 * AST path is fail-fast which is strictly better because the sentinel is the
 * user-visible signal that conversion needs help.
 */
final class AstGroovyWalker implements GroovyWalker {

    @Override
    public GroovyToYamlConverter.Block parsePipelineBlock(List<String> lines, int openLine) {
        String source = String.join("\n", lines);
        ModuleNode module = compile(source);

        MethodCallExpression pipelineCall = findTopLevelMethodCall(module, "pipeline");
        if (pipelineCall == null) {
            throw new IllegalStateException(
                    "AST walker could not find a top-level `pipeline` method call. "
                            + "If the source contains `pipeline { ... }` but this fails, the legacy "
                            + "parser may also misbehave - file as a parser bug.");
        }
        ClosureExpression body = lastClosureArg(pipelineCall);
        if (body == null) {
            throw new IllegalStateException(
                    "Top-level `pipeline` call has no closure body argument.");
        }
        return walkClosure("pipeline", body, lines);
    }

    /**
     * Phase 2 step 2.0 commit C3: top-level scripted {@code node('label') { ... }}
     * detection. Returns a {@link GroovyToYamlConverter.Block} whose header is the
     * full reconstructed {@code node(...)} call (e.g. {@code "node('linux')"},
     * {@code "node"}, {@code "node(label: 'x', customWorkspace: '/tmp')"}) and
     * whose children are the body statements (same shape as
     * {@link #parsePipelineBlock}).
     *
     * <p>Returns {@code null} (NOT throws) when no top-level {@code node} call
     * is found, so callers can fall back to other paths (sentinel, legacy)
     * without catching an exception. Compilation failure still throws via
     * {@link #compile(String)} - that's a hard error the caller's
     * {@code sanitiseYamlOutput} post-pass will absorb into a sentinel.
     *
     * <p><b>Foundation only.</b> This method produces the IR; downstream
     * scripted-emit visitors land in step 2.14. Until 2.14 ships, the IR
     * is consumed only by unit tests asserting structural correctness.
     */
    GroovyToYamlConverter.Block parseScriptedNodeBlock(List<String> lines) {
        String source = String.join("\n", lines);
        ModuleNode module = compile(source);

        MethodCallExpression nodeCall = findTopLevelMethodCall(module, "node");
        if (nodeCall == null) return null;

        ClosureExpression body = lastClosureArg(nodeCall);
        if (body == null) {
            // `node('x')` with no closure body is not a scripted entry point -
            // it's just a function call. Treat as not-found.
            return null;
        }
        String header = reconstructHeader(nodeCall, lines);
        return walkClosure(header, body, lines);
    }

    // -- AST compilation ---------------------------------------------------

    private static ModuleNode compile(String source) {
        CompilationUnit cu = new CompilationUnit();
        cu.addSource("input.groovy", source);
        try {
            cu.compile(Phases.CONVERSION);
        } catch (CompilationFailedException e) {
            throw new IllegalStateException("Groovy AST compilation failed: " + e.getMessage(), e);
        }
        // Groovy 2.4.21 does not expose CompilationUnit.getFirstSource(); navigate
        // via the CompileUnit -> List<ModuleNode> chain. Verified via javap on
        // groovy-all 2.4.21 (matches Jenkins 2.559's bundled Groovy).
        var modules = cu.getAST() == null ? null : cu.getAST().getModules();
        if (modules == null || modules.isEmpty()) {
            throw new IllegalStateException("CompilationUnit produced no ModuleNodes.");
        }
        return modules.get(0);
    }

    // -- AST navigation ----------------------------------------------------

    private static MethodCallExpression findTopLevelMethodCall(ModuleNode module, String methodName) {
        BlockStatement block = module.getStatementBlock();
        if (block == null) return null;
        for (Statement st : block.getStatements()) {
            MethodCallExpression mce = asMethodCall(st);
            if (mce != null && methodName.equals(getMethodName(mce))) {
                return mce;
            }
        }
        return null;
    }

    private static MethodCallExpression asMethodCall(Statement st) {
        if (!(st instanceof ExpressionStatement es)) return null;
        Expression expr = es.getExpression();
        return expr instanceof MethodCallExpression mce ? mce : null;
    }

    private static String getMethodName(MethodCallExpression mce) {
        // mce.getMethodAsString() returns null for dynamic calls; for our purposes
        // (declarative pipeline DSL) the method is always a constant string literal.
        return mce.getMethodAsString();
    }

    private static ClosureExpression lastClosureArg(MethodCallExpression mce) {
        Expression args = mce.getArguments();
        List<Expression> argList = flattenArgs(args);
        if (argList.isEmpty()) return null;
        Expression last = argList.get(argList.size() - 1);
        return last instanceof ClosureExpression ce ? ce : null;
    }

    private static List<Expression> flattenArgs(Expression args) {
        if (args instanceof ArgumentListExpression ale) return ale.getExpressions();
        if (args instanceof TupleExpression te) return te.getExpressions();
        return List.of();
    }

    // -- Closure body walker ------------------------------------------------

    /**
     * Walk a {@link ClosureExpression} body and produce a {@link GroovyToYamlConverter.Block}
     * whose {@code children} mirror the legacy IR shape: nested {@code Block}
     * for closure-bearing calls, {@code String} for leaf statements.
     */
    private GroovyToYamlConverter.Block walkClosure(String header, ClosureExpression closure, List<String> lines) {
        GroovyToYamlConverter.Block block = new GroovyToYamlConverter.Block(header);
        Statement code = closure.getCode();
        if (!(code instanceof BlockStatement bs)) {
            block.endLine = closure.getLastLineNumber();
            return block;
        }
        for (Statement st : bs.getStatements()) {
            walkStatement(st, block, lines);
        }
        block.endLine = closure.getLastLineNumber();
        return block;
    }

    private void walkStatement(Statement st, GroovyToYamlConverter.Block parent, List<String> lines) {
        MethodCallExpression mce = asMethodCall(st);
        if (mce != null) {
            ClosureExpression body = lastClosureArg(mce);
            if (body != null) {
                String header = reconstructHeader(mce, lines);
                parent.children.add(walkClosure(header, body, lines));
                return;
            }
        }
        // Leaf statement: extract source line(s) verbatim.
        String src = extractStatementSource(st, lines);
        if (!src.isBlank()) {
            parent.children.add(src);
        }
    }

    /**
     * Reconstruct the block header (everything before the opening `{` of the
     * trailing closure) from the original source. Matches what
     * {@code GroovyToYamlConverter.parseBlock} produces by stripping a trailing
     * `{` from the source line.
     *
     * <p>Examples: {@code "pipeline"}, {@code "stage('Build')"},
     * {@code "agent"}, {@code "withCredentials([string(...)])"}.
     */
    private String reconstructHeader(MethodCallExpression mce, List<String> lines) {
        ClosureExpression body = lastClosureArg(mce);
        if (body == null) return mce.getMethodAsString();

        int startLine = mce.getLineNumber();        // 1-based
        int endLine = body.getLineNumber();          // 1-based, line of '{'
        int startCol = mce.getColumnNumber();        // 1-based
        int endCol = body.getColumnNumber();         // 1-based, column of '{'

        if (startLine < 1 || endLine < 1) {
            return mce.getMethodAsString();
        }

        StringBuilder sb = new StringBuilder();
        for (int ln = startLine; ln <= endLine; ln++) {
            if (ln - 1 >= lines.size()) break;
            String line = lines.get(ln - 1);
            int from = (ln == startLine) ? Math.max(0, startCol - 1) : 0;
            int to = (ln == endLine) ? Math.min(line.length(), Math.max(0, endCol - 1)) : line.length();
            if (from > line.length()) from = line.length();
            if (to < from) to = from;
            sb.append(line, from, to);
            if (ln < endLine) sb.append('\n');
        }
        String header = sb.toString().trim();
        if (header.endsWith("{")) header = header.substring(0, header.length() - 1).trim();
        return header;
    }

    private String extractStatementSource(Statement st, List<String> lines) {
        int startLine = st.getLineNumber();
        int endLine = st.getLastLineNumber();
        if (startLine < 1) return "";
        if (endLine < startLine) endLine = startLine;
        if (startLine == endLine) {
            // Single-line statement: prefer column slicing when the AST gives us
            // valid column bounds. Without slicing, an inline-style nested call
            // such as `dir("p"){deleteDir()}` (entire wrapper + body on one
            // line) makes BOTH the parent `dir(...)` block AND its child
            // `deleteDir()` statement report the same lineNumber. A naive
            // `lines.get(startLine-1).trim()` then captures the WHOLE physical
            // line for the child too, producing duplicate `dir("p"){deleteDir()}`
            // text inside the Block's children. The downstream emitter writes
            // both a structured `dir:` step and a leaf `dir(...){...}` under
            // its `steps:` list, which fails reverse model coercion (cluster
            // 3, GAP-AST-INLINE-DIR-STEP). Same risk for `echo 'a'; echo 'b'`
            // semicolon-chained statements (GAP-AST-MULTI-STMT-PER-LINE).
            if (startLine - 1 >= lines.size()) return "";
            String line = lines.get(startLine - 1);
            int startCol = st.getColumnNumber();         // 1-based, inclusive
            int endCol = st.getLastColumnNumber();       // 1-based, exclusive
            if (startCol >= 1 && endCol > startCol && endCol - 1 <= line.length()) {
                String sliced = line.substring(startCol - 1, endCol - 1).trim();
                if (!sliced.isEmpty()) return sliced;
            }
            return line.trim();
        }
        // Multi-line statement (typical: triple-quoted heredoc inside `sh '''...'''`,
        // multi-line collection literal, multi-line method-chain). Per
        // GAP-AST-LEAF-INDENT-LOSS: trimming each line destroys indentation INSIDE
        // the heredoc, which is semantically meaningful (shell `set -e` indent in
        // sh, kubernetes pod yaml indent in podTemplate, etc.).
        //
        // Mirror the legacy parser's heredoc branch (`hasUnclosedTripleQuote`):
        // first line is trimmed, every continuation line is appended RAW (no
        // stripping). The downstream step emitters dedent uniformly when
        // converting to YAML `|` block scalars, so byte-identical output with
        // legacy is restored.
        StringBuilder sb = new StringBuilder();
        for (int ln = startLine; ln <= endLine; ln++) {
            if (ln - 1 >= lines.size()) break;
            if (sb.length() > 0) sb.append('\n');
            String raw = lines.get(ln - 1);
            sb.append(ln == startLine ? raw.trim() : raw);
        }
        // Pitfall #96 / GAP-AST-TRIPLE-QUOTE-CLOSE-LINE: Groovy 2.4.21's AST often
        // reports `getLastLineNumber()` as the line of the final body token of a
        // triple-quoted GString, NOT the line of the closing `'''`/`"""` delimiter
        // when that delimiter sits on its own physical line. Result: `sh '''\n
        // body\n  '''` is captured as `sh '''\n  body` (no closing delimiter), and
        // every downstream step matcher sees an unclosed heredoc and falls through
        // to the literal-text fallback. Mirror the legacy parser's
        // `hasUnclosedTripleQuote` continuation: extend the span line-by-line until
        // both flavours are balanced (or end of file).
        int extLine = endLine;
        while (extLine < lines.size()
                && io.jenkins.plugins.pipeline.yaml.converter.GroovyToYamlConverter
                        .hasUnclosedTripleQuote(sb.toString())) {
            extLine++;
            sb.append('\n').append(lines.get(extLine - 1));
        }
        return sb.toString();
    }
}
