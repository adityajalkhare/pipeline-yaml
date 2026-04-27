package io.jenkins.plugins.pipeline.yaml.registry;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import io.jenkins.plugins.pipeline.yaml.model.step.Step;

/**
 * Generic representation of a step invocation, decoupled from any typed model class.
 *
 * Both the generic generator path and the generic converter path operate on this type
 * so they never need to know the concrete step name. Field shapes are interpreted via
 * the matching {@link StepRegistry.StepDescriptorEntry}.
 */
public final class StepArgs {

    /** YAML key / Groovy function name. Required. */
    public final String name;

    /** Named arguments in declared order. Values are POJOs (String, Number, Boolean, List, Map). */
    public final LinkedHashMap<String, Object> named = new LinkedHashMap<>();

    /**
     * Positional shorthand value, used when the step accepts a single primary parameter
     * and the caller wrote {@code stepName 'value'} instead of {@code stepName(param: 'value')}.
     * {@code null} when no positional form is in play.
     */
    private Object positional;

    /**
     * Closure body of nested steps when the step takes a block argument (wrappers,
     * control flow). {@code null} when the step has no body.
     */
    private List<Step> body;

    public StepArgs(String name) {
        this.name = name;
    }

    public StepArgs put(String key, Object value) {
        named.put(key, value);
        return this;
    }

    public StepArgs withPositional(Object value) {
        this.positional = value;
        return this;
    }

    public StepArgs withBody(List<Step> body) {
        this.body = body;
        return this;
    }

    public Object getPositional() { return positional; }

    public List<Step> getBody() { return body; }

    public boolean isEmpty() {
        return positional == null && named.isEmpty() && (body == null || body.isEmpty());
    }

    public Map<String, Object> getNamed() { return named; }
}
