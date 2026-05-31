package io.jenkins.plugins.pipeline.yaml.converter.reverse;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import io.jenkins.plugins.pipeline.yaml.model.Pipeline;
import io.jenkins.plugins.pipeline.yaml.model.PipelineRoot;
import io.jenkins.plugins.pipeline.yaml.model.Stage;
import io.jenkins.plugins.pipeline.yaml.model.agent.Agent;
import io.jenkins.plugins.pipeline.yaml.model.agent.DockerAgent;
import io.jenkins.plugins.pipeline.yaml.model.agent.DockerfileAgent;
import io.jenkins.plugins.pipeline.yaml.model.agent.KubernetesAgent;
import io.jenkins.plugins.pipeline.yaml.model.input.InputDirective;
import io.jenkins.plugins.pipeline.yaml.model.matrix.MatrixDirective;
import io.jenkins.plugins.pipeline.yaml.model.option.PipelineOption;
import io.jenkins.plugins.pipeline.yaml.model.parameter.ParameterDefinition;
import io.jenkins.plugins.pipeline.yaml.model.post.Post;
import io.jenkins.plugins.pipeline.yaml.model.step.Step;
import io.jenkins.plugins.pipeline.yaml.model.step.generic.GenericStep;
import io.jenkins.plugins.pipeline.yaml.model.tool.ToolDefinition;
import io.jenkins.plugins.pipeline.yaml.model.trigger.TriggerDefinition;
import io.jenkins.plugins.pipeline.yaml.model.when.WhenCondition;

import org.jenkinsci.plugins.pipeline.modeldefinition.ast.ModelASTAgent;
import org.jenkinsci.plugins.pipeline.modeldefinition.ast.ModelASTArgumentList;
import org.jenkinsci.plugins.pipeline.modeldefinition.ast.ModelASTAxis;
import org.jenkinsci.plugins.pipeline.modeldefinition.ast.ModelASTAxisContainer;
import org.jenkinsci.plugins.pipeline.modeldefinition.ast.ModelASTBranch;
import org.jenkinsci.plugins.pipeline.modeldefinition.ast.ModelASTBuildCondition;
import org.jenkinsci.plugins.pipeline.modeldefinition.ast.ModelASTBuildConditionsContainer;
import org.jenkinsci.plugins.pipeline.modeldefinition.ast.ModelASTBuildParameters;
import org.jenkinsci.plugins.pipeline.modeldefinition.ast.ModelASTClosureMap;
import org.jenkinsci.plugins.pipeline.modeldefinition.ast.ModelASTEnvironment;
import org.jenkinsci.plugins.pipeline.modeldefinition.ast.ModelASTEnvironmentValue;
import org.jenkinsci.plugins.pipeline.modeldefinition.ast.ModelASTExclude;
import org.jenkinsci.plugins.pipeline.modeldefinition.ast.ModelASTExcludeAxis;
import org.jenkinsci.plugins.pipeline.modeldefinition.ast.ModelASTExcludes;
import org.jenkinsci.plugins.pipeline.modeldefinition.ast.ModelASTInternalFunctionCall;
import org.jenkinsci.plugins.pipeline.modeldefinition.ast.ModelASTKey;
import org.jenkinsci.plugins.pipeline.modeldefinition.ast.ModelASTKeyValueOrMethodCallPair;
import org.jenkinsci.plugins.pipeline.modeldefinition.ast.ModelASTLibraries;
import org.jenkinsci.plugins.pipeline.modeldefinition.ast.ModelASTMatrix;
import org.jenkinsci.plugins.pipeline.modeldefinition.ast.ModelASTMethodArg;
import org.jenkinsci.plugins.pipeline.modeldefinition.ast.ModelASTMethodCall;
import org.jenkinsci.plugins.pipeline.modeldefinition.ast.ModelASTNamedArgumentList;
import org.jenkinsci.plugins.pipeline.modeldefinition.ast.ModelASTOptions;
import org.jenkinsci.plugins.pipeline.modeldefinition.ast.ModelASTPipelineDef;
import org.jenkinsci.plugins.pipeline.modeldefinition.ast.ModelASTScriptBlock;
import org.jenkinsci.plugins.pipeline.modeldefinition.ast.ModelASTSingleArgument;
import org.jenkinsci.plugins.pipeline.modeldefinition.ast.ModelASTStage;
import org.jenkinsci.plugins.pipeline.modeldefinition.ast.ModelASTStageInput;
import org.jenkinsci.plugins.pipeline.modeldefinition.ast.ModelASTStages;
import org.jenkinsci.plugins.pipeline.modeldefinition.ast.ModelASTStep;
import org.jenkinsci.plugins.pipeline.modeldefinition.ast.ModelASTTools;
import org.jenkinsci.plugins.pipeline.modeldefinition.ast.ModelASTTreeStep;
import org.jenkinsci.plugins.pipeline.modeldefinition.ast.ModelASTTriggers;
import org.jenkinsci.plugins.pipeline.modeldefinition.ast.ModelASTValue;
import org.jenkinsci.plugins.pipeline.modeldefinition.ast.ModelASTWhen;
import org.jenkinsci.plugins.pipeline.modeldefinition.ast.ModelASTWhenCondition;
import org.jenkinsci.plugins.pipeline.modeldefinition.ast.ModelASTWhenContent;

import org.jenkinsci.plugins.structs.describable.DescribableModel;
import org.jenkinsci.plugins.structs.describable.DescribableParameter;
import org.jenkinsci.plugins.workflow.steps.StepDescriptor;

import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Phase 2.0 Phase B (path C): walks a typed {@link ModelASTPipelineDef} produced
 * by {@code Converter.scriptToPipelineDef(String)} into our typed
 * {@link PipelineRoot} model.
 *
 * <p><b>Why typed AST instead of {@code .toJSON()}:</b> the JSON envelope wraps
 * every value in {@code {isLiteral, value}} and forces string-typed coercion.
 * The typed AST exposes {@link ModelASTValue#getValue()} returning the actual
 * Object (String / Number / Boolean) and {@link ModelASTValue#isLiteral()} as a
 * proper boolean. No JSON detour, no quote stripping, no envelope peeling.
 *
 * <p><b>Coverage status</b> (April 26 2026, scaffold landing):
 * <ul>
 *   <li>{@code agent}: {@code any}, {@code none}, {@code label}/{@code node} only.
 *       Other types (docker, dockerfile, kubernetes) emit a placeholder
 *       {@code agent: { &lt;type&gt;: true }} captured by {@link Agent}'s
 *       {@code Type.UNKNOWN} passthrough.</li>
 *   <li>{@code stages}: name + steps + nested {@code stages:} + {@code parallel:}
 *       (multi-branch). Matrix not yet mapped.</li>
 *   <li>{@code steps}: positional sole-required-arg shorthand and named-arg map
 *       form. Block-bearing wrapper bodies, script blocks, and complex argument
 *       trees fall back to a flat map of {@code key: literalOrGroovyExpr}.</li>
 *   <li>NOT YET MAPPED (tracked as {@code GAP-CONVERTER-FORWARD-PARTIAL}):
 *       {@code when}, {@code post}, {@code environment}, {@code tools},
 *       {@code options}, {@code triggers}, {@code parameters}, {@code matrix},
 *       {@code libraries}.</li>
 * </ul>
 *
 * <p>Per Rule 6: the mapper does NOT branch on step names. Step shape is derived
 * from the {@link ModelASTArgumentList} subtype produced by the AST walker.
 */
final class DeclarativeAstToModel {

    private static final Logger LOG = Logger.getLogger(DeclarativeAstToModel.class.getName());

    private DeclarativeAstToModel() {}

    /** Reused mapper for converting raw closure-map vars into typed agent POJOs. */
    private static final ObjectMapper POJO_MAPPER = new ObjectMapper();

    /**
     * One-shot convenience: parse Groovy Declarative Pipeline source into a
     * {@link PipelineRoot}. Returns an empty root if the input cannot be parsed.
     *
     * @param groovy full Jenkinsfile source text
     * @return populated {@code PipelineRoot} (never {@code null})
     */
    static PipelineRoot convert(String groovy) {
        ModelASTPipelineDef def;
        try {
            def = org.jenkinsci.plugins.pipeline.modeldefinition.parser.Converter
                    .scriptToPipelineDef(groovy);
        } catch (Exception e) {
            LOG.log(Level.WARNING, "Failed to parse pipeline from Groovy source", e);
            return new PipelineRoot();
        }
        if (def != null) {
            try { def.removeSourceLocation(); } catch (Exception ignored) {}
        }
        return toPipelineRoot(def);
    }

    /**
     * Build a {@link PipelineRoot} from a parsed {@link ModelASTPipelineDef}.
     *
     * @param def parsed pipeline definition; may be {@code null}
     * @return populated {@code PipelineRoot} (never {@code null}); when {@code def}
     *         is {@code null} the result is empty.
     */
    static PipelineRoot toPipelineRoot(ModelASTPipelineDef def) {
        PipelineRoot root = new PipelineRoot();
        if (def == null) return root;

        Pipeline pipeline = new Pipeline();
        if (def.getAgent() != null) {
            pipeline.setAgent(mapAgent(def.getAgent()));
        }
        if (def.getStages() != null) {
            pipeline.setStages(mapStages(def.getStages()));
        }
        if (def.getEnvironment() != null) {
            Map<String, Object> env = mapEnvironment(def.getEnvironment());
            if (!env.isEmpty()) pipeline.setEnvironment(env);
        }
        if (def.getParameters() != null) {
            List<ParameterDefinition> params = mapParameters(def.getParameters());
            if (!params.isEmpty()) pipeline.setParameters(params);
        }
        if (def.getTriggers() != null) {
            List<TriggerDefinition> trigs = mapTriggers(def.getTriggers());
            if (!trigs.isEmpty()) pipeline.setTriggers(trigs);
        }
        if (def.getOptions() != null) {
            List<PipelineOption> opts = mapOptions(def.getOptions());
            if (!opts.isEmpty()) pipeline.setOptions(opts);
        }
        if (def.getTools() != null) {
            List<ToolDefinition> tools = mapTools(def.getTools());
            if (!tools.isEmpty()) pipeline.setTools(tools);
        }
        if (def.getPostBuild() != null) {
            Post post = mapPost(def.getPostBuild());
            if (post != null) pipeline.setPost(post);
        }
        if (def.getLibraries() != null) {
            List<Map<String, Object>> libs = mapLibraries(def.getLibraries());
            if (!libs.isEmpty()) pipeline.setLibraries(libs);
        }
        // GAP-CONVERTER-FORWARD-PARTIAL: helpers (YAML-only extension, no
        // Declarative AST equivalent) and stage-level directives are not yet
        // mapped.
        root.setPipeline(pipeline);
        return root;
    }

    // ---- agent ------------------------------------------------------------

    private static Agent mapAgent(ModelASTAgent ast) {
        ModelASTKey typeKey = ast.getAgentType();
        if (typeKey == null) return null;
        String type = typeKey.getKey();
        Agent agent = new Agent();
        switch (type) {
            case "any":
                agent.setType(Agent.Type.ANY);
                return agent;
            case "none":
                agent.setType(Agent.Type.NONE);
                return agent;
            case "label": {
                agent.setType(Agent.Type.LABEL);
                ModelASTMethodArg vars = ast.getVariables();
                if (vars instanceof ModelASTValue v) {
                    Object value = v.getValue();
                    agent.setLabel(value == null ? null : value.toString());
                }
                return agent;
            }
            case "node": {
                agent.setType(Agent.Type.NODE);
                ModelASTMethodArg vars = ast.getVariables();
                io.jenkins.plugins.pipeline.yaml.model.agent.NodeAgent node =
                        new io.jenkins.plugins.pipeline.yaml.model.agent.NodeAgent();
                if (vars instanceof ModelASTValue v) {
                    Object value = v.getValue();
                    node.setLabel(value == null ? null : value.toString());
                }
                // GAP-CONVERTER-FORWARD-PARTIAL: NodeAgent customWorkspace not yet
                // mapped from ModelASTClosureMap variables.
                agent.setNode(node);
                return agent;
            }
            case "kubernetes": {
                agent.setType(Agent.Type.KUBERNETES);
                KubernetesAgent k = POJO_MAPPER.convertValue(
                        flattenClosureMap(ast.getVariables()), KubernetesAgent.class);
                agent.setKubernetes(k);
                return agent;
            }
            case "docker": {
                agent.setType(Agent.Type.DOCKER);
                DockerAgent d = POJO_MAPPER.convertValue(
                        flattenClosureMap(ast.getVariables()), DockerAgent.class);
                agent.setDocker(d);
                return agent;
            }
            case "dockerfile": {
                agent.setType(Agent.Type.DOCKERFILE);
                DockerfileAgent df = POJO_MAPPER.convertValue(
                        flattenClosureMap(ast.getVariables()), DockerfileAgent.class);
                agent.setDockerfile(df);
                return agent;
            }
            default: {
                // GAP-CONVERTER-FORWARD-PARTIAL: plugin-contributed agent types
                // (ec2, nomad, ...) -- model has UNKNOWN passthrough; we mirror it
                // here so the round-trip survives unrecognised types.
                agent.setType(Agent.Type.UNKNOWN);
                agent.setUnknownType(type);
                Map<String, Object> props = flattenClosureMap(ast.getVariables());
                if (!props.isEmpty()) {
                    agent.setUnknownProps(props);
                }
                return agent;
            }
        }
    }

    /**
     * Flatten a {@link ModelASTClosureMap} (or a single {@link ModelASTValue})
     * into a plain {@code Map<String,Object>} suitable for
     * {@link ObjectMapper#convertValue(Object, Class)} into a typed POJO.
     * Nested closure maps (e.g. an inner {@code customWorkspace { ... }} block
     * in a Docker agent) recurse; literal {@link ModelASTValue}s pass through
     * via {@link ModelASTValue#getValue()}. Non-literal expressions are
     * preserved as their string representation - the typed agent POJO will
     * accept it as a plain string field.
     */
    private static Map<String, Object> flattenClosureMap(ModelASTMethodArg arg) {
        Map<String, Object> out = new LinkedHashMap<>();
        if (arg == null) return out;
        if (arg instanceof ModelASTValue) {
            // Single positional arg given to an agent type that expects a closure
            // map (rare); skip - the typed agent POJO has no slot for it.
            return out;
        }
        if (!(arg instanceof ModelASTClosureMap cm)) return out;
        for (Map.Entry<ModelASTKey, ModelASTMethodArg> e : cm.getVariables().entrySet()) {
            String key = e.getKey().getKey();
            ModelASTMethodArg val = e.getValue();
            if (val instanceof ModelASTValue v) {
                // Route through unwrapValue so non-literal expressions get the
                // ${{ ... }} envelope wrap consistently with every other
                // directive arg slot (GAP-CONVERTER-EXEC-EXPR-IN-DIRECTIVE).
                out.put(key, unwrapValue(v));
            } else if (val instanceof ModelASTClosureMap nested) {
                out.put(key, flattenClosureMap(nested));
            } else {
                out.put(key, val.toString());
            }
        }
        return out;
    }

    // ---- stages -----------------------------------------------------------

    private static List<Stage> mapStages(ModelASTStages stagesAst) {
        List<Stage> out = new ArrayList<>();
        if (stagesAst == null || stagesAst.getStages() == null) return out;
        for (ModelASTStage s : stagesAst.getStages()) {
            out.add(mapStage(s));
        }
        return out;
    }

    private static Stage mapStage(ModelASTStage ast) {
        Stage stage = new Stage();
        stage.setName(ast.getName());

        // Nested stages (sequential): `stage(...) { stages { ... } }`.
        if (ast.getStages() != null) {
            stage.setStages(mapStages(ast.getStages()));
        }
        // Parallel branches: `stage(...) { parallel { stage(...) ... } }`.
        if (ast.getParallel() != null && ast.getParallel().getStages() != null) {
            List<Stage> par = new ArrayList<>();
            for (ModelASTStage p : ast.getParallel().getStages()) {
                par.add(mapStage(p));
            }
            stage.setParallel(par);
        }
        // Stage body: branches[0].steps when there's no nested stages/parallel/matrix.
        // Multi-branch (legacy parallel-as-branches form, pre-`parallel {}`) maps to
        // `parallel:` too.
        List<ModelASTBranch> branches = ast.getBranches();
        if (branches != null && !branches.isEmpty()) {
            if (branches.size() == 1) {
                stage.setSteps(mapSteps(branches.get(0).getSteps()));
            } else {
                List<Stage> par = stage.getParallel() == null ? new ArrayList<>() : new ArrayList<>(stage.getParallel());
                for (ModelASTBranch b : branches) {
                    Stage bs = new Stage();
                    bs.setName(b.getName());
                    bs.setSteps(mapSteps(b.getSteps()));
                    par.add(bs);
                }
                stage.setParallel(par);
            }
        }
        // Stage-level directives. Each one mirrors the pipeline-level mapper so
        // the YAML schema sees the same typed shapes regardless of nesting.
        if (ast.getAgent() != null) {
            stage.setAgent(mapAgent(ast.getAgent()));
        }
        if (ast.getEnvironment() != null) {
            Map<String, Object> env = mapEnvironment(ast.getEnvironment());
            if (!env.isEmpty()) stage.setEnvironment(env);
        }
        if (ast.getTools() != null) {
            List<ToolDefinition> tools = mapTools(ast.getTools());
            if (!tools.isEmpty()) stage.setTools(tools);
        }
        if (ast.getOptions() != null) {
            List<PipelineOption> opts = mapOptions(ast.getOptions());
            if (!opts.isEmpty()) stage.setOptions(opts);
        }
        if (ast.getPost() != null) {
            Post post = mapPost(ast.getPost());
            if (post != null) stage.setPost(post);
        }
        if (ast.getWhen() != null) {
            WhenCondition w = mapWhen(ast.getWhen());
            if (w != null) stage.setWhen(w);
        }
        if (ast.getInput() != null) {
            InputDirective in = mapInput(ast.getInput());
            if (in != null) stage.setInput(in);
        }
        if (ast.getMatrix() != null) {
            MatrixDirective mx = mapMatrix(ast.getMatrix());
            if (mx != null) stage.setMatrix(mx);
        }
        return stage;
    }

    // ---- steps ------------------------------------------------------------

    private static List<Step> mapSteps(List<ModelASTStep> stepsAst) {
        List<Step> out = new ArrayList<>();
        if (stepsAst == null) return out;
        for (ModelASTStep s : stepsAst) {
            out.add(mapStep(s));
        }
        return out;
    }

    /**
     * Maps a typed {@link ModelASTStep} into a {@link GenericStep}. Per Rule 6,
     * everything goes through the generic path; step shape is derived from the
     * {@link ModelASTArgumentList} subtype, never from the step name.
     *
     * <p>Phase 2A additions:
     * <ul>
     *   <li>{@link ModelASTTreeStep}: block-wrapper steps (timeout, dir, retry,
     *       withEnv). Recursively maps children into {@link GenericStep#setBody}.</li>
     *   <li>{@link ModelASTScriptBlock}: {@code script { ... }} blocks. Extracts
     *       the raw Groovy body text into {@link GenericStep#setRawBody}.</li>
     *   <li>Type coercion via {@link DescribableModel}: converts sole-positional
     *       arg strings to int/boolean when the step's descriptor declares a
     *       non-String primary parameter type.</li>
     * </ul>
     */
    private static GenericStep mapStep(ModelASTStep ast) {
        // --- ScriptBlock: raw Groovy body (script { ... }) ---
        if (ast instanceof ModelASTScriptBlock scriptBlock) {
            GenericStep step = new GenericStep();
            step.setStepName("script");
            step.setRawBody(scriptBlock.codeBlockAsString());
            return step;
        }

        // --- TreeStep: block-wrapper steps (timeout, dir, retry, withEnv) ---
        if (ast instanceof ModelASTTreeStep tree) {
            GenericStep step = new GenericStep();
            step.setStepName(tree.getName());
            // Map the wrapper's own args (e.g. timeout(time: 5, unit: 'MINUTES'))
            mapStepArgs(step, tree.getArgs());
            // Recurse children into body
            List<Step> body = mapSteps(tree.getChildren());
            if (!body.isEmpty()) {
                step.setBody(body);
            }
            return step;
        }

        // --- Regular steps ---
        GenericStep step = new GenericStep();
        step.setStepName(ast.getName());
        mapStepArgs(step, ast.getArgs());
        coerceSoleArg(step);
        return step;
    }

    /**
     * Populates {@link GenericStep#setRawValue} from the given argument list.
     *
     * <p>Generic sole-required-param collapse: when the AST carries a
     * {@link ModelASTNamedArgumentList} with exactly ONE entry whose key matches
     * the step's sole required parameter (per {@link DescribableModel}), we
     * store it as a scalar value. This makes the model identical to the
     * positional-arg form ({@code sh 'cmd'} vs {@code sh(script: 'cmd')}),
     * and the emitter renders the clean {@code sh: cmd} shorthand without any
     * step-specific branches.
     */
    private static void mapStepArgs(GenericStep step, ModelASTArgumentList args) {
        if (args == null) {
            step.setRawValue(new LinkedHashMap<String, Object>());
            return;
        }
        if (args instanceof ModelASTSingleArgument single) {
            step.setRawValue(unwrapValue(single.getValue()));
            return;
        }
        if (args instanceof ModelASTNamedArgumentList named) {
            Map<String, Object> map = new LinkedHashMap<>();
            for (var e : named.getArguments().entrySet()) {
                map.put(e.getKey().getKey(), unwrapValue(e.getValue()));
            }
            // Generic collapse: single-entry named map where the key IS the
            // sole required parameter → store as scalar (same as positional arg).
            if (map.size() == 1) {
                String soleKey = map.keySet().iterator().next();
                String requiredParam = soleRequiredParamName(step.getStepName());
                if (soleKey.equals(requiredParam)) {
                    step.setRawValue(map.values().iterator().next());
                    return;
                }
            }
            step.setRawValue(map);
            return;
        }
        step.setRawValue(args.toString());
    }

    /**
     * Returns the name of the sole required parameter for a step, or {@code null}
     * if the step has zero or multiple required parameters. Uses
     * {@link DescribableModel} for reflective discovery - works for ANY
     * installed step without per-step special casing.
     */
    private static String soleRequiredParamName(String stepName) {
        try {
            StepDescriptor desc = StepDescriptor.byFunctionName(stepName);
            if (desc == null) return null;
            DescribableModel<?> model = DescribableModel.of(desc.clazz);
            DescribableParameter sole = null;
            for (DescribableParameter p : model.getParameters()) {
                if (p.isRequired()) {
                    if (sole != null) return null; // multiple required → no collapse
                    sole = p;
                }
            }
            return sole != null ? sole.getName() : null;
        } catch (Exception e) {
            LOG.log(Level.FINE, "Could not resolve param for step: " + stepName, e);
            return null;
        }
    }

    /**
     * When a step has a sole positional string arg that the descriptor declares
     * as int or boolean, coerce the value so the emitted YAML uses a native
     * scalar rather than a quoted string. Uses {@link DescribableModel} for
     * reflective type discovery. Silently no-ops when the descriptor is
     * unavailable (e.g. step not installed).
     */
    private static void coerceSoleArg(GenericStep step) {
        Object raw = step.getRawValue();
        if (!(raw instanceof String s) || s.startsWith("${{")) return;
        try {
            StepDescriptor desc = StepDescriptor.byFunctionName(step.getStepName());
            if (desc == null) return;
            DescribableModel<?> model = DescribableModel.of(desc.clazz);
            // Find the sole required parameter (the positional arg target)
            DescribableParameter soleRequired = null;
            for (DescribableParameter p : model.getParameters()) {
                if (p.isRequired()) {
                    if (soleRequired != null) return; // multiple required → no coercion
                    soleRequired = p;
                }
            }
            if (soleRequired == null) return;
            Class<?> type = soleRequired.getErasedType();
            if (type == int.class || type == Integer.class || type == long.class || type == Long.class) {
                try { step.setRawValue(Long.parseLong(s)); } catch (NumberFormatException ignored) {}
            } else if (type == boolean.class || type == Boolean.class) {
                if ("true".equalsIgnoreCase(s) || "false".equalsIgnoreCase(s)) {
                    step.setRawValue(Boolean.parseBoolean(s));
                }
            }
        } catch (Exception e) {
            LOG.log(Level.FINE, "Type coercion skipped for step: " + step.getStepName(), e);
        }
    }

    /**
     * Unwrap a {@link ModelASTValue} into a plain Object for our YAML model.
     *
     * <p><b>Literal values</b> ({@code isLiteral() == true}) pass through as-is
     * so the YAML serializer renders them as native scalars (String / Number /
     * Boolean / null).
     *
     * <p><b>Non-literal values</b> ({@code GStringValue}: ternaries, method
     * calls, GString interpolation, helper-library calls, etc.) carry runtime
     * Groovy semantics that must NOT be lost in the YAML round-trip. We wrap
     * the source text in an explicit {@code ${{ <expr> }}} envelope, the
     * universal escape hatch for typed directive arg slots
     * ({@code GAP-CONVERTER-EXEC-EXPR-IN-DIRECTIVE}). The envelope:
     * <ul>
     *   <li>fits any String-typed POJO field (schema unchanged);</li>
     *   <li>uses double-brace {@code ${{ }}} so it cannot collide with native
     *       Groovy GString {@code ${...}} (single-brace);</li>
     *   <li>is the same convention GitHub Actions / Azure Pipelines use, so
     *       authors editing the YAML by hand recognise it;</li>
     *   <li>is detected by the reverse {@code DeclarativeForwardConverter} path,
     *       which emits the body verbatim as Groovy source instead of as a
     *       quoted string literal, preserving runtime evaluation semantics.</li>
     * </ul>
     * Already-wrapped values (the rare case where source text begins with
     * {@code ${{ }}) are passed through without re-wrapping.
     */
    static Object unwrapValue(ModelASTValue value) {
        if (value == null) return null;
        Object raw = value.getValue();
        if (value.isLiteral()) return raw;
        if (raw == null) return null;
        String src = raw.toString();
        if (src.startsWith("${{") && src.endsWith("}}")) return src;
        return "${{ " + src + " }}";
    }

    /**
     * Reverse of the {@code ${{ ... }}} envelope wrapping in {@link #unwrapValue}.
     * Returns the inner Groovy expression text when the input is wrapped, or
     * {@code null} when the input is a literal scalar.
     */
    static String unwrapExpressionEnvelope(Object value) {
        if (!(value instanceof String s)) return null;
        if (!s.startsWith("${{") || !s.endsWith("}}")) return null;
        // Strip "${{" prefix and "}}" suffix, then trim the single padding space
        // we added in unwrapValue (defensive: any whitespace is acceptable).
        return s.substring(3, s.length() - 2).trim();
    }

    // -----------------------------------------------------------------------
    // Environment
    // -----------------------------------------------------------------------

    /**
     * Map a {@link ModelASTEnvironment} into the {@code Map<String,Object>}
     * shape expected by {@code Pipeline.environment} / {@code Stage.environment}.
     * <ul>
     *   <li>Literal value ({@link ModelASTValue}, possibly a GString expression)
     *       passes through as the raw {@code Object} from {@link ModelASTValue#getValue()}.
     *       The YAML serializer renders it as a scalar; the reverse path
     *       ({@code DeclarativeForwardConverter.writeEnvironment}) wraps it back in
     *       quotes / GString as appropriate.</li>
     *   <li>{@code credentials('id')} ({@link ModelASTInternalFunctionCall}
     *       with {@code name=="credentials"}) maps to {@code {credentials: id}}
     *       per the established YAML grammar (see
     *       {@code DeclarativeForwardConverter.writeEnvironment} cred branch).</li>
     *   <li>Any other internal function call (rare in declarative environment
     *       blocks) is rendered via {@link ModelASTInternalFunctionCall#toGroovy()}
     *       as a string fallback. Tagged as
     *       {@code GAP-CONVERTER-FORWARD-PARTIAL} - the literal would
     *       round-trip as a quoted Groovy string, not as a re-executed call.</li>
     * </ul>
     * Insertion order is preserved (LinkedHashMap) per pitfall #73 - chained
     * GString environment vars depend on each other in declaration order.
     */
    private static Map<String, Object> mapEnvironment(ModelASTEnvironment env) {
        Map<String, Object> out = new LinkedHashMap<>();
        if (env == null || env.getVariables() == null) return out;
        for (Map.Entry<ModelASTKey, ModelASTEnvironmentValue> e : env.getVariables().entrySet()) {
            String key = e.getKey().getKey();
            ModelASTEnvironmentValue val = e.getValue();
            if (val instanceof ModelASTValue v) {
                out.put(key, unwrapValue(v));
            } else if (val instanceof ModelASTInternalFunctionCall call) {
                if ("credentials".equals(call.getName())
                        && call.getArgs() != null && !call.getArgs().isEmpty()) {
                    Map<String, Object> credMap = new LinkedHashMap<>();
                    credMap.put("credentials", unwrapValue(call.getArgs().get(0)));
                    out.put(key, credMap);
                } else {
                    // GAP-CONVERTER-FORWARD-PARTIAL: non-credentials function calls
                    // in environment blocks (rare). Preserve as raw Groovy string
                    // so the YAML at least parses; reverse path will re-emit it
                    // as a quoted string literal.
                    out.put(key, call.toGroovy());
                }
            } else if (val != null) {
                // Defensive: any future ModelASTEnvironmentValue impl falls
                // through as its source representation.
                out.put(key, val.toString());
            }
        }
        return out;
    }

    // -----------------------------------------------------------------------
    // Parameters / Triggers / Options (all use the ModelASTMethodCall shape)
    // -----------------------------------------------------------------------

    /**
     * Map the AST {@code parameters { string(...) booleanParam(...) }} block.
     * Every entry is captured as {@link ParameterDefinition.Kind#UNKNOWN} with
     * the raw call name + arg map. Pitfall #92 / #92b / #92c: the YAML parser
     * routes known keys ({@code string}, {@code booleanParam}, {@code choice},
     * {@code text}, {@code password}) to typed kinds at deserialization time
     * regardless of how we serialize them, so we don't need per-type branches
     * here. The reverse converter ({@code DeclarativeForwardConverter.writeParameters})
     * handles both typed and UNKNOWN kinds for the Groovy emit side.
     */
    private static List<ParameterDefinition> mapParameters(ModelASTBuildParameters block) {
        List<ParameterDefinition> out = new ArrayList<>();
        if (block == null || block.getParameters() == null) return out;
        block.getParameters().forEach(call -> {
            ParameterDefinition def = new ParameterDefinition();
            def.setKind(ParameterDefinition.Kind.UNKNOWN);
            def.setUnknownType(call.getName());
            def.setUnknownProps(methodCallArgsToMap(call));
            out.add(def);
        });
        return out;
    }

    /** Same UNKNOWN-passthrough pattern as {@link #mapParameters} but for triggers. */
    private static List<TriggerDefinition> mapTriggers(ModelASTTriggers block) {
        List<TriggerDefinition> out = new ArrayList<>();
        if (block == null || block.getTriggers() == null) return out;
        block.getTriggers().forEach(call -> {
            TriggerDefinition def = new TriggerDefinition();
            def.setKind(TriggerDefinition.Kind.UNKNOWN);
            def.setUnknownType(call.getName());
            def.setUnknownProps(methodCallArgsToMap(call));
            out.add(def);
        });
        return out;
    }

    /** Same UNKNOWN-passthrough pattern as {@link #mapParameters} but for options. */
    private static List<PipelineOption> mapOptions(ModelASTOptions block) {
        List<PipelineOption> out = new ArrayList<>();
        if (block == null || block.getOptions() == null) return out;
        block.getOptions().forEach(call -> {
            PipelineOption opt = new PipelineOption();
            opt.setKind(PipelineOption.Kind.UNKNOWN);
            opt.setUnknownType(call.getName());
            opt.setUnknownProps(methodCallArgsToMap(call));
            out.add(opt);
        });
        return out;
    }

    /**
     * Map the AST {@code tools { maven 'M3' jdk 'JDK17' }} block into our
     * {@code List<ToolDefinition>}. Each entry pairs a tool type (the
     * installation kind, e.g. {@code maven} / {@code jdk} / {@code terraform})
     * with a literal version string from {@link ModelASTValue#getValue()}.
     * Non-literal values (rare here - tool versions are almost always string
     * literals) round-trip as their source text per the
     * {@code GAP-CONVERTER-EXEC-EXPR-IN-DIRECTIVE} story.
     */
    private static List<ToolDefinition> mapTools(ModelASTTools block) {
        List<ToolDefinition> out = new ArrayList<>();
        if (block == null || block.getTools() == null) return out;
        for (Map.Entry<ModelASTKey, ModelASTValue> e : block.getTools().entrySet()) {
            ToolDefinition td = new ToolDefinition();
            td.setToolType(e.getKey().getKey());
            Object v = unwrapValue(e.getValue());
            td.setVersion(v == null ? null : v.toString());
            out.add(td);
        }
        return out;
    }

    /**
     * Map an AST {@code post { always { ... } success { ... } ...}} block into our
     * {@link Post} POJO. Each {@link ModelASTBuildCondition} pairs a condition
     * name (e.g. {@code always} / {@code success} / {@code failure}) with a
     * {@link ModelASTBranch} of steps; we route each known name to its setter and
     * drop the rest. Returns {@code null} when no recognised conditions are
     * present so the caller can skip emitting an empty {@code post:} block.
     */
    private static Post mapPost(ModelASTBuildConditionsContainer block) {
        if (block == null || block.getConditions() == null || block.getConditions().isEmpty()) {
            return null;
        }
        Post post = new Post();
        boolean any = false;
        for (ModelASTBuildCondition cond : block.getConditions()) {
            if (cond == null || cond.getCondition() == null || cond.getBranch() == null) continue;
            List<Step> steps = mapSteps(cond.getBranch().getSteps());
            if (steps == null || steps.isEmpty()) continue;
            switch (cond.getCondition()) {
                case "always": post.setAlways(steps); any = true; break;
                case "changed": post.setChanged(steps); any = true; break;
                case "fixed": post.setFixed(steps); any = true; break;
                case "regression": post.setRegression(steps); any = true; break;
                case "aborted": post.setAborted(steps); any = true; break;
                case "failure": post.setFailure(steps); any = true; break;
                case "success": post.setSuccess(steps); any = true; break;
                case "unstable": post.setUnstable(steps); any = true; break;
                case "unsuccessful": post.setUnsuccessful(steps); any = true; break;
                case "cleanup": post.setCleanup(steps); any = true; break;
                default: break; // unknown condition - dropped
            }
        }
        return any ? post : null;
    }

    /**
     * Map an AST {@code libraries { lib('name@version') ... }} block into our
     * YAML schema's {@code List<Map<String, Object>>} where each entry has a
     * required {@code name} key and an optional {@code version} key. The
     * Declarative AST stores each lib as a single {@link ModelASTValue} string
     * literal in the {@code 'name@version'} form; we split on the first
     * {@code '@'} so the YAML round-trip preserves the structured shape.
     * Non-literal lib values fall back to their source text under the
     * {@code GAP-CONVERTER-EXEC-EXPR-IN-DIRECTIVE} story.
     */
    private static List<Map<String, Object>> mapLibraries(ModelASTLibraries block) {
        List<Map<String, Object>> out = new ArrayList<>();
        if (block == null || block.getLibs() == null) return out;
        for (ModelASTValue v : block.getLibs()) {
            Object raw = unwrapValue(v);
            if (raw == null) continue;
            String s = raw.toString();
            Map<String, Object> entry = new LinkedHashMap<>();
            int at = s.indexOf('@');
            if (at >= 0) {
                entry.put("name", s.substring(0, at));
                entry.put("version", s.substring(at + 1));
            } else {
                entry.put("name", s);
            }
            out.add(entry);
        }
        return out;
    }

    // -----------------------------------------------------------------------
    // Stage-level when / input / matrix
    // -----------------------------------------------------------------------

    /**
     * Map a {@link ModelASTWhen} block into our {@link WhenCondition} POJO.
     * Recursively handles all 14 built-in Declarative when conditions plus the
     * composite ones ({@code allOf}, {@code anyOf}, {@code not}). Unknown
     * conditions are silently dropped (they will not survive the round-trip
     * today; tracked under {@code GAP-CONVERTER-FORWARD-PARTIAL}). The
     * {@code beforeAgent} / {@code beforeInput} / {@code beforeOptions}
     * modifiers are pulled from the {@code ModelASTWhen} container; nested
     * {@link ModelASTWhenCondition}s are walked via
     * {@link #mapWhenContent(ModelASTWhenContent)}.
     */
    private static WhenCondition mapWhen(ModelASTWhen block) {
        if (block == null) return null;
        WhenCondition out = new WhenCondition();
        if (Boolean.TRUE.equals(block.getBeforeAgent())) out.setBeforeAgent(true);
        if (Boolean.TRUE.equals(block.getBeforeInput())) out.setBeforeInput(true);
        // beforeOptions has no slot in our YAML schema today.
        boolean any = false;
        if (block.getConditions() != null) {
            for (ModelASTWhenContent c : block.getConditions()) {
                if (mergeWhenContentInto(out, c)) any = true;
            }
        }
        return any || out.getBeforeAgent() != null || out.getBeforeInput() != null ? out : null;
    }

    /**
     * Decode one {@link ModelASTWhenContent} into a {@link WhenCondition}
     * (the recursive form, used by {@code allOf} / {@code anyOf} / {@code not}
     * children where each element is a fresh sub-condition).
     */
    private static WhenCondition mapWhenContent(ModelASTWhenContent c) {
        WhenCondition out = new WhenCondition();
        return mergeWhenContentInto(out, c) ? out : null;
    }

    /**
     * Apply a single {@link ModelASTWhenContent} onto an existing
     * {@link WhenCondition} (used for both the top-level when block, where
     * multiple sibling conditions are implicitly AND-ed onto the same POJO,
     * and for the recursive form via {@link #mapWhenContent}). Returns
     * {@code true} when at least one slot was populated.
     */
    private static boolean mergeWhenContentInto(WhenCondition out, ModelASTWhenContent c) {
        if (!(c instanceof ModelASTWhenCondition cond)) return false;
        String name = cond.getName();
        if (name == null) return false;
        switch (name) {
            case "branch": out.setBranch(stringArg(cond.getArgs())); return true;
            case "tag": out.setTag(stringArg(cond.getArgs())); return true;
            case "expression": out.setExpression(stringArg(cond.getArgs())); return true;
            case "changelog": out.setChangelog(stringArg(cond.getArgs())); return true;
            case "changeset": out.setChangeset(stringArg(cond.getArgs())); return true;
            case "buildingTag": out.setBuildingTag(true); return true;
            case "isRestartedRun": out.setIsRestartedRun(true); return true;
            case "triggeredBy": out.setTriggeredBy(stringArg(cond.getArgs())); return true;
            case "changeRequest": out.setChangeRequest(stringArg(cond.getArgs())); return true;
            case "environment": {
                Map<String, Object> args = namedArgs(cond.getArgs());
                if (args.isEmpty()) return false;
                WhenCondition.EnvironmentWhen e = new WhenCondition.EnvironmentWhen();
                Object n = args.get("name");
                Object v = args.get("value");
                if (n != null) e.setName(n.toString());
                if (v != null) e.setValue(v.toString());
                out.setEnvironment(e);
                return true;
            }
            case "equals": {
                Map<String, Object> args = namedArgs(cond.getArgs());
                if (args.isEmpty()) return false;
                WhenCondition.EqualsWhen e = new WhenCondition.EqualsWhen();
                Object actual = args.get("actual");
                Object expected = args.get("expected");
                if (actual != null) e.setActual(actual.toString());
                if (expected != null) e.setExpected(expected.toString());
                out.setEquals(e);
                return true;
            }
            case "allOf": {
                List<WhenCondition> list = new ArrayList<>();
                for (ModelASTWhenContent child : cond.getChildren()) {
                    WhenCondition w = mapWhenContent(child);
                    if (w != null) list.add(w);
                }
                if (list.isEmpty()) return false;
                out.setAllOf(list);
                return true;
            }
            case "anyOf": {
                List<WhenCondition> list = new ArrayList<>();
                for (ModelASTWhenContent child : cond.getChildren()) {
                    WhenCondition w = mapWhenContent(child);
                    if (w != null) list.add(w);
                }
                if (list.isEmpty()) return false;
                out.setAnyOf(list);
                return true;
            }
            case "not": {
                if (cond.getChildren().isEmpty()) return false;
                WhenCondition inner = mapWhenContent(cond.getChildren().get(0));
                if (inner == null) return false;
                out.setNot(inner);
                return true;
            }
            default:
                // GAP-CONVERTER-FORWARD-PARTIAL: plugin-contributed when conditions
                // are not yet supported. They appear as missing keys in the YAML
                // until follow-up wiring lands.
                return false;
        }
    }

    /**
     * Pull the first scalar argument out of a {@link ModelASTArgumentList},
     * routing through {@link #unwrapValue} so non-literal expressions pick up
     * the {@code ${{ ... }}} envelope.
     */
    private static String stringArg(ModelASTArgumentList args) {
        if (args instanceof ModelASTSingleArgument single) {
            Object v = unwrapValue(single.getValue());
            return v == null ? null : v.toString();
        }
        if (args instanceof ModelASTNamedArgumentList named && !named.getArguments().isEmpty()) {
            // Some when conditions accept a single named arg (e.g. branch pattern: '...').
            ModelASTValue v = named.getArguments().values().iterator().next();
            Object raw = unwrapValue(v);
            return raw == null ? null : raw.toString();
        }
        return null;
    }

    /**
     * Convert a {@link ModelASTNamedArgumentList} into a plain
     * {@code Map<String, Object>} by routing each value through
     * {@link #unwrapValue}.
     */
    private static Map<String, Object> namedArgs(ModelASTArgumentList args) {
        Map<String, Object> out = new LinkedHashMap<>();
        if (!(args instanceof ModelASTNamedArgumentList named)) return out;
        for (Map.Entry<ModelASTKey, ModelASTValue> e : named.getArguments().entrySet()) {
            out.put(e.getKey().getKey(), unwrapValue(e.getValue()));
        }
        return out;
    }

    /**
     * Map a {@link ModelASTStageInput} block into our {@link InputDirective}
     * POJO. Each scalar slot routes through {@link #unwrapValue} so non-literal
     * expressions pick up the {@code ${{ ... }}} envelope. Nested
     * {@code parameters {}} reuse {@link #mapParameters} (the same UNKNOWN
     * passthrough used at the pipeline level).
     */
    private static InputDirective mapInput(ModelASTStageInput block) {
        if (block == null) return null;
        InputDirective out = new InputDirective();
        boolean any = false;
        Object msg = unwrapValue(block.getMessage());
        if (msg != null) { out.setMessage(msg.toString()); any = true; }
        Object id = unwrapValue(block.getId());
        if (id != null) { out.setId(id.toString()); any = true; }
        Object ok = unwrapValue(block.getOk());
        if (ok != null) { out.setOk(ok.toString()); any = true; }
        Object sub = unwrapValue(block.getSubmitter());
        if (sub != null) { out.setSubmitter(sub.toString()); any = true; }
        Object subParam = unwrapValue(block.getSubmitterParameter());
        if (subParam != null) { out.setSubmitterParameter(subParam.toString()); any = true; }
        if (block.getParameters() != null && !block.getParameters().isEmpty()) {
            // ModelASTStageInput.getParameters() returns List<ModelASTBuildParameter>
            // (the per-element type), not a wrapping ModelASTBuildParameters.
            // We synthesise the wrapper so we can reuse mapParameters.
            ModelASTBuildParameters wrapper = new ModelASTBuildParameters(null);
            wrapper.setParameters(block.getParameters());
            List<ParameterDefinition> params = mapParameters(wrapper);
            if (!params.isEmpty()) { out.setParameters(params); any = true; }
        }
        return any ? out : null;
    }

    /**
     * Map a {@link ModelASTMatrix} block into our {@link MatrixDirective} POJO.
     * Matrix is essentially a typed mini-stage with axes + excludes + nested
     * stages; the latter reuse {@link #mapStages}, while axes / excludes flatten
     * into the {@code AxisContainer} / {@code ExcludeContainer} shape that
     * Jackson reads via {@code MatrixDirective.Axis}.
     */
    private static MatrixDirective mapMatrix(ModelASTMatrix block) {
        if (block == null) return null;
        MatrixDirective out = new MatrixDirective();
        if (block.getAxes() != null) {
            List<MatrixDirective.AxisContainer> axes = mapAxes(block.getAxes());
            if (!axes.isEmpty()) out.setAxes(axes);
        }
        if (block.getExcludes() != null) {
            List<MatrixDirective.ExcludeContainer> excludes = mapExcludes(block.getExcludes());
            if (!excludes.isEmpty()) out.setExcludes(excludes);
        }
        if (block.getStages() != null) {
            out.setStages(mapStages(block.getStages()));
        }
        // ModelASTStageBase exposes when / agent on a matrix block too.
        if (block.getWhen() != null) {
            WhenCondition w = mapWhen(block.getWhen());
            if (w != null) out.setWhen(w);
        }
        if (block.getAgent() != null) {
            out.setAgent(mapAgent(block.getAgent()));
        }
        return out;
    }

    private static List<MatrixDirective.AxisContainer> mapAxes(ModelASTAxisContainer container) {
        List<MatrixDirective.AxisContainer> out = new ArrayList<>();
        if (container == null || container.getAxes() == null) return out;
        for (ModelASTAxis axis : container.getAxes()) {
            MatrixDirective.AxisContainer ac = new MatrixDirective.AxisContainer();
            MatrixDirective.Axis a = new MatrixDirective.Axis();
            if (axis.getName() != null) a.setName(axis.getName().getKey());
            if (axis.getValues() != null) {
                List<String> vs = new ArrayList<>();
                for (ModelASTValue v : axis.getValues()) {
                    Object raw = unwrapValue(v);
                    if (raw != null) vs.add(raw.toString());
                }
                if (!vs.isEmpty()) a.setValues(vs);
            }
            ac.setAxis(a);
            out.add(ac);
        }
        return out;
    }

    private static List<MatrixDirective.ExcludeContainer> mapExcludes(ModelASTExcludes excludes) {
        List<MatrixDirective.ExcludeContainer> out = new ArrayList<>();
        if (excludes == null || excludes.getExcludes() == null) return out;
        for (ModelASTExclude ex : excludes.getExcludes()) {
            MatrixDirective.ExcludeContainer ec = new MatrixDirective.ExcludeContainer();
            List<MatrixDirective.AxisContainer> axes = new ArrayList<>();
            if (ex.getExcludeAxes() != null) {
                for (ModelASTExcludeAxis axis : ex.getExcludeAxes()) {
                    MatrixDirective.AxisContainer ac = new MatrixDirective.AxisContainer();
                    MatrixDirective.Axis a = new MatrixDirective.Axis();
                    if (axis.getName() != null) a.setName(axis.getName().getKey());
                    if (axis.getValues() != null) {
                        List<String> vs = new ArrayList<>();
                        for (ModelASTValue v : axis.getValues()) {
                            Object raw = unwrapValue(v);
                            if (raw != null) vs.add(raw.toString());
                        }
                        if (!vs.isEmpty()) a.setValues(vs);
                    }
                    ac.setAxis(a);
                    axes.add(ac);
                }
            }
            if (!axes.isEmpty()) ec.setExclude(axes);
            out.add(ec);
        }
        return out;
    }

    /**
     * Flatten a {@link ModelASTMethodCall}'s argument list into the
     * {@code unknownProps} {@code Map<String,Object>} shape expected by the
     * UNKNOWN passthrough across {@link ParameterDefinition} /
     * {@link TriggerDefinition} / {@link PipelineOption}.
     * <ul>
     *   <li>Empty arg list (e.g. {@code timestamps()}) returns an empty map.
     *       The downstream emitter renders this as {@code <type>: {}}.</li>
     *   <li>A single positional {@link ModelASTValue}
     *       (e.g. {@code cron('H/5 * * * *')}) is captured as
     *       {@code {"value": <scalar>}}. The reverse Groovy writer's UNKNOWN
     *       branch detects the special {@code value} key and re-emits
     *       {@code <type>(<scalar>)} (rather than {@code <type>(value: <scalar>)}).</li>
     *   <li>Named args ({@link ModelASTKeyValueOrMethodCallPair}) become
     *       map entries in declaration order (insertion-ordered LinkedHashMap).
     *       Nested method calls inside named args (e.g.
     *       {@code logRotator(numToKeepStr: '10')}) are preserved as the
     *       Groovy-source string via {@link ModelASTMethodCall#toGroovy()};
     *       this is GAP-CONVERTER-FORWARD-PARTIAL territory until we wire a
     *       structured nested-call YAML shape.</li>
     * </ul>
     */
    private static Map<String, Object> methodCallArgsToMap(ModelASTMethodCall call) {
        Map<String, Object> props = new LinkedHashMap<>();
        if (call == null || call.getArgs() == null || call.getArgs().isEmpty()) return props;
        List<ModelASTMethodArg> args = call.getArgs();
        // Single positional value → "value" key (matches DeclarativeForwardConverter
        // UNKNOWN unwrap convention for cron('...'), upstream('foo'), etc.).
        if (args.size() == 1 && args.get(0) instanceof ModelASTValue v) {
            props.put("value", unwrapValue(v));
            return props;
        }
        for (ModelASTMethodArg a : args) {
            if (a instanceof ModelASTKeyValueOrMethodCallPair pair) {
                String key = pair.getKey().getKey();
                ModelASTMethodArg val = pair.getValue();
                if (val instanceof ModelASTValue v) {
                    props.put(key, unwrapValue(v));
                } else if (val instanceof ModelASTMethodCall nested) {
                    // GAP-CONVERTER-FORWARD-PARTIAL: nested method calls (e.g.
                    // `buildDiscarder(logRotator(numToKeepStr: '10'))`) round-trip
                    // as their Groovy source for now. The deserializer accepts a
                    // string here; the reverse Groovy writer emits the literal
                    // back as a quoted string -- the original parens-form is lost.
                    props.put(key, nested.toGroovy());
                } else if (val != null) {
                    props.put(key, val.toGroovy());
                }
            } else if (a instanceof ModelASTValue v) {
                // Mixed positional + named arg lists are not standard Declarative
                // grammar; preserve as a numbered fallback so nothing is silently
                // dropped.
                props.put("arg" + props.size(), unwrapValue(v));
            }
        }
        return props;
    }
}
