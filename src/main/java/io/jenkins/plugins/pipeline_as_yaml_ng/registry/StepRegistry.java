package io.jenkins.plugins.pipeline_as_yaml_ng.registry;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Provides metadata about Jenkins pipeline steps that are available at runtime.
 *
 * In a live Jenkins instance the registry is populated by querying
 * {@code StepDescriptor.all()} through reflection so that the plugin remains
 * compilable without requiring the full step-api on the classpath.  Outside
 * Jenkins (e.g. unit tests) the registry is empty and the generator falls
 * back to the best-effort {@link io.jenkins.plugins.pipeline_as_yaml_ng.model.step.generic.GenericStep}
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

    // -----------------------------------------------------------------------
    // Initialization
    // -----------------------------------------------------------------------

    private void ensureInitialized() {
        if (initialized) return;
        synchronized (this) {
            if (initialized) return;
            try {
                populateFromJenkinsStepDescriptors();
                populateFromYamlStepDescriptors();
                registerExtensionListListener();
            } catch (Throwable t) {
                // Outside Jenkins or reflection not available - stay empty.
            }
            initialized = true;
        }
    }

    /**
     * Forces a full refresh of the registry.  Called by the ExtensionList
     * change listener when plugins are added or removed at runtime.
     */
    public synchronized void refresh() {
        entries.clear();
        try {
            populateFromJenkinsStepDescriptors();
            populateFromYamlStepDescriptors();
        } catch (Throwable t) {
            // Guard - outside Jenkins context
        }
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private void populateFromJenkinsStepDescriptors() throws Exception {
        Class<?> stepDescriptorClass = Class.forName("org.jenkinsci.plugins.workflow.steps.StepDescriptor");
        // StepDescriptor.all() returns an ExtensionList<StepDescriptor>
        Object list = stepDescriptorClass.getMethod("all").invoke(null);
        Iterable<?> descriptors = (Iterable<?>) list;
        for (Object descriptor : descriptors) {
            try {
                String functionName = (String) stepDescriptorClass.getMethod("getFunctionName").invoke(descriptor);
                String displayName  = (String) stepDescriptorClass.getMethod("getDisplayName").invoke(descriptor);

                // getFillContextParameters returns Set<Class<?>> - we map each class's simple name
                Object paramSet = stepDescriptorClass.getMethod("getFillContextParameters").invoke(descriptor);
                Map<String, String> params = new LinkedHashMap<>();
                try {
                    // getRequiredContext() and getFillContextParameters() tell us which context params exist;
                    // for parameter introspection we use DescribableModel if available.
                    Class<?> describableModelClass = Class.forName("org.jenkins.ui.symbol.DescribableModel");
                    // DescribableModel is not universally available; guard with try/catch
                } catch (ClassNotFoundException ignored) {}

                // Simpler: expose function name + display name without deep parameter inspection
                entries.put(functionName, new StepDescriptorEntry(functionName, displayName, params));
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
                    for (Map.Entry<String, Class<?>> e : ysd.getParamTypes().entrySet()) {
                        params.put(e.getKey(), e.getValue().getSimpleName());
                    }
                    entries.put(ysd.getFunctionName(),
                            new StepDescriptorEntry(ysd.getFunctionName(), ysd.getDisplayName(), params));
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
     */
    public static final class StepDescriptorEntry {
        private final String functionName;
        private final String displayName;
        /** Parameter name -> Java type simple name (best-effort). May be empty. */
        private final Map<String, String> parameters;

        public StepDescriptorEntry(String functionName, String displayName, Map<String, String> parameters) {
            this.functionName = functionName;
            this.displayName  = displayName;
            this.parameters   = Collections.unmodifiableMap(parameters);
        }

        public String getFunctionName() { return functionName; }
        public String getDisplayName()  { return displayName; }
        public Map<String, String> getParameters() { return parameters; }

        @Override public String toString() {
            return "StepDescriptorEntry{fn='" + functionName + "', params=" + parameters.keySet() + "}";
        }
    }
}
