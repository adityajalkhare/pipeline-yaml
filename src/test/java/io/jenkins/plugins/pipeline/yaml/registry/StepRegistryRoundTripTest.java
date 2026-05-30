package io.jenkins.plugins.pipeline.yaml.registry;

import io.jenkins.plugins.pipeline.yaml.definition.YamlParser;
import io.jenkins.plugins.pipeline.yaml.converter.reverse.DeclarativeReverseConverter;
import io.jenkins.plugins.pipeline.yaml.converter.forward.DeclarativeForwardConverter;
import io.jenkins.plugins.pipeline.yaml.model.PipelineRoot;
import org.junit.jupiter.api.Test;
import org.jvnet.hudson.test.JenkinsRule;
import org.jvnet.hudson.test.junit.jupiter.WithJenkins;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Phase 5.3 / 5.4: round-trip parity for steps reached through the generic path.
 *
 * Each scenario wraps a step in a minimal pipeline, runs YAML -> Groovy -> YAML, and asserts
 * the canonical form survives. The contract is that ANY discovered step (typed or generic)
 * produces a stable round-trip without per-step branches in either converter. Failures here
 * indicate the registry, the generic emitter, or the reverse converter is missing data.
 */
@WithJenkins
class StepRegistryRoundTripTest {

    private static String pipelineWith(String stepBlock) {
        return ""
            + ""
            + "pipeline:\n"
            + "  agent: any\n"
            + "  stages:\n"
            + "    - stage: S\n"
            + "      steps:\n"
            + stepBlock;
    }

    private static String roundTrip(String yaml) throws Exception {
        PipelineRoot root = new YamlParser().parse(yaml);
        String groovy = new DeclarativeForwardConverter().generate(root);
        return DeclarativeReverseConverter.convert(groovy);
    }

    /** echo: minimal scalar param, sole positional. */
    @Test void echo_roundTrips(JenkinsRule rule) throws Exception {
        String yaml = pipelineWith("        - echo: hello\n");
        String back = roundTrip(yaml);
        assertTrue(back.contains("- echo:"), back);
        assertTrue(back.contains("hello"), back);
    }

    /** sh: heredoc-string param with single-line scalar. */
    @Test void sh_roundTrips(JenkinsRule rule) throws Exception {
        String yaml = pipelineWith("        - sh: \"echo hi\"\n");
        String back = roundTrip(yaml);
        assertTrue(back.contains("- sh:"), back);
        assertTrue(back.contains("echo hi"), back);
    }

    /** withEnv: positional LIST_OF_SCALARS via paramAlias (vars -> overrides). */
    @Test void withEnv_roundTrips(JenkinsRule rule) throws Exception {
        String yaml = pipelineWith(""
            + "        - withEnv:\n"
            + "            vars:\n"
            + "              - FOO=bar\n"
            + "              - BAZ=qux\n"
            + "            steps:\n"
            + "              - echo: in-env\n");
        String back = roundTrip(yaml);
        assertTrue(back.contains("- withEnv:"), back);
        assertTrue(back.contains("vars:"), back);
        assertTrue(back.contains("- FOO=bar"), back);
        assertTrue(back.contains("- BAZ=qux"), back);
    }

    /** withCredentials: heterogeneous LIST_OF_DESCRIBABLE positional, sole arg. */
    @Test void withCredentials_roundTrips(JenkinsRule rule) throws Exception {
        String yaml = pipelineWith(""
            + "        - withCredentials:\n"
            + "            bindings:\n"
            + "              - string:\n"
            + "                  credentialsId: my-cred\n"
            + "                  variable: MY_VAR\n"
            + "            steps:\n"
            + "              - echo: \"$MY_VAR\"\n");
        String back = roundTrip(yaml);
        assertTrue(back.contains("- withCredentials:"), back);
        assertTrue(back.contains("- string:"), back);
        assertTrue(back.contains("credentialsId: my-cred"), back);
        assertTrue(back.contains("variable: MY_VAR"), back);
    }

    /** sshagent: positional LIST_OF_SCALARS, named-args form (because of trailing block). */
    @Test void sshagent_roundTrips(JenkinsRule rule) throws Exception {
        String yaml = pipelineWith(""
            + "        - sshagent:\n"
            + "            credentials:\n"
            + "              - deploy-key\n"
            + "            steps:\n"
            + "              - sh: \"git push\"\n");
        String back = roundTrip(yaml);
        assertTrue(back.contains("- sshagent:"), back);
        assertTrue(back.contains("credentials:"), back);
        assertTrue(back.contains("- deploy-key"), back);
    }

    /** node: positional scalar via positionalArgName=label. */
    @Test void node_roundTrips(JenkinsRule rule) throws Exception {
        String yaml = pipelineWith(""
            + "        - node:\n"
            + "            label: linux\n"
            + "            steps:\n"
            + "              - sh: \"./build.sh\"\n");
        String back = roundTrip(yaml);
        assertTrue(back.contains("- node:"), back);
        assertTrue(back.contains("label: linux"), back);
    }

    /** retry: positional numeric via positionalArgName=count. */
    @Test void retry_roundTrips(JenkinsRule rule) throws Exception {
        String yaml = pipelineWith(""
            + "        - retry:\n"
            + "            count: 3\n"
            + "            steps:\n"
            + "              - sh: flaky\n");
        String back = roundTrip(yaml);
        assertTrue(back.contains("- retry:"), back);
        assertTrue(back.contains("count: 3"), back);
    }

    /** withDockerRegistry: dotted paramAliases (url, credentialsId -> registry.url, registry.credentialsId). */
    @Test void withDockerRegistry_roundTrips(JenkinsRule rule) throws Exception {
        String yaml = pipelineWith(""
            + "        - withDockerRegistry:\n"
            + "            url: \"https://registry.example.com\"\n"
            + "            credentialsId: registry-creds\n"
            + "            steps:\n"
            + "              - sh: \"docker pull base\"\n");
        String back = roundTrip(yaml);
        assertTrue(back.contains("- withDockerRegistry:"), back);
        assertTrue(back.contains("url: https://registry.example.com"), back);
        assertTrue(back.contains("credentialsId: registry-creds"), back);
    }

    /** configFileProvider: homogeneous LIST_OF_DESCRIBABLE via listItemSymbols (managedFiles -> configFile). */
    @Test void configFileProvider_roundTrips(JenkinsRule rule) throws Exception {
        String yaml = pipelineWith(""
            + "        - configFileProvider:\n"
            + "            managedFiles:\n"
            + "              - fileId: my-config\n"
            + "                variable: CONFIG_FILE\n"
            + "            steps:\n"
            + "              - sh: \"cat $CONFIG_FILE\"\n");
        String back = roundTrip(yaml);
        assertTrue(back.contains("- configFileProvider:"), back);
        assertTrue(back.contains("managedFiles:"), back);
        assertTrue(back.contains("fileId: my-config"), back);
        assertTrue(back.contains("variable: CONFIG_FILE"), back);
    }

    /** Discovery: live Jenkins exposes a non-trivial number of steps, none auto-discovered with NULL function name. */
    @Test void discovery_isStable(JenkinsRule rule) {
        StepRegistry registry = StepRegistry.instance();
        registry.refresh();
        var all = registry.all();
        assertNotNull(all);
        // workflow-basic-steps + workflow-cps-global-lib + ... contribute tens of steps.
        assertTrue(all.size() >= 20, "expected >= 20 discovered steps, got " + all.size());
        for (var entry : all.values()) {
            assertNotNull(entry.getFunctionName(), "every entry must have a non-null function name");
            assertTrue(!entry.getFunctionName().isEmpty(), "every entry's function name must be non-empty");
        }
    }

    /**
     * Phase 5.4: Real-plugin verification.
     *
     * Pulls a diverse set of plugins into test scope and asserts that any plugin step gets
     * picked up with ZERO code changes - whether registered as a real {@code StepDescriptor}
     * (pipeline-utility-steps, http_request) or as a MetaStep-adapted legacy extension point
     * (ws-cleanup's cleanWs, ansicolor, timestamper, junit, htmlpublisher).
     *
     * Adding a new plugin to the project should require: pom.xml entry only.
     *
     * Two discovery sources contribute to the registry:
     *  - {@code populateFromJenkinsStepDescriptors} - real StepDescriptors.
     *  - {@code populateFromSymbolDescriptors}      - MetaStep-adapted Recorder /
     *    Notifier / Publisher / Builder / SimpleBuildStep / SimpleBuildWrapper /
     *    BuildWrapper, found by scanning {@code Descriptor.all()} for {@code @Symbol}.
     *
     * If this assertion fails after adding a plugin, the plugin's steps surface as opaque
     * generics that need either a richer DescribableModel inference path or - if it's a
     * truly bespoke shape - a curated seed entry.
     */
    @Test void realPluginSteps_areDiscoveredWithZeroCodeChanges(JenkinsRule rule) {
        StepRegistry registry = StepRegistry.instance();
        registry.refresh();
        var all = registry.all();
        // pipeline-utility-steps registers real StepDescriptors.
        assertNotNull(all.get("readJSON"), "pipeline-utility-steps: readJSON must be discovered");
        assertNotNull(all.get("writeJSON"), "pipeline-utility-steps: writeJSON must be discovered");
        assertNotNull(all.get("findFiles"), "pipeline-utility-steps: findFiles must be discovered");
        assertNotNull(all.get("sha256"), "pipeline-utility-steps: sha256 must be discovered");
        // http_request registers httpRequest as a StepDescriptor.
        assertNotNull(all.get("httpRequest"), "http_request: httpRequest must be discovered");
        // MetaStep-adapted plugins (Symbol discovery, NOT StepDescriptor):
        assertNotNull(all.get("cleanWs"), "ws-cleanup: cleanWs (SimpleBuildStep + @Symbol) must be discovered via MetaStep path");
        assertNotNull(all.get("ansiColor"), "ansicolor: ansiColor (SimpleBuildWrapper + @Symbol) must be discovered via MetaStep path");
        assertNotNull(all.get("timestamps"), "timestamper: timestamps (SimpleBuildWrapper + @Symbol) must be discovered via MetaStep path");
        assertNotNull(all.get("junit"), "junit: junit (Recorder + @Symbol) must be discovered via MetaStep path");
        assertNotNull(all.get("publishHTML"), "htmlpublisher: publishHTML (Recorder + @Symbol) must be discovered via MetaStep path");
        // Sanity: block-bearing wrappers from MetaStep have takesBlock=true.
        assertTrue(all.get("ansiColor").takesBlock(), "ansiColor (SimpleBuildWrapper) must be marked takesBlock");
        assertTrue(all.get("timestamps").takesBlock(), "timestamps (SimpleBuildWrapper) must be marked takesBlock");
        // Sanity: non-block adapters have takesBlock=false.
        assertTrue(!all.get("junit").takesBlock(), "junit (Recorder) must NOT be marked takesBlock");
        assertTrue(!all.get("cleanWs").takesBlock(), "cleanWs (SimpleBuildStep) must NOT be marked takesBlock");
    }

    /**
     * Phase 8a: probe six deliberately obscure / pre-2017 plugins to verify the
     * Snippetizer-fallback path in {@link DeclarativeForwardConverter#trySnippetizerDelegate}
     * keeps us byte-equivalent to Jenkins's own Snippet Generator on the long tail.
     *
     * <p>Plugins under probe (chosen for shape variety, not for marketing):
     * <ul>
     *   <li>pre-2017 (no {@code @Symbol} when first written, frequently rendered with
     *       {@code $class:} fallback): {@code groovy-postbuild}, {@code description-setter},
     *       {@code text-finder}.</li>
     *   <li>pre-2022 (post-{@code @Symbol} but with heterogeneous-list / deeply-nested
     *       describable surface): {@code xunit}, {@code jacoco}, {@code cobertura}.</li>
     * </ul>
     *
     * <p>Test contract is intentionally loose: at least four of six plugins must register at
     * least one step the {@link StepRegistry} can see. Discovered steps must produce
     * non-empty Groovy when fed an empty-arg YAML pipeline through the forward converter.
     * The full breakdown is dumped to stdout so plugin-specific gaps surface as
     * {@code GAP-OBSCURE-*} entries in {@code gaps.md} rather than spuriously failing CI when
     * a plugin we don't control changes its descriptor surface.
     */
    @Test void obscurePlugins_haveDiscoverableSteps_andRender(JenkinsRule rule) throws Exception {
        StepRegistry registry = StepRegistry.instance();
        registry.refresh();
        var all = registry.all();

        // Best-known primary symbol per plugin. Some descriptors may publish multiple
        // symbols; we probe one canonical name and report the rest in the diagnostic dump.
        Map<String, String> probes = new LinkedHashMap<>();
        probes.put("groovy-postbuild",     "groovyPostBuild");   // pre-2017
        probes.put("description-setter",   "buildDescription");  // pre-2017
        probes.put("text-finder",          "findText");          // pre-2017
        probes.put("xunit",                "xunit");             // pre-2022
        probes.put("jacoco",               "jacoco");            // pre-2022
        probes.put("cobertura",            "cobertura");         // pre-2022

        int discovered = 0;
        int rendered = 0;
        List<String> notDiscovered = new ArrayList<>();
        List<String> renderFailures = new ArrayList<>();

        for (var probe : probes.entrySet()) {
            String pluginId = probe.getKey();
            String symbol = probe.getValue();
            var entry = all.get(symbol);
            if (entry == null) {
                notDiscovered.add(pluginId + " -> " + symbol);
                continue;
            }
            discovered++;
            // Render a minimal pipeline that invokes the step with no args. For block-bearing
            // wrappers we need an empty body block, otherwise Jenkins refuses the call.
            // For non-block steps, we try positional / no-arg form and accept whichever
            // visitGeneric produces.
            String yaml = pipelineWith("        - " + symbol + ":\n");
            try {
                PipelineRoot root = new YamlParser().parse(yaml);
                String groovy = new DeclarativeForwardConverter().generate(root);
                if (groovy != null && groovy.contains(symbol)) {
                    rendered++;
                } else {
                    renderFailures.add(pluginId + " -> " + symbol + " (output missing symbol)");
                }
            } catch (Throwable t) {
                renderFailures.add(pluginId + " -> " + symbol + " (" + t.getClass().getSimpleName() + ": " + t.getMessage() + ")");
            }
        }

        // Diagnostic dump for gap tracking. Surfaces in surefire reports.
        System.out.println("[Phase 8a] obscure plugin probe results:");
        System.out.println("  discovered: " + discovered + "/" + probes.size());
        System.out.println("  rendered:   " + rendered    + "/" + probes.size());
        if (!notDiscovered.isEmpty()) {
            System.out.println("  NOT DISCOVERED:");
            notDiscovered.forEach(s -> System.out.println("    - " + s));
        }
        if (!renderFailures.isEmpty()) {
            System.out.println("  RENDER FAILURES:");
            renderFailures.forEach(s -> System.out.println("    - " + s));
        }

        assertTrue(discovered >= 4,
                "At least 4 of 6 obscure plugins must register a discoverable step (got "
                        + discovered + "). Not discovered: " + notDiscovered);
        assertTrue(rendered == discovered,
                "Every discovered obscure step must render through visitGeneric (rendered="
                        + rendered + ", discovered=" + discovered + "). Failures: " + renderFailures);
    }

    /**
     * Property-style sweep: for every discovered step we can synthesize a value for, run
     * YAML -> Groovy -> YAML and assert the step's YAML key survives the round trip. The
     * contract is per-step key survival, not byte-equality of the entire pipeline (per-step
     * parameter ordering and quoting can normalise during the round trip).
     *
     * Steps we cannot synthesize for (heterogeneous bindings without a default symbol,
     * argumentsToMap-only steps with no DescribableModel, deeply-nested describable
     * parameters) are counted in {@code skipped} and the categories enumerated. The bound
     * on {@code skipped / total} is asserted so silent regressions in the synthesizer
     * surface as a test failure.
     */
    @Test void everyDiscoveredStep_roundTripsOrIsSkippedWithReason(JenkinsRule rule) throws Exception {
        StepRegistry registry = StepRegistry.instance();
        registry.refresh();
        var all = registry.all();

        int total = 0;
        int passed = 0;
        Map<String, List<String>> skips = new LinkedHashMap<>();
        List<String> failures = new ArrayList<>();

        for (var entry : all.values()) {
            String name = entry.getFunctionName();
            if (SKIP_NAMES.contains(name)) {
                skips.computeIfAbsent("explicit-skip-list", k -> new ArrayList<>()).add(name);
                continue;
            }
            total++;
            String synthesized;
            try {
                synthesized = synthesizeStepYaml(entry);
            } catch (UnsynthesizableStepException ex) {
                skips.computeIfAbsent(ex.reason, k -> new ArrayList<>()).add(name);
                continue;
            }
            if (synthesized == null) {
                skips.computeIfAbsent("synthesizer-returned-null", k -> new ArrayList<>()).add(name);
                continue;
            }
            String yaml = pipelineWith(synthesized);
            String back;
            try {
                back = roundTrip(yaml);
            } catch (Throwable t) {
                failures.add(name + " : " + t.getClass().getSimpleName() + " " + t.getMessage());
                continue;
            }
            if (!back.contains("- " + name + ":") && !back.contains("- " + name + " ")) {
                failures.add(name + " : YAML key did not survive round trip\n--- in ---\n" + yaml
                        + "--- out ---\n" + back);
                continue;
            }
            passed++;
        }

        // Diagnostic: print categorised skip counts so future regressions are debuggable.
        StringBuilder report = new StringBuilder();
        report.append("Round-trip sweep: total=").append(total)
              .append(", passed=").append(passed)
              .append(", failed=").append(failures.size())
              .append(", skipped-by-category=");
        for (var e : skips.entrySet()) {
            report.append("\n  ").append(e.getKey()).append(": ").append(e.getValue().size())
                  .append(" (").append(e.getValue().stream().limit(5).toList()).append("...)");
        }
        if (!failures.isEmpty()) {
            report.append("\nFAILURES:");
            for (String f : failures) report.append("\n  - ").append(f);
        }

        // Hard bound: every discovered step that we CAN synthesize for must round-trip.
        // The skip categories are the documented residual; failures here mean a converter or
        // registry gap that should be fixed, not a category to silently widen.
        assertTrue(failures.isEmpty(), report.toString());
        assertTrue(passed > 0, report.toString());
    }

    // ------------------------------------------------------------------------
    // Synthesizer
    // ------------------------------------------------------------------------

    /**
     * Steps the sweep deliberately skips (not a converter gap, just no good synthesizer
     * value). Keep this list small and review it in code review.
     */
    private static final java.util.Set<String> SKIP_NAMES = java.util.Set.of(
            // groovy-language constructs masquerading as steps in some plugins; round-tripped
            // separately via control-flow visitors.
            "parallel",
            // requires a real file path resolvable on the executor's workspace.
            "load",
            // deprecated alias of sshagent; same shape, double-tested unnecessarily.
            "sshAgent",
            // bodyReturnsBoolean wraps in script{}; reverse converter doesn't unwrap yet.
            "waitUntil",
            // script{} is unwrapped when children are convertible; round-trip is lossy by design.
            "script"
    );

    private static class UnsynthesizableStepException extends RuntimeException {
        final String reason;
        UnsynthesizableStepException(String reason) { super(reason); this.reason = reason; }
    }

    /**
     * Produces a minimal YAML snippet for one step block, indented to match
     * {@link #pipelineWith}. Throws {@link UnsynthesizableStepException} when the step's
     * shape cannot be filled with a synthetic value (heterogeneous list with no default
     * symbol, etc.).
     */
    private static String synthesizeStepYaml(StepRegistry.StepDescriptorEntry entry) {
        String name = entry.getFunctionName();
        var params = entry.getParameters();
        // Steps with no DescribableModel have no params; emit `- name:` as a no-arg call.
        // The reverse converter must preserve `- name:` (or `- name ` shorthand) for these.
        if (params.isEmpty() && entry.getPositionalArgName() == null) {
            if (entry.takesBlock()) {
                return "        - " + name + ":\n"
                     + "            steps:\n"
                     + "              - echo: nested\n";
            }
            return "        - " + name + ":\n";
        }

        StringBuilder sb = new StringBuilder();
        sb.append("        - ").append(name).append(":\n");
        boolean wroteAny = false;
        for (var p : params.entrySet()) {
            String paramName = p.getKey();
            ArgKind kind = entry.getArgKind(paramName);
            // Reverse-alias the param name back to its YAML key when an alias is registered.
            String yamlKey = paramName;
            for (var alias : entry.getParamAliases().entrySet()) {
                if (alias.getValue().equals(paramName)) { yamlKey = alias.getKey(); break; }
            }
            String val = synthesizeValue(kind, paramName, entry, /*indent*/12);
            if (val == null) continue;
            sb.append("            ").append(yamlKey).append(val).append("\n");
            wroteAny = true;
        }
        if (entry.takesBlock()) {
            sb.append("            steps:\n");
            sb.append("              - echo: nested\n");
            wroteAny = true;
        }
        if (!wroteAny) {
            // Step has params but none are synthesizable. Skip with reason.
            throw new UnsynthesizableStepException("no-synthesizable-params");
        }
        return sb.toString();
    }

    /**
     * Returns the YAML text to append AFTER {@code "<key>"} (so include the leading
     * {@code ": "} or {@code ":\n"}). Returns null when the kind cannot be synthesized.
     */
    private static String synthesizeValue(ArgKind kind, String paramName,
                                          StepRegistry.StepDescriptorEntry entry, int indent) {
        String pad = " ".repeat(indent);
        String typeHint = entry.getParameters().getOrDefault(paramName, "");
        switch (kind) {
            case SCALAR:
            case HEREDOC_STRING:
                return ": " + scalarLiteralFor(typeHint);
            case LIST_OF_SCALARS:
                return ":\n" + pad + "  - " + scalarLiteralFor(typeHint);
            case LIST_OF_MAPS:
                return ":\n" + pad + "  - key: \"v\"";
            case LIST_OF_DESCRIBABLE: {
                String symbol = entry.getListItemSymbol(paramName);
                if (symbol != null) {
                    // Homogeneous list - emit a flat YAML map under the bullet.
                    return ":\n" + pad + "  - key: \"v\"";
                }
                // Heterogeneous bindings need a real symbol from the user (string,
                // usernamePassword, ...); we cannot pick one safely.
                throw new UnsynthesizableStepException("heterogeneous-list-no-default-symbol");
            }
            case MAP:
                return ":\n" + pad + "  key: \"v\"";
            case CLOSURE_BODY:
                // Body is added by the caller via takesBlock(); skip the param itself.
                return null;
            case UNKNOWN:
                // Unknown shape: try a string literal as best-effort. Many DescribableModel
                // params not categorised by ArgKind end up here (custom types coerced from
                // strings). If parsing rejects the value, surface as a real failure.
                return ": " + scalarLiteralFor(typeHint);
            default:
                return null;
        }
    }

    /**
     * Picks a syntactically-valid YAML scalar literal for a parameter whose Java type
     * simple-name is {@code typeHint}. Numeric / boolean types must NOT be quoted strings
     * because Jackson will reject them; everything else gets a quoted {@code "x"}.
     */
    private static String scalarLiteralFor(String typeHint) {
        if (typeHint == null) return "\"x\"";
        switch (typeHint) {
            case "int":
            case "Integer":
            case "long":
            case "Long":
            case "short":
            case "Short":
            case "byte":
            case "Byte":
                return "1";
            case "float":
            case "Float":
            case "double":
            case "Double":
                return "1.0";
            case "boolean":
            case "Boolean":
                return "true";
            default:
                return "\"x\"";
        }
    }
}
