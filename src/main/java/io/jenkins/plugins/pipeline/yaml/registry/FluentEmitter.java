package io.jenkins.plugins.pipeline.yaml.registry;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Registry of YAML steps whose Groovy form is a method-chain on a global script binding
 * rather than a step call.
 *
 * The canonical example is {@code docker.image('img').inside('args') { body }} for the YAML
 * step {@code withDockerContainer}. The Snippetizer never emits this form because there is
 * no underlying {@code StepDescriptor} - the binding is supplied by the docker-workflow
 * plugin's {@code GlobalVariable}. Drives both directions:
 *
 * <ul>
 *   <li>{@code DeclarativeForwardConverter} consults {@link #forStep(String)} during
 *       {@code visitGeneric} and emits {@code receiver.m1(arg).m2(arg) { body }}.</li>
 *   <li>{@code DeclarativeReverseConverter} consults {@link #matchHeader(String)} when parsing a
 *       block header and converts the matched chain back to {@code - stepName: { ... }}.</li>
 * </ul>
 *
 * Add new entries in {@link #seedBuiltIn()} only. No per-step branches in the converters.
 */
public final class FluentEmitter {

    private static volatile FluentEmitter instance;

    public static FluentEmitter instance() {
        FluentEmitter local = instance;
        if (local == null) {
            synchronized (FluentEmitter.class) {
                if (instance == null) instance = new FluentEmitter();
                local = instance;
            }
        }
        return local;
    }

    private final Map<String, FluentDescriptor> byStep = new LinkedHashMap<>();

    private FluentEmitter() {
        seedBuiltIn();
    }

    private void seedBuiltIn() {
        // docker.image('IMAGE').inside('ARGS') { steps } -> withDockerContainer
        // YAML: image (required), args (optional), steps (block).
        byStep.put("withDockerContainer", new FluentDescriptor(
                "withDockerContainer",
                "docker",
                List.of(
                        new ChainCall("image", List.of("image")),
                        new ChainCall("inside", List.of("args"))),
                /* takesBlock */ true));
    }

    /** Returns the descriptor for the given YAML step name, or {@code null} if not fluent. */
    public FluentDescriptor forStep(String stepName) {
        return byStep.get(stepName);
    }

    /**
     * Tries every registered fluent descriptor against the given Groovy block header
     * (e.g. {@code "docker.image('maven').inside('-v /tmp:/tmp')"}).
     * Returns a populated {@link FluentMatch} on success, or {@code null} on no match.
     */
    public FluentMatch matchHeader(String header) {
        for (FluentDescriptor d : byStep.values()) {
            FluentMatch m = d.tryMatch(header);
            if (m != null) return m;
        }
        return null;
    }

    /** Single call in a method chain: {@code .method('arg1', 'arg2')}. */
    public static final class ChainCall {
        public final String method;
        /** YAML param names for each positional arg, in order. */
        public final List<String> paramNames;
        public ChainCall(String method, List<String> paramNames) {
            this.method = method;
            this.paramNames = List.copyOf(paramNames);
        }
    }

    /** Describes one fluent step: receiver + ordered chain of method calls. */
    public static final class FluentDescriptor {
        public final String stepName;
        public final String receiver;
        public final List<ChainCall> chain;
        public final boolean takesBlock;
        private final Pattern headerPattern;

        public FluentDescriptor(String stepName, String receiver, List<ChainCall> chain, boolean takesBlock) {
            this.stepName = stepName;
            this.receiver = receiver;
            this.chain = List.copyOf(chain);
            this.takesBlock = takesBlock;
            this.headerPattern = buildHeaderPattern(receiver, chain);
        }

        /**
         * Resolves YAML params (string-keyed) into a Groovy method chain expression.
         * Required params per ChainCall must be present; trailing all-null calls keep
         * empty parens (e.g. {@code .inside()}).
         */
        public String emit(Map<String, Object> params) {
            StringBuilder sb = new StringBuilder(receiver);
            for (ChainCall call : chain) {
                sb.append('.').append(call.method).append('(');
                boolean first = true;
                for (String p : call.paramNames) {
                    Object v = params != null ? params.get(p) : null;
                    if (v == null) continue;
                    if (!first) sb.append(", ");
                    first = false;
                    if (v instanceof String s) {
                        sb.append('\'').append(escape(s)).append('\'');
                    } else {
                        sb.append(v);
                    }
                }
                sb.append(')');
            }
            return sb.toString();
        }

        FluentMatch tryMatch(String header) {
            Matcher m = headerPattern.matcher(header);
            if (!m.matches()) return null;
            Map<String, Object> values = new LinkedHashMap<>();
            int g = 1;
            for (ChainCall call : chain) {
                for (String p : call.paramNames) {
                    String raw = m.group(g++);
                    if (raw != null) values.put(p, raw);
                }
            }
            return new FluentMatch(this, values);
        }

        private static String escape(String s) {
            return s.replace("\\", "\\\\").replace("'", "\\'");
        }

        /**
         * Builds a regex matching {@code receiver.m1('a','b').m2('c')} where each positional
         * arg is captured as a single-quoted literal. Empty parens are tolerated.
         */
        private static Pattern buildHeaderPattern(String receiver, List<ChainCall> chain) {
            StringBuilder sb = new StringBuilder("^").append(Pattern.quote(receiver));
            for (ChainCall call : chain) {
                sb.append("\\.").append(Pattern.quote(call.method)).append("\\(");
                for (int i = 0; i < call.paramNames.size(); i++) {
                    if (i == 0) {
                        // First arg may be absent: capture is optional.
                        sb.append("(?:'([^']*)'");
                    } else {
                        sb.append("(?:\\s*,\\s*'([^']*)'");
                    }
                }
                for (int i = 0; i < call.paramNames.size(); i++) sb.append(")?");
                sb.append("\\)");
            }
            sb.append("$");
            return Pattern.compile(sb.toString());
        }
    }

    /** Result of {@link #matchHeader(String)}: descriptor + extracted YAML param values. */
    public static final class FluentMatch {
        public final FluentDescriptor descriptor;
        public final Map<String, Object> values;
        public FluentMatch(FluentDescriptor descriptor, Map<String, Object> values) {
            this.descriptor = descriptor;
            this.values = Collections.unmodifiableMap(values);
        }
    }
}
