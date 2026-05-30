package io.jenkins.plugins.pipeline.yaml.registry;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Provides metadata about Jenkins pipeline steps that are available at runtime.
 *
 * In a live Jenkins instance the registry is populated by querying
 * {@code StepDescriptor.all()} through reflection so that the plugin remains
 * compilable without requiring the full step-api on the classpath.  Outside
 * Jenkins (e.g. unit tests) the registry is empty and the generator falls
 * back to the best-effort {@link io.jenkins.plugins.pipeline.yaml.model.step.generic.GenericStep}
 * passthrough.
 *
 * The class is a lazy singleton; call {@link #instance()} to obtain it.
 */
public final class StepRegistry {

    private static volatile StepRegistry INSTANCE;

    // stepName -> parameter descriptor map (paramName -> type hint)
    private final Map<String, StepDescriptorEntry> entries = new ConcurrentHashMap<>();
    private volatile boolean initialized = false;

    private StepRegistry() {}

    public static StepRegistry instance() {
        if (INSTANCE == null) {
            synchronized (StepRegistry.class) {
                if (INSTANCE == null) {
                    INSTANCE = new StepRegistry();
                }
            }
        }
        return INSTANCE;
    }

    /**
     * Returns the descriptor for the given function name, or {@code null} when
     * the step is not registered.
     */
    public StepDescriptorEntry get(String functionName) {
        ensureInitialized();
        return entries.get(functionName);
    }

    /** Returns {@code true} when the step name is known to the registry. */
    public boolean contains(String functionName) {
        return get(functionName) != null;
    }

    /**
     * Returns an unmodifiable snapshot of all registered entries.
     * Useful for schema generation.
     */
    public Map<String, StepDescriptorEntry> all() {
        ensureInitialized();
        return Collections.unmodifiableMap(entries);
    }

    // -----------------------------------------------------------------------
    // Initialization (lazily populates from StepDescriptor.all() via
    // reflection so that the plugin compiles without the full step-api jar
    // being a direct dependency at compile time).
    // -----------------------------------------------------------------------

    private void ensureInitialized() {
        if (initialized) return;
        synchronized (this) {
            if (initialized) return;
            try {
                seedBuiltIn();
                populateFromJenkinsStepDescriptors();
                populateFromSymbolDescriptors();
                populateFromYamlStepDescriptors();
                registerExtensionListListener();
            } catch (Throwable t) {
                // Outside Jenkins or reflection not available - keep whatever was seeded.
            }
            initialized = true;
        }
    }

    /**
     * Seeds a small set of built-in step descriptors so the generic path can
     * operate even when {@code DescribableModel} introspection is unavailable
     * (unit tests outside a JenkinsRule, ahead-of-time compilation, etc.).
     *
     * Only steps that the converter or generator currently routes through
     * the generic path need entries here. Plugin-discovered entries override
     * built-ins when both are present.
     */
    private void seedBuiltIn() {
        // publishHTML(target: [k:v, ...]) - target is a single Describable bound to one HtmlPublisherTarget.
        Map<String, ArgKind> publishHtml = new LinkedHashMap<>();
        publishHtml.put("target", ArgKind.MAP);
        Map<String, String> publishHtmlTypes = new LinkedHashMap<>();
        publishHtmlTypes.put("target", "Map");
        entries.put("publishHTML", new StepDescriptorEntry(
                "publishHTML", "Publish HTML reports", publishHtmlTypes, publishHtml, null, false));

        // Block-bearing wrappers migrated to the generic path. These need takesBlock=true so
        // the generator emits parenthesized call form even when the YAML shorthand provided
        // only a String value (e.g. `withSonarQubeEnv: SonarQube`). Without this seed, offline
        // unit tests (no @WithJenkins, no plugin discovery) would fall back to positional
        // shorthand `withSonarQubeEnv 'SonarQube'` which Jenkins won't accept for block steps.
        // The optional positional-name map records each wrapper's sole-positional-arg name so
        // the reverse converter can render the YAML key from the registry instead of a
        // hardcoded `name.equals(...)` switch (Phase 4.E).
        Map<String, ArgKind> empty = new LinkedHashMap<>();
        Map<String, String> emptyTypes = new LinkedHashMap<>();
        Map<String, String> wrapperPositional = new LinkedHashMap<>();
        wrapperPositional.put("withSonarQubeEnv", "installationName");
        wrapperPositional.put("withChecks", "name");
        wrapperPositional.put("ansiColor", "colorMapName");
        wrapperPositional.put("lock", "resource");
        wrapperPositional.put("container", "name");
        wrapperPositional.put("node", "label");
        wrapperPositional.put("dir", "path");
        wrapperPositional.put("ws", "dir");
        wrapperPositional.put("retry", "count");
        for (String wrapperName : new String[] {
                "withSonarQubeEnv", "withMaven", "withChecks", "ansiColor", "timestamps",
                "warnError", "catchError", "lock", "timeout", "withDockerRegistry",
                "withDockerContainer", "container", "podTemplate", "configFileProvider",
                "sshagent", "sshAgent", "wrap", "node", "dir", "ws", "retry", "withEnv"
        }) {
            String positional = wrapperPositional.get(wrapperName);
            entries.put(wrapperName, new StepDescriptorEntry(
                    wrapperName, wrapperName, emptyTypes, empty, positional, true));
        }

        // Script atoms (sh, bat, powershell, pwsh): primary parameter `script` is a HEREDOC.
        // Seeded so the generic emitter can detect multi-line scripts even in offline tests
        // that lack plugin discovery. takesBlock=false: not block-bearing wrappers.
        Map<String, ArgKind> scriptKinds = new LinkedHashMap<>();
        scriptKinds.put("script", ArgKind.HEREDOC_STRING);
        Map<String, String> scriptTypes = new LinkedHashMap<>();
        scriptTypes.put("script", "String");
        for (String scriptStep : new String[] { "sh", "bat", "powershell", "pwsh" }) {
            boolean trim = "sh".equals(scriptStep);
            entries.put(scriptStep, new StepDescriptorEntry(
                    scriptStep, scriptStep, scriptTypes, scriptKinds, "script", false,
                    Collections.emptyMap(), trim));
        }

        // script {} step: takes a closure body whose contents are opaque Groovy source text
        // (NOT nested step calls). Modeled as bodyKind=RAW_GROOVY_BODY so the deserializer
        // captures the YAML scalar verbatim into rawBody and the emitter pastes the lines
        // straight into a `script { ... }` block. Replaces the legacy ScriptStep typed visitor.
        entries.put("script", new StepDescriptorEntry(
                "script", "script", Collections.emptyMap(), Collections.emptyMap(), null, true,
                Collections.emptyMap(), false, Collections.emptyMap(),
                Collections.emptyMap(), ArgKind.RAW_GROOVY_BODY));

        // checkout: SCM type (HeterogeneousObjectType). The literal value `scm` is the script
        // binding for the project's configured SCM, not a string. Recorded as a bare-identifier
        // value for the positional `scm` parameter so the emitter renders `checkout scm` and
        // `checkout(scm, poll: false)` rather than `checkout 'scm'`.
        Map<String, String> checkoutTypes = new LinkedHashMap<>();
        checkoutTypes.put("scm", "SCM");
        Map<String, ArgKind> checkoutKinds = new LinkedHashMap<>();
        checkoutKinds.put("scm", ArgKind.MAP);
        Map<String, Set<String>> checkoutBareIds = new LinkedHashMap<>();
        checkoutBareIds.put("scm", Set.of("scm"));
        entries.put("checkout", new StepDescriptorEntry(
                "checkout", "General SCM", checkoutTypes, checkoutKinds, "scm", false, checkoutBareIds));

        // withCredentials: bindings is a heterogeneous list (string, usernamePassword, file, ...).
        // Each YAML item is `- symbolName: {args}` and emits as `symbolName(args)`. takesBlock=true.
        // bindings is the sole positional arg; Snippetizer drops the name when only the
        // positional value is supplied, so visitGeneric collapses to `withCredentials([...])`.
        Map<String, ArgKind> wcKinds = new LinkedHashMap<>();
        wcKinds.put("bindings", ArgKind.LIST_OF_DESCRIBABLE);
        Map<String, String> wcTypes = new LinkedHashMap<>();
        wcTypes.put("bindings", "List");
        entries.put("withCredentials", new StepDescriptorEntry(
                "withCredentials", "Bind credentials to variables", wcTypes, wcKinds, "bindings", true));

        // build: parameters is a heterogeneous list (string, booleanParam, choice, ...).
        Map<String, ArgKind> buildKinds = new LinkedHashMap<>();
        buildKinds.put("parameters", ArgKind.LIST_OF_DESCRIBABLE);
        Map<String, String> buildTypes = new LinkedHashMap<>();
        buildTypes.put("parameters", "List");
        entries.put("build", new StepDescriptorEntry(
                "build", "Build a job", buildTypes, buildKinds, null, false));

        // wrap: ManagedFile-style $class wrapper. Friendly YAML key `wrapperClass:` aliases
        // to Snippetizer's `$class:` so the emitter produces `wrap([$class: 'X', ...]) {...}`.
        Map<String, String> wrapAlias = new LinkedHashMap<>();
        wrapAlias.put("wrapperClass", "$class");
        entries.put("wrap", new StepDescriptorEntry(
                "wrap", "Wrap with build wrapper",
                Collections.emptyMap(), Collections.emptyMap(), null, true,
                Collections.emptyMap(), false, wrapAlias));

        // configFileProvider: managedFiles is a HOMOGENEOUS list of `configFile(...)` items.
        // listItemSymbol provides the fixed Groovy symbol for each item.
        Map<String, ArgKind> cfpKinds = new LinkedHashMap<>();
        cfpKinds.put("managedFiles", ArgKind.LIST_OF_DESCRIBABLE);
        Map<String, String> cfpTypes = new LinkedHashMap<>();
        cfpTypes.put("managedFiles", "List");
        Map<String, String> cfpListSymbols = new LinkedHashMap<>();
        cfpListSymbols.put("managedFiles", "configFile");
        entries.put("configFileProvider", new StepDescriptorEntry(
                "configFileProvider", "Configuration file provider",
                cfpTypes, cfpKinds, "managedFiles", true,
                Collections.emptyMap(), false, Collections.emptyMap(), cfpListSymbols));

        // sshagent: positional `credentials` is a list of credential ID strings.
        // Note YAML accepts both `sshAgent` and `sshagent`; the dispatcher normalizes to canonical.
        Map<String, ArgKind> sshKinds = new LinkedHashMap<>();
        sshKinds.put("credentials", ArgKind.LIST_OF_SCALARS);
        Map<String, String> sshTypes = new LinkedHashMap<>();
        sshTypes.put("credentials", "List");
        entries.put("sshagent", new StepDescriptorEntry(
                "sshagent", "SSH Agent",
                sshTypes, sshKinds, "credentials", true));

        // withEnv: actual Jenkins step parameter is `overrides`, not `vars`. paramAlias remaps
        // the friendlier YAML key. Sole positional shorthand emits `withEnv([...]) {...}`.
        Map<String, ArgKind> envKinds = new LinkedHashMap<>();
        envKinds.put("overrides", ArgKind.LIST_OF_SCALARS);
        Map<String, String> envTypes = new LinkedHashMap<>();
        envTypes.put("overrides", "List");
        Map<String, String> envAlias = new LinkedHashMap<>();
        envAlias.put("vars", "overrides");
        entries.put("withEnv", new StepDescriptorEntry(
                "withEnv", "Set environment variables",
                envTypes, envKinds, "overrides", true,
                Collections.emptyMap(), false, envAlias));

        // withDockerRegistry: actual ctor takes one DockerRegistryEndpoint param `registry`
        // (HomogeneousObjectType). Snippetizer canonical form nests url/credentialsId under it.
        // paramAliases use dotted paths to build the nested map structure on emission.
        Map<String, String> dockerRegAlias = new LinkedHashMap<>();
        dockerRegAlias.put("url", "registry.url");
        dockerRegAlias.put("credentialsId", "registry.credentialsId");
        entries.put("withDockerRegistry", new StepDescriptorEntry(
                "withDockerRegistry", "Sets up Docker registry endpoint",
                Collections.emptyMap(), Collections.emptyMap(), null, true,
                Collections.emptyMap(), false, dockerRegAlias));

        // sleep: positional `time`, optional `unit`. Both AtomicType (SCALAR). Seeded so offline
        // tests (no DescribableModel) emit `sleep N` / `sleep(time: N, unit: 'X')` correctly.
        Map<String, String> sleepTypes = new LinkedHashMap<>();
        sleepTypes.put("time", "Number");
        sleepTypes.put("unit", "String");
        Map<String, ArgKind> sleepKinds = new LinkedHashMap<>();
        sleepKinds.put("time", ArgKind.SCALAR);
        sleepKinds.put("unit", ArgKind.SCALAR);
        entries.put("sleep", new StepDescriptorEntry(
                "sleep", "Sleep", sleepTypes, sleepKinds, "time", false));

        // error: positional `message` (String, SCALAR). Sole-positional shorthand emits
        // `error 'msg'`.
        Map<String, String> errorTypes = new LinkedHashMap<>();
        errorTypes.put("message", "String");
        Map<String, ArgKind> errorKinds = new LinkedHashMap<>();
        errorKinds.put("message", ArgKind.SCALAR);
        entries.put("error", new StepDescriptorEntry(
                "error", "Error", errorTypes, errorKinds, "message", false));

        // git: positional `url` plus optional named args. The deserializer rewrites scalar
        // shorthand `git: URL` into `{ url: URL }` so the emitter always renders the parens
        // form `git(url: '...', ...)` (matching the historical typed-visitor output).
        Map<String, String> gitTypes = new LinkedHashMap<>();
        gitTypes.put("url", "String");
        gitTypes.put("branch", "String");
        gitTypes.put("credentialsId", "String");
        gitTypes.put("changelog", "Boolean");
        gitTypes.put("poll", "Boolean");
        Map<String, ArgKind> gitKinds = new LinkedHashMap<>();
        for (String k : gitTypes.keySet()) gitKinds.put(k, ArgKind.SCALAR);
        entries.put("git", new StepDescriptorEntry(
                "git", "Git", gitTypes, gitKinds, "url", false));

        // waitUntil: block-bearing step whose closure body must return a Boolean.
        // bodyReturnsBoolean=true makes the generic emitter wrap body emission in a script
        // block that coerces the last expression value (handles common `sh returnStatus: true`
        // pattern that returns Integer instead of Boolean).
        Map<String, String> waitUntilTypes = new LinkedHashMap<>();
        waitUntilTypes.put("initialRecurrencePeriod", "Long");
        waitUntilTypes.put("quiet", "Boolean");
        Map<String, ArgKind> waitUntilKinds = new LinkedHashMap<>();
        waitUntilKinds.put("initialRecurrencePeriod", ArgKind.SCALAR);
        waitUntilKinds.put("quiet", ArgKind.SCALAR);
        entries.put("waitUntil", new StepDescriptorEntry(
                "waitUntil", "Wait for condition",
                waitUntilTypes, waitUntilKinds, null, true,
                Collections.emptyMap(), false, Collections.emptyMap(),
                Collections.emptyMap(), ArgKind.CLOSURE_BODY, true));
    }

    /**
     * Forces a full refresh of the registry.  Called by the ExtensionList
     * change listener when plugins are added or removed at runtime.
     */
    public synchronized void refresh() {
        entries.clear();
        try {
            seedBuiltIn();
            populateFromJenkinsStepDescriptors();
            populateFromSymbolDescriptors();
            populateFromYamlStepDescriptors();
        } catch (Throwable t) {
            // Guard - outside Jenkins context
        }
        lastFingerprint = computePluginFingerprint();
    }

    /**
     * Cheap stale-detection fingerprint: the count of installed plugins on the
     * controller. Plugin install / uninstall flips this immediately. Returns -1
     * outside a JenkinsRule (sentinel meaning "never stale").
     */
    private static long computePluginFingerprint() {
        try {
            Class<?> jenkinsClass = Class.forName("jenkins.model.Jenkins");
            Object jenkins = jenkinsClass.getMethod("get").invoke(null);
            if (jenkins == null) return -1L;
            Object pm = jenkinsClass.getMethod("getPluginManager").invoke(jenkins);
            Object plugins = pm.getClass().getMethod("getPlugins").invoke(pm);
            return ((java.util.Collection<?>) plugins).size();
        } catch (Throwable ignored) {
            return -1L;
        }
    }

    private volatile long lastFingerprint = -1L;

    /**
     * Refreshes the registry if the plugin set on the controller has changed
     * since the last refresh. Cheap (one PluginManager lookup); safe to call
     * on every {@code GET /pipeline-yaml/schema} request. Returns true if
     * a refresh actually happened.
     *
     * <p>This is the safety net for cases where {@code ExtensionList<StepDescriptor>}
     * change events are NOT propagated by Jenkins on dynamic plugin install
     * (notably for plugins that contribute steps only via MetaStep + {@code @Symbol}
     * adapters rather than registering a real {@code StepDescriptor}).
     */
    public boolean refreshIfStale() {
        ensureInitialized();
        long current = computePluginFingerprint();
        if (current < 0) return false;
        if (current != lastFingerprint) {
            refresh();
            return true;
        }
        return false;
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private void populateFromJenkinsStepDescriptors() throws Exception {
        Class<?> stepDescriptorClass = Class.forName("org.jenkinsci.plugins.workflow.steps.StepDescriptor");
        Object list = stepDescriptorClass.getMethod("all").invoke(null);
        Iterable<?> descriptors = (Iterable<?>) list;
        // DescribableModel is the canonical way Jenkins introspects @DataBoundConstructor /
        // @DataBoundSetter parameters. Loaded reflectively so the plugin compiles even when
        // structs is not on the classpath.
        Class<?> describableModelClass = null;
        try {
            describableModelClass = Class.forName("org.jenkinsci.plugins.structs.describable.DescribableModel");
        } catch (ClassNotFoundException ignored) {}

        for (Object descriptor : descriptors) {
            try {
                String functionName = (String) stepDescriptorClass.getMethod("getFunctionName").invoke(descriptor);
                if (functionName == null) continue;
                String displayName  = (String) stepDescriptorClass.getMethod("getDisplayName").invoke(descriptor);
                // Descriptor.clazz is a public final field on hudson.model.Descriptor; access it
                // directly rather than as a method call.
                Class<?> stepClass  = (Class<?>) stepDescriptorClass.getField("clazz").get(descriptor);
                boolean takesBlock  = false;
                try {
                    takesBlock = (Boolean) stepDescriptorClass.getMethod("takesImplicitBlockArgument").invoke(descriptor);
                } catch (Throwable ignored) {}

                Map<String, String> params = new LinkedHashMap<>();
                Map<String, ArgKind> kinds  = new LinkedHashMap<>();
                String positional = null;

                if (describableModelClass != null && stepClass != null) {
                    try {
                        Object model = describableModelClass.getMethod("of", Class.class).invoke(null, stepClass);
                        Iterable<?> modelParams = (Iterable<?>) describableModelClass.getMethod("getParameters").invoke(model);
                        Class<?> paramClass = Class.forName("org.jenkinsci.plugins.structs.describable.DescribableParameter");
                        for (Object p : modelParams) {
                            String paramName = (String) paramClass.getMethod("getName").invoke(p);
                            Object type = paramClass.getMethod("getType").invoke(p);
                            params.put(paramName, simpleTypeName(type));
                            kinds.put(paramName, mapParameterTypeToArgKind(type));
                        }
                        try {
                            Object soleRequired = describableModelClass.getMethod("getSoleRequiredParameter").invoke(model);
                            if (soleRequired != null) {
                                positional = (String) paramClass.getMethod("getName").invoke(soleRequired);
                            }
                        } catch (Throwable ignored) {}
                    } catch (Throwable ignored) {
                        // Step has no DescribableModel (e.g. uses StepDescriptor.argumentsToMap).
                        // Leave params empty - converter falls back to the unknown-shape branch.
                    }
                }

                StepDescriptorEntry discovered = new StepDescriptorEntry(
                        functionName, displayName, params, kinds, positional, takesBlock);
                StepDescriptorEntry seeded = entries.get(functionName);
                // If the seed already carries curated metadata (paramAliases, listItemSymbols,
                // bareIdentifierValues, positionalArgName) that DescribableModel cannot infer,
                // preserve it; otherwise just store the discovered entry.
                entries.put(functionName,
                        seeded != null ? seeded.mergeWithDiscovered(discovered) : discovered);
            } catch (Throwable ignored) {
                // Skip individual descriptors that fail reflection
            }
        }
    }

    /**
     * Maps a {@code DescribableParameter.getType()} (a {@code ParameterType} instance) to an {@link ArgKind}.
     * Uses simple-name reflection so the registry does not require structs at compile time.
     */
    private static ArgKind mapParameterTypeToArgKind(Object parameterType) {
        if (parameterType == null) return ArgKind.UNKNOWN;
        String simpleName = parameterType.getClass().getSimpleName();
        switch (simpleName) {
            case "AtomicType":
            case "EnumType":
                return ArgKind.SCALAR;
            case "ArrayType":
                // Element type tells us scalar list vs map list; introspect via reflection.
                try {
                    Object elementType = parameterType.getClass().getMethod("getElementType").invoke(parameterType);
                    String elemSimple = elementType.getClass().getSimpleName();
                    if ("AtomicType".equals(elemSimple) || "EnumType".equals(elemSimple)) {
                        return ArgKind.LIST_OF_SCALARS;
                    }
                } catch (Throwable ignored) {}
                return ArgKind.LIST_OF_MAPS;
            case "HomogeneousObjectType":
            case "HeterogeneousObjectType":
                return ArgKind.MAP;
            default:
                return ArgKind.UNKNOWN;
        }
    }

    private static String simpleTypeName(Object parameterType) {
        if (parameterType == null) return "";
        try {
            Object actualClass = parameterType.getClass().getMethod("getActualType").invoke(parameterType);
            if (actualClass instanceof Class<?>) return ((Class<?>) actualClass).getSimpleName();
        } catch (Throwable ignored) {}
        return parameterType.getClass().getSimpleName();
    }

    /**
     * Discovers MetaStep-adapted plugin extensions via {@code @Symbol} so legacy extension
     * points (Recorder/Notifier/Publisher/Builder/SimpleBuildStep/SimpleBuildWrapper) appear
     * in the registry as ordinary pipeline steps. The Pipeline runtime adapts these to step
     * calls via {@code MetaStep}; the YAML side mirrors that.
     *
     * Generic discovery (NOT per-step branches): for each {@code Descriptor} whose target
     * class extends a known adapter base, read invocation names from {@code @Symbol} on the
     * Descriptor and register one entry per symbol. Parameters/kinds come from
     * {@code DescribableModel} on the target class - same code path as
     * {@link #populateFromJenkinsStepDescriptors}.
     *
     * Adapter base -> takesBlock (probed in priority order so block wrappers win):
     *  - jenkins.tasks.SimpleBuildWrapper / hudson.tasks.BuildWrapper -> true
     *  - jenkins.tasks.SimpleBuildStep / hudson.tasks.Builder         -> false
     *  - hudson.tasks.Recorder / Notifier / Publisher                  -> false
     *
     * Anything already in {@code entries} (curated seed or a real StepDescriptor) wins via
     * {@code mergeWithDiscovered}; this source is purely additive coverage for plugins like
     * ws-cleanup, ansicolor, timestamper, junit, htmlpublisher whose authors did not write
     * a StepDescriptor.
     */
    @SuppressWarnings("unchecked")
    private void populateFromSymbolDescriptors() throws Exception {
        Class<?> jenkinsClass;
        Object jenkins;
        Class<?> descriptorClass;
        try {
            jenkinsClass = Class.forName("jenkins.model.Jenkins");
            jenkins = jenkinsClass.getMethod("get").invoke(null);
            if (jenkins == null) return;
            descriptorClass = Class.forName("hudson.model.Descriptor");
        } catch (ClassNotFoundException notInsideJenkins) {
            return;
        }

        Class<? extends java.lang.annotation.Annotation> symbolAnno;
        try {
            symbolAnno = (Class<? extends java.lang.annotation.Annotation>) Class.forName("org.jenkinsci.Symbol");
        } catch (ClassNotFoundException ignored) {
            return; // structs not on classpath
        }
        Class<?> describableModelClass = null;
        try {
            describableModelClass = Class.forName("org.jenkinsci.plugins.structs.describable.DescribableModel");
        } catch (ClassNotFoundException ignored) {}

        // Adapter base FQCN -> takesBlock. Order matters: first match wins.
        Map<String, Boolean> adapterBases = new LinkedHashMap<>();
        adapterBases.put("jenkins.tasks.SimpleBuildWrapper", true);
        adapterBases.put("hudson.tasks.BuildWrapper",        true);
        adapterBases.put("jenkins.tasks.SimpleBuildStep",   false);
        adapterBases.put("hudson.tasks.Builder",            false);
        adapterBases.put("hudson.tasks.Recorder",           false);
        adapterBases.put("hudson.tasks.Notifier",           false);
        adapterBases.put("hudson.tasks.Publisher",          false);
        Map<Class<?>, Boolean> resolved = new LinkedHashMap<>();
        for (var e : adapterBases.entrySet()) {
            try { resolved.put(Class.forName(e.getKey()), e.getValue()); }
            catch (ClassNotFoundException ignored) {}
        }
        if (resolved.isEmpty()) return;

        Object allDescriptors;
        try {
            // ExtensionList.lookup(Descriptor.class) returns every Descriptor in Jenkins.
            // hudson.model.Descriptor has no static all() method.
            Class<?> extensionListClass = Class.forName("hudson.ExtensionList");
            allDescriptors = extensionListClass.getMethod("lookup", Class.class)
                    .invoke(null, descriptorClass);
        } catch (Throwable t) { return; }
        if (!(allDescriptors instanceof Iterable<?>)) return;

        java.lang.reflect.Method valueMethod = symbolAnno.getMethod("value");
        for (Object descriptor : (Iterable<?>) allDescriptors) {
            try {
                Class<?> targetClass = (Class<?>) descriptorClass.getField("clazz").get(descriptor);
                if (targetClass == null) continue;

                Boolean takesBlock = null;
                for (var entry : resolved.entrySet()) {
                    if (entry.getKey().isAssignableFrom(targetClass)) {
                        takesBlock = entry.getValue();
                        break;
                    }
                }
                if (takesBlock == null) continue;

                java.lang.annotation.Annotation symbol = descriptor.getClass().getAnnotation(symbolAnno);
                if (symbol == null) symbol = targetClass.getAnnotation(symbolAnno);
                if (symbol == null) continue;
                String[] symbols = (String[]) valueMethod.invoke(symbol);
                if (symbols == null || symbols.length == 0) continue;

                String displayName;
                try { displayName = (String) descriptorClass.getMethod("getDisplayName").invoke(descriptor); }
                catch (Throwable ignored) { displayName = symbols[0]; }

                Map<String, String> params = new LinkedHashMap<>();
                Map<String, ArgKind> kinds  = new LinkedHashMap<>();
                String positional = null;
                if (describableModelClass != null) {
                    try {
                        Object model = describableModelClass.getMethod("of", Class.class).invoke(null, targetClass);
                        Iterable<?> modelParams = (Iterable<?>) describableModelClass.getMethod("getParameters").invoke(model);
                        Class<?> paramClass = Class.forName("org.jenkinsci.plugins.structs.describable.DescribableParameter");
                        for (Object p : modelParams) {
                            String paramName = (String) paramClass.getMethod("getName").invoke(p);
                            Object type = paramClass.getMethod("getType").invoke(p);
                            params.put(paramName, simpleTypeName(type));
                            kinds.put(paramName, mapParameterTypeToArgKind(type));
                        }
                        try {
                            Object soleRequired = describableModelClass.getMethod("getSoleRequiredParameter").invoke(model);
                            if (soleRequired != null) {
                                positional = (String) paramClass.getMethod("getName").invoke(soleRequired);
                            }
                        } catch (Throwable ignored) {}
                    } catch (Throwable ignored) {}
                }

                for (String symbolName : symbols) {
                    if (symbolName == null || symbolName.isEmpty()) continue;
                    StepDescriptorEntry discovered = new StepDescriptorEntry(
                            symbolName, displayName, params, kinds, positional, takesBlock);
                    StepDescriptorEntry existing = entries.get(symbolName);
                    if (existing == null) {
                        entries.put(symbolName, discovered);
                    } else {
                        // Real StepDescriptor or curated seed wins; merge to fill UNKNOWN slots.
                        entries.put(symbolName, existing.mergeWithDiscovered(discovered));
                    }
                }
            } catch (Throwable ignored) {
                // Skip individual descriptors that fail reflection
            }
        }
    }

    /**
     * Loads {@link YamlStepDescriptor} implementations registered via Jenkins
     * extension points.  These override auto-discovered entries for the same
     * function name, giving richer type metadata.
     */
    @SuppressWarnings("unchecked")
    private void populateFromYamlStepDescriptors() throws Exception {
        try {
            Class<?> extensionListClass = Class.forName("hudson.ExtensionList");
            Class<?> jenkinsClass = Class.forName("jenkins.model.Jenkins");
            Object jenkins = jenkinsClass.getMethod("get").invoke(null);
            if (jenkins == null) return;
            Object extList = jenkinsClass.getMethod("getExtensionList", Class.class)
                    .invoke(jenkins, YamlStepDescriptor.class);
            Iterable<?> descriptors = (Iterable<?>) extList;
            for (Object obj : descriptors) {
                if (obj instanceof YamlStepDescriptor) {
                    YamlStepDescriptor ysd = (YamlStepDescriptor) obj;
                    Map<String, String> params = new LinkedHashMap<>();
                    Map<String, ArgKind> kinds = new LinkedHashMap<>(ysd.getArgKinds());
                    for (Map.Entry<String, Class<?>> e : ysd.getParamTypes().entrySet()) {
                        params.put(e.getKey(), e.getValue().getSimpleName());
                        kinds.putIfAbsent(e.getKey(), ArgKind.UNKNOWN);
                    }
                    entries.put(ysd.getFunctionName(),
                            new StepDescriptorEntry(ysd.getFunctionName(), ysd.getDisplayName(),
                                    params, kinds, ysd.getPrimaryParamName(), ysd.takesBlock()));
                }
            }
        } catch (ClassNotFoundException ignored) {
            // Not running inside Jenkins - skip
        }
    }

    /**
     * Registers a change listener on the {@code StepDescriptor} ExtensionList
     * so that the registry is refreshed when plugins are installed or removed.
     */
    @SuppressWarnings("unchecked")
    private void registerExtensionListListener() {
        try {
            Class<?> jenkinsClass = Class.forName("jenkins.model.Jenkins");
            Object jenkins = jenkinsClass.getMethod("get").invoke(null);
            if (jenkins == null) return;
            Class<?> stepDescriptorClass = Class.forName("org.jenkinsci.plugins.workflow.steps.StepDescriptor");
            Object extList = jenkinsClass.getMethod("getExtensionList", Class.class)
                    .invoke(jenkins, stepDescriptorClass);

            // ExtensionList has addListener(ExtensionListListener)
            Class<?> listenerClass = Class.forName("hudson.ExtensionList$ExtensionListListener");
            // Create a dynamic proxy that calls refresh() on change
            java.lang.reflect.InvocationHandler handler = (proxy, method, args) -> {
                if ("onChange".equals(method.getName())) {
                    refresh();
                }
                return null;
            };
            Object proxy = java.lang.reflect.Proxy.newProxyInstance(
                    listenerClass.getClassLoader(),
                    new Class<?>[]{listenerClass},
                    handler
            );
            extList.getClass().getMethod("addListener", listenerClass).invoke(extList, proxy);
        } catch (Throwable ignored) {
            // If the listener API is not available or we're outside Jenkins, skip
        }
    }

    // -----------------------------------------------------------------------
    // Type coercion
    // -----------------------------------------------------------------------

    /**
     * Coerces a raw YAML value (String/Integer/Boolean/List/Map) to the
     * Java type indicated by {@code targetTypeName}.  Falls back to the
     * original value when coercion is not applicable.
     *
     * @param yamlValue      the value as parsed from YAML (never null)
     * @param targetTypeName simple type name from {@link StepDescriptorEntry#getParameters()}
     * @return the coerced value, or {@code yamlValue} unchanged
     */
    public static Object coerce(Object yamlValue, String targetTypeName) {
        if (yamlValue == null || targetTypeName == null) return yamlValue;
        try {
            switch (targetTypeName) {
                case "String":
                    return yamlValue.toString();
                case "int":
                case "Integer":
                    if (yamlValue instanceof Number) return ((Number) yamlValue).intValue();
                    return Integer.parseInt(yamlValue.toString());
                case "long":
                case "Long":
                    if (yamlValue instanceof Number) return ((Number) yamlValue).longValue();
                    return Long.parseLong(yamlValue.toString());
                case "boolean":
                case "Boolean":
                    if (yamlValue instanceof Boolean) return yamlValue;
                    String s = yamlValue.toString().toLowerCase();
                    return "true".equals(s) || "yes".equals(s) || "1".equals(s);
                default:
                    return yamlValue;
            }
        } catch (NumberFormatException e) {
            return yamlValue; // Return original on coercion failure
        }
    }

    // -----------------------------------------------------------------------
    // Entry type
    // -----------------------------------------------------------------------

    /**
     * Lightweight metadata record for a single step.
     * Drives the generic generator + converter paths.
     */
    public static final class StepDescriptorEntry {
        private final String functionName;
        private final String displayName;
        /** Parameter name -> Java type simple name (best-effort). May be empty. */
        private final Map<String, String> parameters;
        /** Parameter name -> ArgKind. Same key set as {@link #parameters}. */
        private final Map<String, ArgKind> argKinds;
        /** Single positional / primary parameter name, or {@code null}. */
        private final String positionalArgName;
        /** {@code true} when the step takes a closure body of nested steps. */
        private final boolean takesBlock;
        /**
         * Per-parameter set of String values that, when matched, must be emitted as bare Groovy
         * identifiers rather than quoted strings. Powers idioms like {@code checkout scm} where
         * {@code scm} refers to a script binding, not a literal. Empty for ordinary steps.
         */
        private final Map<String, Set<String>> bareIdentifierValues;
        /**
         * When {@code true}, captured output ({@code as: NAME}) gets {@code .trim()} appended
         * if the step args include {@code returnStdout: true}. Conventionally enabled for
         * {@code sh} only; other shell atoms preserve raw output (CRLF semantics).
         */
        private final boolean autoTrimReturnStdout;
        /**
         * YAML param name -> Groovy param name remap applied by the generic emitter before
         * argument rendering. Lets the YAML schema use friendly names (e.g. {@code wrapperClass})
         * while emitting the Snippetizer-canonical name (e.g. {@code $class}).
         */
        private final Map<String, String> paramAliases;
        /**
         * For LIST_OF_DESCRIBABLE params whose YAML items are HOMOGENEOUS (no per-item symbol
         * key), maps the param name to the fixed Groovy symbol used to wrap each item.
         * Example: {@code configFileProvider.managedFiles -> "configFile"} so YAML
         * {@code - fileId: x} renders as Groovy {@code configFile(fileId: 'x')}.
         */
        private final Map<String, String> listItemSymbols;
        /**
         * Kind of the implicit closure body when {@link #takesBlock} is true.
         * Defaults to {@link ArgKind#CLOSURE_BODY} (nested step calls). Set to
         * {@link ArgKind#RAW_GROOVY_BODY} for steps like {@code script {}} whose body is
         * opaque Groovy source text rather than a step list. Ignored when {@code takesBlock}
         * is false.
         */
        private final ArgKind bodyKind;
        /**
         * When {@code true}, the implicit closure body must return a {@code Boolean}.
         * The generic emitter wraps body emission in a script block that captures the last
         * expression value and coerces it: {@code Boolean} -> as-is; {@code Number} -> 0 means
         * true; {@code null}/{@code false} -> false; anything else -> true. Steps like
         * {@code waitUntil} require this because the underlying Jenkins implementation casts
         * the closure return to {@code Boolean} (workflow-basic-steps WaitForConditionStep).
         * Common YAML idioms like {@code sh: { returnStatus: true }} return {@code Integer},
         * which would otherwise throw {@code ClassCastException} at runtime.
         */
        private final boolean bodyReturnsBoolean;

        public StepDescriptorEntry(String functionName, String displayName, Map<String, String> parameters) {
            this(functionName, displayName, parameters, Collections.emptyMap(), null, false, Collections.emptyMap(), false, Collections.emptyMap());
        }

        public StepDescriptorEntry(String functionName,
                                   String displayName,
                                   Map<String, String> parameters,
                                   Map<String, ArgKind> argKinds,
                                   String positionalArgName,
                                   boolean takesBlock) {
            this(functionName, displayName, parameters, argKinds, positionalArgName, takesBlock, Collections.emptyMap(), false, Collections.emptyMap());
        }

        public StepDescriptorEntry(String functionName,
                                   String displayName,
                                   Map<String, String> parameters,
                                   Map<String, ArgKind> argKinds,
                                   String positionalArgName,
                                   boolean takesBlock,
                                   Map<String, Set<String>> bareIdentifierValues) {
            this(functionName, displayName, parameters, argKinds, positionalArgName, takesBlock, bareIdentifierValues, false, Collections.emptyMap());
        }

        public StepDescriptorEntry(String functionName,
                                   String displayName,
                                   Map<String, String> parameters,
                                   Map<String, ArgKind> argKinds,
                                   String positionalArgName,
                                   boolean takesBlock,
                                   Map<String, Set<String>> bareIdentifierValues,
                                   boolean autoTrimReturnStdout) {
            this(functionName, displayName, parameters, argKinds, positionalArgName, takesBlock, bareIdentifierValues, autoTrimReturnStdout, Collections.emptyMap());
        }

        public StepDescriptorEntry(String functionName,
                                   String displayName,
                                   Map<String, String> parameters,
                                   Map<String, ArgKind> argKinds,
                                   String positionalArgName,
                                   boolean takesBlock,
                                   Map<String, Set<String>> bareIdentifierValues,
                                   boolean autoTrimReturnStdout,
                                   Map<String, String> paramAliases) {
            this(functionName, displayName, parameters, argKinds, positionalArgName, takesBlock, bareIdentifierValues, autoTrimReturnStdout, paramAliases, Collections.emptyMap());
        }

        public StepDescriptorEntry(String functionName,
                                   String displayName,
                                   Map<String, String> parameters,
                                   Map<String, ArgKind> argKinds,
                                   String positionalArgName,
                                   boolean takesBlock,
                                   Map<String, Set<String>> bareIdentifierValues,
                                   boolean autoTrimReturnStdout,
                                   Map<String, String> paramAliases,
                                   Map<String, String> listItemSymbols) {
            this(functionName, displayName, parameters, argKinds, positionalArgName, takesBlock,
                    bareIdentifierValues, autoTrimReturnStdout, paramAliases, listItemSymbols, ArgKind.CLOSURE_BODY);
        }

        public StepDescriptorEntry(String functionName,
                                   String displayName,
                                   Map<String, String> parameters,
                                   Map<String, ArgKind> argKinds,
                                   String positionalArgName,
                                   boolean takesBlock,
                                   Map<String, Set<String>> bareIdentifierValues,
                                   boolean autoTrimReturnStdout,
                                   Map<String, String> paramAliases,
                                   Map<String, String> listItemSymbols,
                                   ArgKind bodyKind) {
            this(functionName, displayName, parameters, argKinds, positionalArgName, takesBlock,
                    bareIdentifierValues, autoTrimReturnStdout, paramAliases, listItemSymbols, bodyKind, false);
        }

        public StepDescriptorEntry(String functionName,
                                   String displayName,
                                   Map<String, String> parameters,
                                   Map<String, ArgKind> argKinds,
                                   String positionalArgName,
                                   boolean takesBlock,
                                   Map<String, Set<String>> bareIdentifierValues,
                                   boolean autoTrimReturnStdout,
                                   Map<String, String> paramAliases,
                                   Map<String, String> listItemSymbols,
                                   ArgKind bodyKind,
                                   boolean bodyReturnsBoolean) {
            this.functionName = functionName;
            this.displayName  = displayName;
            this.parameters   = Collections.unmodifiableMap(parameters);
            this.argKinds     = Collections.unmodifiableMap(argKinds);
            this.positionalArgName = positionalArgName;
            this.takesBlock   = takesBlock;
            this.bareIdentifierValues = Collections.unmodifiableMap(bareIdentifierValues);
            this.autoTrimReturnStdout = autoTrimReturnStdout;
            this.paramAliases = Collections.unmodifiableMap(paramAliases);
            this.listItemSymbols = Collections.unmodifiableMap(listItemSymbols);
            this.bodyKind = bodyKind != null ? bodyKind : ArgKind.CLOSURE_BODY;
            this.bodyReturnsBoolean = bodyReturnsBoolean;
        }

        public String getFunctionName() { return functionName; }
        public String getDisplayName()  { return displayName; }
        public Map<String, String> getParameters() { return parameters; }
        public Map<String, ArgKind> getArgKinds() { return argKinds; }
        public ArgKind getArgKind(String paramName) {
            return argKinds.getOrDefault(paramName, ArgKind.UNKNOWN);
        }
        public String getPositionalArgName() { return positionalArgName; }
        public boolean takesBlock() { return takesBlock; }

        /**
         * Returns {@code true} when the given value for the given parameter must be emitted as a
         * bare Groovy identifier (e.g. {@code checkout scm} where {@code scm} is the script
         * binding, not a string literal). Driven by registry data, not per-step branches.
         */
        public boolean isBareIdentifier(String paramName, Object value) {
            if (paramName == null || !(value instanceof String s)) return false;
            Set<String> allowed = bareIdentifierValues.get(paramName);
            return allowed != null && allowed.contains(s);
        }

        /** See {@link #autoTrimReturnStdout}. */
        public boolean autoTrimReturnStdout() { return autoTrimReturnStdout; }

        /** See {@link #paramAliases}. */
        public Map<String, String> getParamAliases() { return paramAliases; }

        /** See {@link #listItemSymbols}. */
        public String getListItemSymbol(String paramName) { return listItemSymbols.get(paramName); }

        /** See {@link #listItemSymbols}. The full map (read-only). */
        public Map<String, String> getListItemSymbols() { return listItemSymbols; }

        /** See {@link #bareIdentifierValues}. The full map (read-only). */
        public Map<String, Set<String>> getBareIdentifierValues() { return bareIdentifierValues; }

        /** See {@link #bodyKind}. */
        public ArgKind getBodyKind() { return bodyKind; }

        /** See {@link #bodyReturnsBoolean}. */
        public boolean bodyReturnsBoolean() { return bodyReturnsBoolean; }

        /**
         * Returns a new entry that overlays {@code discovered} on top of this seeded entry.
         * Discovered Jackson/DescribableModel data fills in {@code parameters} and any
         * {@code argKinds} the seed left UNKNOWN, while curated metadata that
         * {@code DescribableModel} cannot infer (paramAliases, listItemSymbols,
         * bareIdentifierValues, takesBlock, positionalArgName, autoTrimReturnStdout)
         * is preserved from the seed. Used by {@link StepRegistry#populateFromJenkinsStepDescriptors}
         * to avoid losing seeded shape data when live discovery overlays.
         */
        StepDescriptorEntry mergeWithDiscovered(StepDescriptorEntry discovered) {
            Map<String, String> mergedParams = new LinkedHashMap<>(discovered.parameters);
            for (Map.Entry<String, String> e : this.parameters.entrySet()) {
                mergedParams.putIfAbsent(e.getKey(), e.getValue());
            }
            Map<String, ArgKind> mergedKinds = new LinkedHashMap<>(discovered.argKinds);
            for (Map.Entry<String, ArgKind> e : this.argKinds.entrySet()) {
                if (e.getValue() != ArgKind.UNKNOWN) {
                    mergedKinds.put(e.getKey(), e.getValue());
                }
            }
            String mergedPositional = this.positionalArgName != null
                    ? this.positionalArgName : discovered.positionalArgName;
            boolean mergedTakesBlock = this.takesBlock || discovered.takesBlock;
            String mergedDisplayName = (discovered.displayName != null && !discovered.displayName.isEmpty())
                    ? discovered.displayName : this.displayName;
            return new StepDescriptorEntry(
                    this.functionName,
                    mergedDisplayName,
                    mergedParams,
                    mergedKinds,
                    mergedPositional,
                    mergedTakesBlock,
                    this.bareIdentifierValues,
                    this.autoTrimReturnStdout,
                    this.paramAliases,
                    this.listItemSymbols,
                    this.bodyKind,
                    this.bodyReturnsBoolean);
        }

        @Override public String toString() {
            return "StepDescriptorEntry{fn='" + functionName + "', params=" + parameters.keySet()
                    + (positionalArgName != null ? ", positional='" + positionalArgName + "'" : "")
                    + (takesBlock ? ", block=true" : "") + "}";
        }
    }
}
