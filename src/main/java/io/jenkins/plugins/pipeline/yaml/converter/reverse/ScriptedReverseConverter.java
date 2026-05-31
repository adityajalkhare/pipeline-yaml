package io.jenkins.plugins.pipeline.yaml.converter.reverse;

import io.jenkins.plugins.pipeline.yaml.converter.reverse.emitter.EmitterResolver;
import io.jenkins.plugins.pipeline.yaml.registry.StepRegistry;
import io.jenkins.plugins.pipeline.yaml.registry.StepRegistry.StepDescriptorEntry;
import org.codehaus.groovy.ast.ModuleNode;
import org.codehaus.groovy.ast.expr.*;
import org.codehaus.groovy.ast.stmt.*;
import org.jenkinsci.plugins.structs.describable.UninstantiatedDescribable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Converts Scripted Pipeline Groovy back to the plugin's YAML {@code scripted:} format.
 *
 * <p>Handles the deterministic output of {@link io.jenkins.plugins.pipeline.yaml.converter.forward.ScriptedForwardConverter}.
 * Recognises:
 * <ul>
 *   <li>{@code node('label') { ... }} / {@code node { ... }} - top-level node wrapper</li>
 *   <li>{@code stage('name') { steps... }} - individual stages</li>
 *   <li>{@code if (expr) { stage(...) { } }} - stages with when.expression</li>
 *   <li>{@code try { stages } catch (err) { failure } finally { always / success } }</li>
 *   <li>{@code parallel('branch': { steps }) } - parallel branches inside a stage</li>
 * </ul>
 *
 * <p>Steps inside stages are emitted as raw Groovy text (via {@code groovy:} escape hatch)
 * because reliable inverse mapping of arbitrary steps is complex. Typed step extraction
 * is handled for well-known shapes (sh, echo, etc.) by the declarative converter path.
 */
public final class ScriptedReverseConverter {

    private ScriptedReverseConverter() {}

    /**
     * Thread-local flag for the emitter-chain mode. Set at the start of
     * {@link #parse(String, boolean)} and read by {@link #extractSteps}.
     * Avoids threading the boolean through ~10 intermediate methods.
     */
    private static final ThreadLocal<Boolean> USE_EMITTER_CHAIN = ThreadLocal.withInitial(() -> Boolean.FALSE);

    // -- Step metadata for offline/test use (mirrors StepRegistry API) --------

    record StepMeta(String positionalArg, boolean takesBlock) {}

    private static final Map<String, StepMeta> KNOWN_STEPS = Map.ofEntries(
        Map.entry("sh",              new StepMeta("script", false)),
        Map.entry("bat",             new StepMeta("script", false)),
        Map.entry("powershell",      new StepMeta("script", false)),
        Map.entry("pwsh",            new StepMeta("script", false)),
        Map.entry("echo",            new StepMeta("message", false)),
        Map.entry("error",           new StepMeta("message", false)),
        Map.entry("checkout",        new StepMeta("scm", false)),
        Map.entry("sleep",           new StepMeta("time", false)),
        Map.entry("stash",           new StepMeta("name", false)),
        Map.entry("unstash",         new StepMeta("name", false)),
        Map.entry("cleanWs",         new StepMeta(null, false)),
        Map.entry("deleteDir",       new StepMeta(null, false)),
        Map.entry("readFile",        new StepMeta("file", false)),
        Map.entry("writeFile",       new StepMeta(null, false)),
        Map.entry("fileExists",      new StepMeta("file", false)),
        Map.entry("archiveArtifacts", new StepMeta("artifacts", false)),
        Map.entry("junit",           new StepMeta("testResults", false)),
        Map.entry("input",           new StepMeta("message", false)),
        Map.entry("mail",            new StepMeta(null, false)),
        Map.entry("build",           new StepMeta("job", false)),
        Map.entry("git",             new StepMeta("url", false)),
        Map.entry("copyArtifacts",   new StepMeta(null, false)),
        Map.entry("publishHTML",     new StepMeta(null, false)),
        // Block steps
        Map.entry("node",            new StepMeta("label", true)),
        Map.entry("dir",             new StepMeta("path", true)),
        Map.entry("timeout",         new StepMeta(null, true)),
        Map.entry("retry",           new StepMeta("count", true)),
        Map.entry("withEnv",         new StepMeta("overrides", true)),
        Map.entry("withCredentials", new StepMeta("bindings", true)),
        Map.entry("timestamps",      new StepMeta(null, true)),
        Map.entry("lock",            new StepMeta("resource", true)),
        Map.entry("sshagent",        new StepMeta("credentials", true)),
        Map.entry("catchError",      new StepMeta(null, true)),
        Map.entry("warnError",       new StepMeta("message", true)),
        Map.entry("ws",              new StepMeta("dir", true)),
        Map.entry("container",       new StepMeta("name", true)),
        Map.entry("ansiColor",       new StepMeta("colorMapName", true)),
        Map.entry("waitUntil",       new StepMeta(null, true))
    );

    /** Wrappers eligible to become top-level options when they surround all stages. */
    private static final Set<String> OPTION_WRAPPERS = Set.of(
        "timeout", "timestamps", "lock", "retry", "ansiColor", "wrap"
    );

    /**
     * Resolves step metadata: tries the live StepRegistry first (which has runtime-discovered
     * steps + seeded built-ins), falls back to KNOWN_STEPS for offline/test environments.
     */
    private static StepMeta resolveStepMeta(String name) {
        try {
            StepDescriptorEntry entry = StepRegistry.instance().get(name);
            if (entry != null) {
                return new StepMeta(entry.getPositionalArgName(), entry.takesBlock());
            }
        } catch (Exception ignored) {
            // Registry unavailable (outside Jenkins)
        }
        return KNOWN_STEPS.get(name);
    }

    /**
     * Parses {@code groovy} and returns a YAML string starting with {@code scripted:}.
     * Throws {@link IllegalArgumentException} when no {@code node} call is found.
     * Falls back to a line-based parser when AST compilation fails.
     */
    public static String parse(String groovy) {
        return parse(groovy, false);
    }

    /**
     * Parses {@code groovy} and returns a YAML string starting with {@code scripted:}.
     * When {@code useEmitterChain} is true, step extraction uses the
     * {@link EmitterResolver} (Phase 3 DescribableModel-based) path instead of
     * the hardcoded KNOWN_STEPS / StepRegistry path.
     *
     * @param groovy           scripted pipeline Groovy source
     * @param useEmitterChain  true to use AstArgExtractor + EmitterResolver for steps
     */
    public static String parse(String groovy, boolean useEmitterChain) {
        USE_EMITTER_CHAIN.set(useEmitterChain);
        try {
            return doParse(groovy);
        } finally {
            USE_EMITTER_CHAIN.remove();
        }
    }

    private static String doParse(String groovy) {
        ModuleNode module;
        try {
            module = GroovyAstUtils.compile(groovy);
        } catch (IllegalStateException e) {
            // AST compilation failed (e.g. unquoted strings with reserved keywords).
            // Fall back to a line-based regex parser that extracts structure without
            // requiring syntactically valid Groovy.
            return parseByLines(groovy);
        }

        // Keep original source lines for extracting step text
        String[] sourceLines = groovy.split("\n", -1);

        // Find top-level node() call
        BlockStatement topBlock = module.getStatementBlock();
        MethodCallExpression nodeCall = null;
        List<String> preambleLines = new ArrayList<>();
        if (topBlock != null) {
            for (Statement st : topBlock.getStatements()) {
                MethodCallExpression mce = GroovyAstUtils.asMethodCall(st);
                if (mce != null && "node".equals(mce.getMethodAsString())) {
                    nodeCall = mce;
                }
            }
        }
        if (nodeCall == null) {
            throw new IllegalArgumentException(
                    "No top-level node() call found. Only scripted pipelines starting with node() are supported.");
        }

        // Capture source lines before node() start (including function defs, comments,
        // @Library annotations which become methods/annotations in AST)
        int nodeStartLine = nodeCall.getLineNumber(); // 1-based
        if (nodeStartLine > 1) {
            StringBuilder preNode = new StringBuilder();
            for (int i = 0; i < nodeStartLine - 1; i++) {
                String line = sourceLines[i];
                if (!line.isBlank()) {
                    if (preNode.length() > 0) preNode.append("\n");
                    preNode.append(line);
                } else if (preNode.length() > 0) {
                    // Blank line separates blocks - flush current block
                    preambleLines.add(preNode.toString());
                    preNode.setLength(0);
                }
            }
            if (preNode.length() > 0) {
                preambleLines.add(preNode.toString());
            }
        }

        Map<String, Object> result = new LinkedHashMap<>();

        // Pre-node code (helper functions, @Library, etc.)
        if (!preambleLines.isEmpty()) {
            result.put("preamble", preambleLines);
        }

        Map<String, Object> scripted = new LinkedHashMap<>();
        result.put("scripted", scripted);

        // node label
        List<Expression> nodeArgs = GroovyAstUtils.flattenArgs(nodeCall.getArguments());
        String agentLabel = extractNodeLabel(nodeArgs);
        if (agentLabel != null && !agentLabel.equalsIgnoreCase("any") && !agentLabel.isEmpty()) {
            scripted.put("agent", agentLabel);
        }

        ClosureExpression nodeBody = GroovyAstUtils.lastClosureArg(nodeCall);
        if (nodeBody == null || !(nodeBody.getCode() instanceof BlockStatement nodeBlock)) {
            // No closure body - emit empty stages
            scripted.put("stages", new ArrayList<>());
            return toYaml(result);
        }

        // Parse the node body: may be try/catch/finally or plain statements
        List<Statement> stmts = nodeBlock.getStatements();
        List<Map<String, Object>> stages = new ArrayList<>();
        Map<String, Object> postMap = null;
        List<String> initLines = new ArrayList<>();
        List<Map<String, Object>> options = new ArrayList<>();

        // Peel top-level option wrappers (timeout, timestamps, etc.) before extracting stages
        List<Statement> innerStmts = peelOptions(stmts, options, sourceLines);

        if (innerStmts.size() == 1 && innerStmts.get(0) instanceof TryCatchStatement tryCatch) {
            BlockStatement tryBlock = getBlock(tryCatch.getTryStatement());
            stages = extractStagesAndInit(tryBlock != null ? tryBlock.getStatements() : List.of(), sourceLines, initLines, options);
            postMap = extractPost(tryCatch, sourceLines);
        } else {
            stages = extractStagesAndInit(innerStmts, sourceLines, initLines, options);
        }

        if (!options.isEmpty()) {
            scripted.put("options", options);
        }
        if (!initLines.isEmpty()) {
            scripted.put("init", initLines);
        }
        scripted.put("stages", stages);
        if (postMap != null && !postMap.isEmpty()) {
            scripted.put("post", postMap);
        }

        return toYaml(result);
    }

    // ---- Options peeling ---------------------------------------------------

    /**
     * Peels off nested wrapper calls that surround ALL subsequent content,
     * collecting them as top-level options. Only wrappers in OPTION_WRAPPERS qualify.
     * Returns the innermost statement list after all options have been peeled.
     */
    private static List<Statement> peelOptions(List<Statement> stmts,
                                                List<Map<String, Object>> options,
                                                String[] sourceLines) {
        List<Statement> inner = stmts;
        while (inner.size() == 1) {
            MethodCallExpression mce = GroovyAstUtils.asMethodCall(inner.get(0));
            if (mce == null) break;
            String name = mce.getMethodAsString();
            if (!OPTION_WRAPPERS.contains(name)) break;
            ClosureExpression body = GroovyAstUtils.lastClosureArg(mce);
            if (body == null || !(body.getCode() instanceof BlockStatement block)) break;
            // Capture option with its args
            options.add(optionToMap(mce));
            inner = block.getStatements();
        }
        return inner;
    }

    /**
     * Converts a wrapper MethodCallExpression to a single-key option map.
     * E.g., timeout(time: 30, unit: 'MINUTES') → {timeout: {time: 30, unit: MINUTES}}
     *       timestamps { } → {timestamps: true}
     *       retry(3) → {retry: 3}
     */
    private static Map<String, Object> optionToMap(MethodCallExpression mce) {
        String name = mce.getMethodAsString();
        Map<String, Object> option = new LinkedHashMap<>();
        List<Expression> args = GroovyAstUtils.flattenArgs(mce.getArguments());
        // Remove trailing closure
        List<Expression> nonClosure = args.stream()
                .filter(a -> !(a instanceof ClosureExpression)).toList();

        if (nonClosure.isEmpty()) {
            // No-arg wrapper: timestamps → {timestamps: true}
            option.put(name, true);
        } else if (nonClosure.size() == 1 && isNamedArgs(nonClosure.get(0))) {
            // Named args: timeout(time: 30, unit: 'MINUTES')
            Map<String, Object> argsMap = extractNamedArgs(nonClosure.get(0));
            option.put(name, argsMap);
        } else if (nonClosure.size() == 1) {
            // Positional: retry(3)
            Object val = extractLiteralValue(nonClosure.get(0));
            option.put(name, val != null ? val : nonClosure.get(0).getText());
        } else {
            // Multiple args - unlikely for options but capture as text
            option.put(name, nonClosure.stream().map(Expression::getText).toList());
        }
        return option;
    }

    // ---- Stage extraction --------------------------------------------------

    // ---- Stage extraction --------------------------------------------------

    /**
     * Checks whether a method name is a known block step that may wrap stages.
     * Uses resolveStepMeta (registry + KNOWN_STEPS fallback) for auto-detection.
     */
    private static boolean isWrapperMethod(String name) {
        if (name == null) return false;
        if ("script".equals(name) || "wrap".equals(name)) return true;
        StepMeta meta = resolveStepMeta(name);
        return meta != null && meta.takesBlock();
    }

    private static List<Map<String, Object>> extractStagesAndInit(List<Statement> stmts, String[] sourceLines, List<String> initLines) {
        return extractStagesAndInit(stmts, sourceLines, initLines, null);
    }

    private static List<Map<String, Object>> extractStagesAndInit(List<Statement> stmts, String[] sourceLines,
                                                                    List<String> initLines,
                                                                    List<Map<String, Object>> options) {
        List<Map<String, Object>> stages = new ArrayList<>();

        // When options list is provided, attempt a second option-peel pass after
        // separating leading init statements. This handles the common pattern:
        //   init-statement
        //   timeout(...) { stage(...) { } }
        // where peelOptions at the top level failed because stmts.size() > 1.
        if (options != null) {
            // Split leading init from the rest
            List<Statement> remaining = new ArrayList<>(stmts);
            while (!remaining.isEmpty()) {
                Statement first = remaining.get(0);
                if (tryExtractStage(first, sourceLines) != null) break;
                MethodCallExpression mce = GroovyAstUtils.asMethodCall(first);
                if (mce != null && isWrapperMethod(mce.getMethodAsString())) break;
                if (first instanceof TryCatchStatement) break;
                // It's an init statement
                String src = statementToSource(first, sourceLines);
                if (src != null && !src.isBlank()) initLines.add(src);
                remaining.remove(0);
            }
            // Try peeling options from the non-init remainder
            List<Statement> afterPeel = peelOptions(remaining, options, sourceLines);
            collectStagesAndInit(afterPeel, stages, sourceLines, initLines);
        } else {
            collectStagesAndInit(stmts, stages, sourceLines, initLines);
        }
        return stages;
    }

    /**
     * Recursively collects stages from a list of statements, descending into
     * wrapper method calls (timeout, withCredentials, dir, etc.) that contain
     * stages in their closure body. Non-stage statements are captured into initLines.
     */
    private static void collectStagesAndInit(List<Statement> stmts, List<Map<String, Object>> stages,
                                              String[] sourceLines, List<String> initLines) {
        for (Statement stmt : stmts) {
            Map<String, Object> stage = tryExtractStage(stmt, sourceLines);
            if (stage != null) {
                stages.add(stage);
                continue;
            }
            // Try descending into wrapper method calls
            MethodCallExpression mce = GroovyAstUtils.asMethodCall(stmt);
            if (mce != null && isWrapperMethod(mce.getMethodAsString())) {
                ClosureExpression body = GroovyAstUtils.lastClosureArg(mce);
                if (body != null) {
                    BlockStatement block = getBlock(body.getCode());
                    if (block != null) {
                        collectStagesAndInit(block.getStatements(), stages, sourceLines, initLines);
                    }
                }
                continue;
            }
            // Descend into try/catch/finally blocks
            if (stmt instanceof TryCatchStatement tryCatch) {
                BlockStatement tryBlock = getBlock(tryCatch.getTryStatement());
                if (tryBlock != null) {
                    collectStagesAndInit(tryBlock.getStatements(), stages, sourceLines, initLines);
                }
                continue;
            }
            // Non-stage statement → capture as init code
            String src = statementToSource(stmt, sourceLines);
            if (src != null && !src.isBlank()) {
                initLines.add(src);
            }
        }
    }

    /**
     * Tries to extract a stage from a statement. Handles:
     * - {@code stage('name') { ... }}
     * - {@code if (expr) { stage('name') { ... } }}
     * - {@code if (expr) { node('l') { stage('name') { ... } } }}
     */
    private static Map<String, Object> tryExtractStage(Statement stmt, String[] sourceLines) {
        // Direct stage() call
        MethodCallExpression mce = GroovyAstUtils.asMethodCall(stmt);
        if (mce != null && "stage".equals(mce.getMethodAsString())) {
            return extractStageMce(mce, null, null, sourceLines);
        }

        // if (expr) { stage(...) { } }
        if (stmt instanceof IfStatement ifStmt) {
            String whenExpr = expressionToSource(ifStmt.getBooleanExpression().getExpression());
            BlockStatement ifBody = getBlock(ifStmt.getIfBlock());
            if (ifBody != null) {
                for (Statement inner : ifBody.getStatements()) {
                    MethodCallExpression innerMce = GroovyAstUtils.asMethodCall(inner);
                    if (innerMce != null && "stage".equals(innerMce.getMethodAsString())) {
                        return extractStageMce(innerMce, whenExpr, null, sourceLines);
                    }
                    // node('label') { stage(...) { } } inside if
                    if (innerMce != null && "node".equals(innerMce.getMethodAsString())) {
                        List<Expression> nodeArgs = GroovyAstUtils.flattenArgs(innerMce.getArguments());
                        String nodeLabel = extractNodeLabel(nodeArgs);
                        ClosureExpression nodeClosure = GroovyAstUtils.lastClosureArg(innerMce);
                        if (nodeClosure != null) {
                            BlockStatement nodeBlock = getBlock(nodeClosure.getCode());
                            if (nodeBlock != null) {
                                for (Statement ns : nodeBlock.getStatements()) {
                                    MethodCallExpression nsMce = GroovyAstUtils.asMethodCall(ns);
                                    if (nsMce != null && "stage".equals(nsMce.getMethodAsString())) {
                                        return extractStageMce(nsMce, whenExpr, nodeLabel, sourceLines);
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        return null;
    }

    private static Map<String, Object> extractStageMce(MethodCallExpression mce,
                                                        String whenExpression,
                                                        String stageAgent,
                                                        String[] sourceLines) {
        Map<String, Object> stage = new LinkedHashMap<>();

        List<Expression> args = GroovyAstUtils.flattenArgs(mce.getArguments());
        String stageName = extractStringLiteral(args.isEmpty() ? null : args.get(0));
        stage.put("stage", stageName != null ? stageName : "(unnamed)");

        if (whenExpression != null) {
            Map<String, Object> when = new LinkedHashMap<>();
            when.put("expression", whenExpression);
            stage.put("when", when);
        }

        if (stageAgent != null && !stageAgent.isEmpty()) {
            stage.put("agent", stageAgent);
        }

        ClosureExpression body = GroovyAstUtils.lastClosureArg(mce);
        if (body != null) {
            BlockStatement block = getBlock(body.getCode());
            if (block != null) {
                // Check if first statement is a parallel() call
                List<Statement> stmts = block.getStatements();
                if (stmts.size() == 1) {
                    MethodCallExpression innerMce = GroovyAstUtils.asMethodCall(stmts.get(0));
                    if (innerMce != null && "parallel".equals(innerMce.getMethodAsString())) {
                        Map<String, Object> parallel = extractParallel(innerMce, sourceLines);
                        if (!parallel.isEmpty()) {
                            stage.put("parallel", parallel);
                            return stage;
                        }
                    }
                }
                // Extract steps (typed where possible, groovy: fallback)
                List<Map<String, Object>> steps = extractSteps(block.getStatements(), sourceLines);
                if (!steps.isEmpty()) {
                    stage.put("steps", steps);
                }
            }
        }

        return stage;
    }

    // ---- Parallel extraction -----------------------------------------------

    private static Map<String, Object> extractParallel(MethodCallExpression parallelCall, String[] sourceLines) {
        Map<String, Object> parallel = new LinkedHashMap<>();
        Expression args = parallelCall.getArguments();
        List<Expression> argList = GroovyAstUtils.flattenArgs(args);
        for (Expression arg : argList) {
            // Both MapExpression and NamedArgumentListExpression (which extends MapExpression)
            // carry MapEntryExpression entries representing branch-name: closure pairs
            if (arg instanceof MapExpression mapExpr) {
                for (MapEntryExpression entry : mapExpr.getMapEntryExpressions()) {
                    String branchName = extractStringLiteral(entry.getKeyExpression());
                    if (branchName == null) branchName = expressionToSource(entry.getKeyExpression());
                    if (entry.getValueExpression() instanceof ClosureExpression closure) {
                        BlockStatement block = getBlock(closure.getCode());
                        List<Map<String, Object>> steps = block != null
                                ? extractSteps(block.getStatements(), sourceLines)
                                : new ArrayList<>();
                        parallel.put(branchName, steps);
                    }
                }
            }
        }
        return parallel;
    }

    // ---- Post extraction ---------------------------------------------------

    private static Map<String, Object> extractPost(TryCatchStatement tryCatch, String[] sourceLines) {
        Map<String, Object> post = new LinkedHashMap<>();

        // catch (err) { failure steps; throw err }
        if (tryCatch.getCatchStatements() != null && !tryCatch.getCatchStatements().isEmpty()) {
            CatchStatement catchSt = tryCatch.getCatchStatements().get(0);
            BlockStatement catchBlock = getBlock(catchSt.getCode());
            if (catchBlock != null) {
                // Collect all statements except the final `throw err`
                List<Statement> catchStmts = new ArrayList<>(catchBlock.getStatements());
                // Remove last statement if it's a throw
                if (!catchStmts.isEmpty()
                        && catchStmts.get(catchStmts.size() - 1) instanceof ThrowStatement) {
                    catchStmts = catchStmts.subList(0, catchStmts.size() - 1);
                }
                List<Map<String, Object>> failureSteps = extractSteps(catchStmts, sourceLines);
                if (!failureSteps.isEmpty()) post.put("failure", failureSteps);
            }
        }

        // finally { always / success / unstable }
        Statement finallySt = tryCatch.getFinallyStatement();
        if (finallySt != null) {
            BlockStatement finallyBlock = getBlock(finallySt);
            if (finallyBlock != null) {
                List<Statement> finallyStmts = new ArrayList<>(finallyBlock.getStatements());
                List<Statement> alwaysStmts = new ArrayList<>();
                for (Statement st : finallyStmts) {
                    // if (currentBuild.result == null || ...) { success } detected by heuristic
                    if (st instanceof IfStatement ifSt) {
                        String cond = expressionToSource(ifSt.getBooleanExpression().getExpression());
                        BlockStatement ifBlock = getBlock(ifSt.getIfBlock());
                        List<Map<String, Object>> ifSteps = ifBlock != null
                                ? extractSteps(ifBlock.getStatements(), sourceLines)
                                : new ArrayList<>();
                        if (!ifSteps.isEmpty()) {
                            if (cond.contains("'UNSTABLE'")) {
                                post.put("unstable", ifSteps);
                            } else {
                                post.put("success", ifSteps);
                            }
                        }
                    } else {
                        alwaysStmts.add(st);
                    }
                }
                List<Map<String, Object>> alwaysSteps = extractSteps(alwaysStmts, sourceLines);
                if (!alwaysSteps.isEmpty()) post.put("always", alwaysSteps);
            }
        }

        return post;
    }

    // ---- Step extraction ---------------------------------------------------

    /**
     * Converts a list of statements to YAML step entries. Tries typed extraction
     * first (sh, echo, archiveArtifacts, block steps, etc.), falling back to
     * {@code groovy:} for unrecognized patterns.
     * Reads the emitter-chain flag from {@link #USE_EMITTER_CHAIN}.
     */
    private static List<Map<String, Object>> extractSteps(List<Statement> stmts, String[] sourceLines) {
        return extractSteps(stmts, sourceLines, USE_EMITTER_CHAIN.get());
    }

    /**
     * Converts a list of statements to YAML step entries.
     * When {@code useEmitterChain} is true, uses {@link AstArgExtractor} +
     * {@link EmitterResolver} for step extraction (DescribableModel-based).
     * Otherwise uses the legacy KNOWN_STEPS / StepRegistry path.
     */
    private static List<Map<String, Object>> extractSteps(List<Statement> stmts, String[] sourceLines,
                                                           boolean useEmitterChain) {
        List<Map<String, Object>> steps = new ArrayList<>();
        if (stmts == null || stmts.isEmpty()) return steps;
        for (Statement st : stmts) {
            Map<String, Object> typed = tryTypedStep(st, sourceLines, useEmitterChain);
            if (typed != null) {
                steps.add(typed);
            } else {
                String src = statementToSource(st, sourceLines);
                if (src != null && !src.isBlank()) {
                    Map<String, Object> step = new LinkedHashMap<>();
                    step.put("groovy", src);
                    steps.add(step);
                }
            }
        }
        return steps;
    }

    /**
     * Attempts to extract a typed YAML step from a statement.
     * Returns a single-key map ({name: value}) on success, null on failure.
     */
    private static Map<String, Object> tryTypedStep(Statement st, String[] sourceLines,
                                                     boolean useEmitterChain) {
        MethodCallExpression mce = GroovyAstUtils.asMethodCall(st);
        if (mce == null) return null;

        String name = mce.getMethodAsString();
        if (name == null) return null;

        // Method calls on an object (e.g. currentBuild.result) are not steps
        if (!(mce.getObjectExpression() instanceof VariableExpression ve
                && "this".equals(ve.getName()))) {
            return null;
        }

        // Phase 3 path: AstArgExtractor → EmitterResolver
        if (useEmitterChain) {
            UninstantiatedDescribable ud = AstArgExtractor.extractAsUD(mce);
            if (ud == null) return null; // falls to groovy: escape hatch

            // Extract body steps from trailing closure (if any)
            ClosureExpression closure = GroovyAstUtils.lastClosureArg(mce);
            List<Object> bodySteps = null;
            if (closure != null) {
                BlockStatement block = getBlock(closure.getCode());
                if (block != null) {
                    bodySteps = new ArrayList<>(extractSteps(block.getStatements(), sourceLines, true));
                }
            }

            Object result = EmitterResolver.emitStep(ud, bodySteps);
            if (result == null) return null;
            return singleKeyMap(ud.getSymbol(), result);
        }

        // Legacy path: KNOWN_STEPS + buildStepYaml
        StepMeta meta = resolveStepMeta(name);

        List<Expression> args = GroovyAstUtils.flattenArgs(mce.getArguments());
        List<Expression> nonClosure = args.stream()
                .filter(a -> !(a instanceof ClosureExpression)).toList();
        ClosureExpression closure = args.stream()
                .filter(a -> a instanceof ClosureExpression)
                .map(a -> (ClosureExpression) a).findFirst().orElse(null);

        // Non-block step with unexpected closure - fall back to groovy:
        if (closure != null && meta != null && !meta.takesBlock()) return null;

        // Unified dispatch: uses positional key from metadata when available,
        // falls back to "value" for unknown steps.
        String positionalKey = meta != null ? meta.positionalArg() : null;
        return buildStepYaml(name, positionalKey, nonClosure, closure, sourceLines);
    }

    /**
     * Unified step-to-YAML builder. Handles all step shapes (leaf, block, named-args)
     * using the positional key name from metadata when available, or "value" as fallback.
     * This single method replaces the previously separate tryBlockStep/tryInferredStep.
     *
     * @param name         step function name
     * @param positionalKey named key for the sole positional arg (from registry), or null
     * @param nonClosure   arguments excluding any trailing closure
     * @param closure      trailing closure (block body), or null for leaf steps
     * @param sourceLines  original source for recursive step extraction
     * @return single-key map {name: value} or null when shape can't be safely extracted
     */
    private static Map<String, Object> buildStepYaml(String name, String positionalKey,
                                                      List<Expression> nonClosure,
                                                      ClosureExpression closure,
                                                      String[] sourceLines) {
        // --- Leaf step (no closure) ---
        if (closure == null) {
            if (nonClosure.isEmpty()) {
                return singleKeyMap(name, true);
            }
            if (nonClosure.size() == 1 && !isNamedArgs(nonClosure.get(0))) {
                Object val = extractLiteralValue(nonClosure.get(0));
                if (val != null) return singleKeyMap(name, val);
                return null;
            }
            if (nonClosure.size() == 1 && isNamedArgs(nonClosure.get(0))) {
                Map<String, Object> argsMap = extractNamedArgs(nonClosure.get(0));
                if (argsMap == null || argsMap.isEmpty()) return null;
                return collapsePositional(name, positionalKey, argsMap);
            }
            // Multiple args - try gathering as named
            Map<String, Object> gathered = gatherNamedArgs(nonClosure);
            if (gathered != null) return collapsePositional(name, positionalKey, gathered);
            return null;
        }

        // --- Block step (has closure) ---
        BlockStatement block = getBlock(closure.getCode());
        List<Map<String, Object>> innerSteps = block != null
                ? extractSteps(block.getStatements(), sourceLines)
                : new ArrayList<>();

        if (nonClosure.isEmpty()) {
            if (innerSteps.isEmpty()) return singleKeyMap(name, true);
            Map<String, Object> value = new LinkedHashMap<>();
            value.put("steps", innerSteps);
            return singleKeyMap(name, value);
        }
        if (nonClosure.size() == 1 && !isNamedArgs(nonClosure.get(0))) {
            Object arg = extractLiteralValue(nonClosure.get(0));
            if (arg == null) return null;
            Map<String, Object> value = new LinkedHashMap<>();
            value.put(positionalKey != null ? positionalKey : "value", arg);
            if (!innerSteps.isEmpty()) value.put("steps", innerSteps);
            return singleKeyMap(name, value);
        }
        if (nonClosure.size() == 1 && isNamedArgs(nonClosure.get(0))) {
            Map<String, Object> argsMap = extractNamedArgs(nonClosure.get(0));
            if (argsMap == null) return null;
            Map<String, Object> value = new LinkedHashMap<>(argsMap);
            if (!innerSteps.isEmpty()) value.put("steps", innerSteps);
            return singleKeyMap(name, value);
        }
        // Multiple args with closure - try gathering as named
        Map<String, Object> gathered = gatherNamedArgs(nonClosure);
        if (gathered != null) {
            Map<String, Object> value = new LinkedHashMap<>(gathered);
            if (!innerSteps.isEmpty()) value.put("steps", innerSteps);
            return singleKeyMap(name, value);
        }
        return null;
    }

    /**
     * Attempts to gather all expressions as named arguments. Returns null if any
     * expression is not a named-arg form (mixed positional/named).
     */
    private static Map<String, Object> gatherNamedArgs(List<Expression> args) {
        Map<String, Object> gathered = new LinkedHashMap<>();
        for (Expression arg : args) {
            if (isNamedArgs(arg)) {
                Map<String, Object> m = extractNamedArgs(arg);
                if (m != null) gathered.putAll(m);
            } else {
                return null;
            }
        }
        return gathered.isEmpty() ? null : gathered;
    }

    /**
     * If the args map has a single entry matching the positional key, collapse to scalar.
     * Otherwise emit as map. This handles: {@code sh(script: 'cmd')} → {@code {sh: cmd}}.
     */
    private static Map<String, Object> collapsePositional(String name, String positionalKey,
                                                           Map<String, Object> argsMap) {
        if (positionalKey != null && argsMap.size() == 1 && argsMap.containsKey(positionalKey)) {
            return singleKeyMap(name, argsMap.get(positionalKey));
        }
        return singleKeyMap(name, argsMap);
    }

    private static Map<String, Object> singleKeyMap(String key, Object value) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put(key, value);
        return map;
    }

    /** Returns true when the expression carries named arguments (key: value pairs). */
    private static boolean isNamedArgs(Expression expr) {
        return expr instanceof NamedArgumentListExpression
                || (expr instanceof TupleExpression te
                    && !te.getExpressions().isEmpty()
                    && te.getExpression(0) instanceof NamedArgumentListExpression)
                || (expr instanceof MapExpression);
    }

    /**
     * Extracts named arguments from a NamedArgumentListExpression or MapExpression.
     * Returns null when any value contains complex expressions that can't be safely
     * round-tripped (causing the caller to fall back to groovy: raw source).
     */
    private static Map<String, Object> extractNamedArgs(Expression expr) {
        List<MapEntryExpression> entries = null;
        if (expr instanceof NamedArgumentListExpression nale) {
            entries = nale.getMapEntryExpressions();
        } else if (expr instanceof TupleExpression te
                && !te.getExpressions().isEmpty()
                && te.getExpression(0) instanceof NamedArgumentListExpression nale) {
            entries = nale.getMapEntryExpressions();
        } else if (expr instanceof MapExpression me) {
            entries = me.getMapEntryExpressions();
        }
        if (entries == null || entries.isEmpty()) return null;

        Map<String, Object> result = new LinkedHashMap<>();
        for (MapEntryExpression entry : entries) {
            String key = extractStringLiteral(entry.getKeyExpression());
            if (key == null) key = entry.getKeyExpression().getText();
            Object val = extractLiteralValue(entry.getValueExpression());
            if (val == null) return null; // Complex expression - can't safely round-trip
            result.put(key, val);
        }
        return result;
    }

    /**
     * Extracts a literal value from an expression. Returns null for complex expressions.
     * Supports: String, Integer, Long, Boolean, bare identifiers (PropertyAccessExpression like `scm`).
     */
    private static Object extractLiteralValue(Expression expr) {
        if (expr == null) return null;
        if (expr instanceof ConstantExpression ce) {
            Object val = ce.getValue();
            if (val instanceof String || val instanceof Integer || val instanceof Long
                    || val instanceof Boolean || val instanceof Double) {
                return val;
            }
            return val != null ? val.toString() : null;
        }
        if (expr instanceof GStringExpression gse) {
            // Only extract simple GStrings (variable/property interpolations).
            // Complex ones with method calls, indexing, or closures lose quoting
            // and formatting through .getText() and won't round-trip safely.
            for (Expression val : gse.getValues()) {
                if (!(val instanceof VariableExpression)
                        && !(val instanceof PropertyExpression)) {
                    return null; // Contains method calls, indexing, etc.
                }
            }
            return gse.getText();
        }
        // Bare variable/property: `scm`, `true`, `false`
        if (expr instanceof VariableExpression ve) {
            String name = ve.getName();
            if ("true".equals(name)) return true;
            if ("false".equals(name)) return false;
            // Well-known bare identifiers (handled by registry bareIdentifierValues) stay as-is.
            if ("scm".equals(name) || "this".equals(name)) return name;
            // Other variable references are wrapped in ${...} so the forward converter
            // can emit them as unquoted Groovy identifiers rather than string literals.
            return "${" + name + "}";
        }
        if (expr instanceof PropertyExpression pe) {
            return "${" + pe.getText() + "}";
        }
        // List literal: [a, b, c]
        if (expr instanceof ListExpression le) {
            List<Object> items = new ArrayList<>();
            for (Expression item : le.getExpressions()) {
                Object val = extractLiteralValue(item);
                if (val == null) return null; // Can't extract all items
                items.add(val);
            }
            return items;
        }
        return null;
    }

    // ---- AST helpers -------------------------------------------------------

    private static BlockStatement getBlock(Statement st) {
        if (st instanceof BlockStatement bs) return bs;
        if (st instanceof ExpressionStatement) return null;
        return null;
    }

    private static String extractNodeLabel(List<Expression> args) {
        if (args.isEmpty()) return null;
        // Skip trailing closure
        List<Expression> nonClosure = args.stream()
                .filter(a -> !(a instanceof ClosureExpression))
                .toList();
        if (nonClosure.isEmpty()) return null;
        return extractStringLiteral(nonClosure.get(0));
    }

    private static String extractStringLiteral(Expression expr) {
        if (expr == null) return null;
        if (expr instanceof ConstantExpression ce && ce.getValue() instanceof String s) return s;
        if (expr instanceof GStringExpression gse) return gse.getText();
        return null;
    }

    private static String expressionToSource(Expression expr) {
        if (expr == null) return "";
        // For BinaryExpression and other compound expressions, reconstruct source.
        // The Groovy AST does not preserve original source text, so we reconstruct
        // a reasonable representation.
        return expr.getText();
    }

    private static String statementToSource(Statement st, String[] sourceLines) {
        if (st == null) return null;
        // Try to extract from original source lines using AST line numbers
        int startLine = st.getLineNumber();   // 1-based
        int endLine = st.getLastLineNumber();  // 1-based
        if (sourceLines != null && startLine > 0 && endLine > 0 && startLine <= sourceLines.length) {
            endLine = Math.min(endLine, sourceLines.length);
            StringBuilder sb = new StringBuilder();
            for (int i = startLine - 1; i < endLine; i++) {
                if (sb.length() > 0) sb.append("\n");
                sb.append(sourceLines[i]);
            }
            return stripIndent(sb.toString());
        }
        // Fallback to AST-based extraction
        if (st instanceof ExpressionStatement es) {
            return expressionToSource(es.getExpression());
        }
        if (st instanceof ReturnStatement rs) {
            return "return " + expressionToSource(rs.getExpression());
        }
        return st.getText();
    }

    /**
     * Strips common leading whitespace from a multi-line string.
     */
    private static String stripIndent(String text) {
        String[] lines = text.split("\n", -1);
        // Find minimum indent (ignoring blank lines)
        int minIndent = Integer.MAX_VALUE;
        for (String line : lines) {
            if (line.isBlank()) continue;
            int indent = 0;
            while (indent < line.length() && line.charAt(indent) == ' ') indent++;
            minIndent = Math.min(minIndent, indent);
        }
        if (minIndent == 0 || minIndent == Integer.MAX_VALUE) return text;
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < lines.length; i++) {
            if (i > 0) sb.append("\n");
            if (lines[i].length() > minIndent) {
                sb.append(lines[i].substring(minIndent));
            } else {
                sb.append(lines[i].stripLeading());
            }
        }
        return sb.toString();
    }

    // ---- YAML emission -----------------------------------------------------

    /**
     * Emits the model map as indented YAML text. This is a minimal YAML emitter
     * sufficient for the scripted model - not a general-purpose serializer.
     */
    @SuppressWarnings("unchecked")
    static String toYaml(Map<String, Object> root) {
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, Object> entry : root.entrySet()) {
            appendYamlEntry(sb, entry.getKey(), entry.getValue(), 0);
        }
        return sb.toString();
    }

    @SuppressWarnings("unchecked")
    private static void appendYamlEntry(StringBuilder sb, String key, Object value, int indent) {
        String pad = "  ".repeat(indent);
        if (value instanceof Map<?, ?> map) {
            sb.append(pad).append(key).append(":\n");
            for (Map.Entry<?, ?> e : map.entrySet()) {
                appendYamlEntry(sb, e.getKey().toString(), e.getValue(), indent + 1);
            }
        } else if (value instanceof List<?> list) {
            if (list.isEmpty()) {
                sb.append(pad).append(key).append(": []\n");
                return;
            }
            sb.append(pad).append(key).append(":\n");
            for (Object item : list) {
                if (item instanceof Map<?, ?> itemMap) {
                    boolean first = true;
                    for (Map.Entry<?, ?> e : ((Map<String, Object>) itemMap).entrySet()) {
                        if (first) {
                            appendYamlListEntry(sb, e.getKey().toString(), e.getValue(), indent + 1, true);
                            first = false;
                        } else {
                            appendYamlEntry(sb, e.getKey().toString(), e.getValue(), indent + 2);
                        }
                    }
                } else {
                    sb.append(pad).append("  - ").append(yamlScalar(item, indent + 2)).append("\n");
                }
            }
        } else if (value instanceof Integer i) {
            sb.append(pad).append(key).append(": ").append(i).append("\n");
        } else if (value instanceof Boolean b) {
            sb.append(pad).append(key).append(": ").append(b).append("\n");
        } else if (value instanceof Long l) {
            sb.append(pad).append(key).append(": ").append(l).append("\n");
        } else {
            sb.append(pad).append(key).append(": ").append(yamlScalar(value, indent + 1)).append("\n");
        }
    }

    private static void appendYamlListEntry(StringBuilder sb, String key, Object value, int indent, boolean listItem) {
        String pad = "  ".repeat(indent);
        String prefix = listItem ? "- " : "  ";
        if (value instanceof Map<?, ?> map) {
            sb.append(pad).append(prefix).append(key).append(":\n");
            for (Map.Entry<?, ?> e : map.entrySet()) {
                appendYamlEntry(sb, e.getKey().toString(), e.getValue(), indent + 2);
            }
        } else if (value instanceof List<?> list) {
            if (list.isEmpty()) {
                sb.append(pad).append(prefix).append(key).append(": []\n");
                return;
            }
            sb.append(pad).append(prefix).append(key).append(":\n");
            for (Object item : list) {
                if (item instanceof Map<?, ?> itemMap) {
                    @SuppressWarnings("unchecked")
                    Map<String, Object> typedMap = (Map<String, Object>) itemMap;
                    boolean first = true;
                    for (Map.Entry<String, Object> e : typedMap.entrySet()) {
                        if (first) {
                            appendYamlListEntry(sb, e.getKey(), e.getValue(), indent + 1, true);
                            first = false;
                        } else {
                            appendYamlEntry(sb, e.getKey(), e.getValue(), indent + 2);
                        }
                    }
                } else {
                    sb.append("  ".repeat(indent + 1)).append("- ").append(yamlScalar(item, indent + 2)).append("\n");
                }
            }
        } else {
            sb.append(pad).append(prefix).append(key).append(": ").append(yamlScalar(value, indent + 2)).append("\n");
        }
    }

    private static String yamlScalar(Object value) {
        return yamlScalar(value, 2);
    }

    /**
     * Converts a value to a YAML scalar string. For multiline values, uses a block
     * scalar (|-) with content indented at the specified level.
     * @param contentIndent number of 2-space indentation levels for block scalar content
     */
    private static String yamlScalar(Object value, int contentIndent) {
        if (value == null) return "~";
        // Primitive types: emit unquoted
        if (value instanceof Boolean || value instanceof Integer
                || value instanceof Long || value instanceof Double) {
            return value.toString();
        }
        String s = value.toString();
        // Multi-line: use block scalar with proper indentation
        if (s.contains("\n")) {
            String contentPad = "  ".repeat(contentIndent);
            StringBuilder sb = new StringBuilder("|-\n");
            for (String line : s.split("\n", -1)) {
                if (line.isEmpty()) {
                    sb.append("\n");
                } else {
                    sb.append(contentPad).append(line).append("\n");
                }
            }
            // Remove trailing newline added by the loop
            if (sb.length() > 0 && sb.charAt(sb.length() - 1) == '\n') {
                sb.setLength(sb.length() - 1);
            }
            return sb.toString();
        }
        // Needs quoting: contains YAML special chars or looks like a number/bool
        if (needsQuoting(s)) {
            return "'" + s.replace("'", "''") + "'";
        }
        return s;
    }

    private static boolean needsQuoting(String s) {
        if (s.isEmpty()) return true;
        if (s.equals("true") || s.equals("false") || s.equals("null") || s.equals("~")) return true;
        if (s.matches("-?\\d+(\\.\\d+)?")) return true;
        // YAML special characters at start or in value
        char c0 = s.charAt(0);
        if (c0 == ':' || c0 == '&' || c0 == '*' || c0 == '@'
                || c0 == '!' || c0 == '|' || c0 == '>' || c0 == '`'
                || c0 == '#' || c0 == '{' || c0 == '}' || c0 == '['
                || c0 == ']' || c0 == ',' || c0 == '?' || c0 == '-'
                || c0 == '%') return true;
        if (s.contains(": ") || s.contains(" #")) return true;
        return false;
    }

    // ========================================================================
    // Line-based fallback parser (when Groovy AST compilation fails)
    // ========================================================================

    private static final java.util.regex.Pattern NODE_PAT =
            java.util.regex.Pattern.compile("^\\s*node\\s*\\(\\s*'([^']*)'\\s*\\)\\s*\\{");
    private static final java.util.regex.Pattern NODE_BARE_PAT =
            java.util.regex.Pattern.compile("^\\s*node\\s*\\{");
    private static final java.util.regex.Pattern STAGE_PAT =
            java.util.regex.Pattern.compile("^\\s*stage\\s*\\(\\s*'([^']*)'\\s*\\)\\s*\\{");
    private static final java.util.regex.Pattern IF_PAT =
            java.util.regex.Pattern.compile("^\\s*if\\s*\\((.+)\\)\\s*\\{");
    private static final java.util.regex.Pattern TRY_PAT =
            java.util.regex.Pattern.compile("^\\s*try\\s*\\{");
    private static final java.util.regex.Pattern CATCH_PAT =
            java.util.regex.Pattern.compile("^\\s*\\}\\s*catch\\s*\\(");
    private static final java.util.regex.Pattern FINALLY_PAT =
            java.util.regex.Pattern.compile("^\\s*\\}\\s*finally\\s*\\{");

    /**
     * Fallback parser that uses line-matching to extract scripted pipeline structure
     * when the Groovy source doesn't compile (e.g. unquoted reserved keywords in
     * step arguments).
     */
    private static String parseByLines(String groovy) {
        String[] lines = groovy.split("\n", -1);

        // Find node() opening
        String agent = null;
        int nodeStart = -1;
        for (int i = 0; i < lines.length; i++) {
            var m = NODE_PAT.matcher(lines[i]);
            if (m.find()) {
                agent = m.group(1);
                nodeStart = i;
                break;
            }
            if (NODE_BARE_PAT.matcher(lines[i]).find()) {
                nodeStart = i;
                break;
            }
        }
        if (nodeStart < 0) {
            throw new IllegalArgumentException(
                    "No top-level node() call found. Only scripted pipelines starting with node() are supported.");
        }

        Map<String, Object> result = new LinkedHashMap<>();
        Map<String, Object> scripted = new LinkedHashMap<>();
        result.put("scripted", scripted);

        if (agent != null && !agent.isEmpty() && !agent.equalsIgnoreCase("any")) {
            scripted.put("agent", agent);
        }

        // Collect lines inside the node block (skip node opening and find matching close)
        int bodyStart = nodeStart + 1;
        int bodyEnd = findMatchingBrace(lines, nodeStart);
        if (bodyEnd < 0) bodyEnd = lines.length - 1;

        // Check if body starts with try {
        boolean hasTry = false;
        int tryStart = -1;
        int catchStart = -1;
        int finallyStart = -1;
        int tryBodyEnd = -1;

        for (int i = bodyStart; i < bodyEnd; i++) {
            if (TRY_PAT.matcher(lines[i]).find()) {
                hasTry = true;
                tryStart = i;
                break;
            }
            // Skip blank lines
            if (!lines[i].trim().isEmpty()) break;
        }

        if (hasTry) {
            // Find catch/finally boundaries
            int braceDepth = 0;
            for (int i = tryStart; i <= bodyEnd; i++) {
                braceDepth += countChar(lines[i], '{') - countChar(lines[i], '}');
                if (CATCH_PAT.matcher(lines[i]).find() && catchStart < 0) {
                    catchStart = i;
                    if (tryBodyEnd < 0) tryBodyEnd = i;
                }
                if (FINALLY_PAT.matcher(lines[i]).find() && finallyStart < 0) {
                    finallyStart = i;
                    if (tryBodyEnd < 0) tryBodyEnd = i;
                }
            }
            if (tryBodyEnd < 0) tryBodyEnd = bodyEnd;
        }

        // Extract stages from the try body (or entire node body)
        int stagesStart = hasTry ? tryStart + 1 : bodyStart;
        int stagesEnd = hasTry ? tryBodyEnd : bodyEnd;

        List<Map<String, Object>> stages = extractStagesByLines(lines, stagesStart, stagesEnd);
        scripted.put("stages", stages);

        // Extract post from catch/finally
        if (hasTry) {
            Map<String, Object> post = new LinkedHashMap<>();
            if (catchStart >= 0) {
                int catchBodyStart = catchStart + 1;
                int catchBodyEnd = finallyStart >= 0 ? finallyStart : bodyEnd;
                List<String> failureLines = collectBodyLines(lines, catchBodyStart, catchBodyEnd);
                // Remove "throw err" line
                failureLines.removeIf(l -> l.trim().equals("throw err") || l.trim().startsWith("throw "));
                if (!failureLines.isEmpty()) {
                    List<Map<String, Object>> failureSteps = linesToGroovySteps(failureLines);
                    if (!failureSteps.isEmpty()) post.put("failure", failureSteps);
                }
            }
            if (finallyStart >= 0) {
                int finallyBodyStart = finallyStart + 1;
                List<String> alwaysLines = collectBodyLines(lines, finallyBodyStart, bodyEnd);
                if (!alwaysLines.isEmpty()) {
                    List<Map<String, Object>> alwaysSteps = linesToGroovySteps(alwaysLines);
                    if (!alwaysSteps.isEmpty()) post.put("always", alwaysSteps);
                }
            }
            if (!post.isEmpty()) scripted.put("post", post);
        }

        return toYaml(result);
    }

    private static List<Map<String, Object>> extractStagesByLines(String[] lines, int start, int end) {
        List<Map<String, Object>> stages = new ArrayList<>();
        for (int i = start; i < end; i++) {
            String line = lines[i];
            var stageMatcher = STAGE_PAT.matcher(line);
            var ifMatcher = IF_PAT.matcher(line);

            if (stageMatcher.find()) {
                String name = stageMatcher.group(1);
                int closeIdx = findMatchingBrace(lines, i);
                if (closeIdx < 0) closeIdx = end;
                Map<String, Object> stage = new LinkedHashMap<>();
                stage.put("stage", name);
                List<String> bodyLines = collectBodyLines(lines, i + 1, closeIdx);
                List<Map<String, Object>> steps = linesToGroovySteps(bodyLines);
                if (!steps.isEmpty()) stage.put("steps", steps);
                stages.add(stage);
                i = closeIdx;
            } else if (ifMatcher.find()) {
                String expr = ifMatcher.group(1).trim();
                int closeIdx = findMatchingBrace(lines, i);
                if (closeIdx < 0) closeIdx = end;
                // Look for stage inside the if block
                for (int j = i + 1; j < closeIdx; j++) {
                    var innerStage = STAGE_PAT.matcher(lines[j]);
                    if (innerStage.find()) {
                        String name = innerStage.group(1);
                        int innerClose = findMatchingBrace(lines, j);
                        if (innerClose < 0) innerClose = closeIdx;
                        Map<String, Object> stage = new LinkedHashMap<>();
                        stage.put("stage", name);
                        Map<String, Object> when = new LinkedHashMap<>();
                        when.put("expression", expr);
                        stage.put("when", when);
                        List<String> bodyLines = collectBodyLines(lines, j + 1, innerClose);
                        List<Map<String, Object>> steps = linesToGroovySteps(bodyLines);
                        if (!steps.isEmpty()) stage.put("steps", steps);
                        stages.add(stage);
                        j = innerClose;
                    }
                }
                i = closeIdx;
            }
        }
        return stages;
    }

    private static List<String> collectBodyLines(String[] lines, int start, int end) {
        List<String> result = new ArrayList<>();
        for (int i = start; i < end; i++) {
            String trimmed = lines[i].trim();
            if (!trimmed.isEmpty() && !trimmed.equals("}")) {
                result.add(trimmed);
            }
        }
        return result;
    }

    private static List<Map<String, Object>> linesToGroovySteps(List<String> bodyLines) {
        List<Map<String, Object>> steps = new ArrayList<>();
        for (String line : bodyLines) {
            if (line.isEmpty() || line.equals("}") || line.equals("{")) continue;
            Map<String, Object> step = new LinkedHashMap<>();
            step.put("groovy", line);
            steps.add(step);
        }
        return steps;
    }

    private static int findMatchingBrace(String[] lines, int openLine) {
        int depth = 0;
        for (int i = openLine; i < lines.length; i++) {
            depth += countChar(lines[i], '{') - countChar(lines[i], '}');
            if (depth == 0 && i > openLine) return i;
        }
        return -1;
    }

    private static int countChar(String s, char c) {
        int count = 0;
        // Skip chars inside string literals (simple heuristic: between single quotes)
        boolean inString = false;
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (ch == '\'') inString = !inString;
            if (!inString && ch == c) count++;
        }
        return count;
    }
}
