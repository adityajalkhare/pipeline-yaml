package io.jenkins.plugins.pipeline.yaml.registry;

/**
 * Shape of a single named argument on a Jenkins pipeline step.
 *
 * Used by the generic generator + converter to render a step without
 * per-step special cases. Inferred from {@code DescribableModel} parameters
 * at runtime, or seeded explicitly by built-in entries for steps the
 * plugin has hand-modeled.
 */
public enum ArgKind {
    /** Single string / number / boolean / enum value. */
    SCALAR,
    /** Java {@code List<String>} or {@code List<Number>} - YAML sequence of scalars. */
    LIST_OF_SCALARS,
    /**
     * Java {@code List<DescribableX>} - YAML sequence of maps.
     * In Groovy: {@code key: [[k: v, ...], [k: v, ...]]}.
     */
    LIST_OF_MAPS,
    /**
     * Heterogeneous {@code List<DescribableX>} where each YAML item is a single-key map
     * keyed by the variant's {@code @Symbol} name (e.g. {@code - string: {variable: T}},
     * {@code - usernamePassword: {...}}). Emits as Groovy {@code [string(variable: 'T'),
     * usernamePassword(...)]} - typed function calls, not plain map literals.
     * Used by {@code withCredentials.bindings}, {@code build.parameters}, etc.
     */
    LIST_OF_DESCRIBABLE,
    /**
     * Java {@code Map<String, ?>} or a single nested {@code DescribableX}.
     * In Groovy: {@code key: [k: v, ...]}.
     */
    MAP,
    /**
     * Closure body of nested steps (block-bearing wrappers like {@code dir}, {@code withEnv}).
     * In YAML this is a {@code steps:} key under the wrapper.
     */
    CLOSURE_BODY,
    /** Multi-line string literal that must be emitted as a YAML block scalar ({@code |}). */
    HEREDOC_STRING,
    /**
     * Block body whose contents are opaque Groovy source text rather than nested step calls.
     * Used by the {@code script {}} step. The YAML scalar value is captured verbatim and
     * passed straight through to the generated Groovy {@code script { ... }} block.
     * Set as the entry-level {@code bodyKind}, not as a per-parameter kind.
     */
    RAW_GROOVY_BODY,
    /** Unknown / catch-all - emit as Groovy literal of best-guess type. */
    UNKNOWN
}
