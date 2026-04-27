package io.jenkins.plugins.pipeline.yaml.registry;

import java.util.Collections;
import java.util.Map;

/**
 * Extension point that plugin authors can implement to provide richer YAML
 * schema information for their steps.
 *
 * Implementations are discovered via the standard Jenkins extension mechanism
 * (annotated with {@code @Extension}).  The {@link StepRegistry} picks them
 * up alongside the auto-discovered {@code StepDescriptor} entries, giving
 * them priority over the generic reflection-based metadata.
 *
 * Minimal implementation:
 * <pre>
 * {@literal @}Extension
 * public class MyStepYamlDescriptor extends YamlStepDescriptor {
 *     {@literal @}Override public String getFunctionName() { return "myStep"; }
 *
 *     {@literal @}Override public Map&lt;String, Class&lt;?&gt;&gt; getParamTypes() {
 *         Map&lt;String, Class&lt;?&gt;&gt; m = new LinkedHashMap&lt;&gt;();
 *         m.put("url",      String.class);
 *         m.put("timeout",  Integer.class);
 *         m.put("failFast", Boolean.class);
 *         return m;
 *     }
 * }
 * </pre>
 */
public abstract class YamlStepDescriptor {

    /**
     * The Groovy function name used to call this step in Jenkinsfiles.
     * Must match {@code StepDescriptor.getFunctionName()}.
     */
    public abstract String getFunctionName();

    /**
     * Human-readable display name shown in IDE completion and validation errors.
     * Defaults to {@link #getFunctionName()}.
     */
    public String getDisplayName() {
        return getFunctionName();
    }

    /**
     * Ordered map of parameter name to expected Java type.
     * Used for type coercion when parsing YAML values and for schema generation.
     * Return an empty map when no extra metadata is available.
     */
    public Map<String, Class<?>> getParamTypes() {
        return Collections.emptyMap();
    }

    /**
     * The primary (non-named) parameter name, if the step has one.
     * When this is non-null, a YAML string value is treated as that parameter.
     * Example: {@code sh: 'echo hello'} uses primary param {@code "script"}.
     */
    public String getPrimaryParamName() {
        return null;
    }

    /**
     * Whether this step accepts nested step blocks.
     * Defaults to {@code false}.
     */
    public boolean takesBlock() {
        return false;
    }

    /**
     * Per-parameter {@link ArgKind} hints. When unset for a parameter, the registry
     * defaults to {@link ArgKind#UNKNOWN}. Override this to drive the generic
     * generator/converter paths without writing a typed visitor.
     */
    public Map<String, ArgKind> getArgKinds() {
        return Collections.emptyMap();
    }
}
