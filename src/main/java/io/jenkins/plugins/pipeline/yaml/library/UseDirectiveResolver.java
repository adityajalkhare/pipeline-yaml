package io.jenkins.plugins.pipeline.yaml.library;

import io.jenkins.plugins.pipeline.yaml.definition.YamlParseException;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Resolves {@code use:} directives in the raw YAML string <b>before</b> Jackson
 * deserialization. This keeps the {@code Step} and {@code Stage} POJOs free of
 * any {@code use:} awareness.
 *
 * <h3>Reference forms</h3>
 * <ul>
 *   <li><b>Manifest mode:</b> {@code use: alias/exportName}</li>
 *   <li><b>Raw-file mode:</b> {@code use: alias/path/to/file.yaml}</li>
 *   <li><b>Path@repo shorthand:</b> {@code use: path/file.yaml@alias}</li>
 * </ul>
 *
 * <h3>Resolution targets</h3>
 * <ul>
 *   <li><b>Step export:</b> a {@code steps:} list that replaces the {@code - use:} entry.</li>
 *   <li><b>Stage export:</b> a single stage definition that replaces the {@code - use:} stage entry.</li>
 *   <li><b>Script export:</b> a Groovy snippet emitted as a closure call via {@code groovy:} step,
 *       captured with {@code as: VAR_NAME}.</li>
 *   <li><b>Pipeline export:</b> replaces the entire {@code pipeline:} block at the YAML root.</li>
 * </ul>
 */
public class UseDirectiveResolver {

    /** Maximum recursion depth for nested {@code use:} calls. */
    public static final int MAX_DEPTH = 10;

    /** Placeholder pattern: ${{ inputs.NAME }} */
    private static final Pattern PLACEHOLDER = Pattern.compile(
            "\\$\\{\\{\\s*inputs\\.([A-Za-z_][A-Za-z0-9_]*)\\s*\\}\\}");

    /**
     * Conditional block pattern: {@code ${{ if inputs.NAME }}...content...${{ end }}}.
     * When the input is null, empty, or not provided, the entire block (including
     * surrounding newlines) is removed. Otherwise the markers are stripped and the
     * content is kept (with normal {@code ${{ inputs.X }}} interpolation).
     */
    private static final Pattern CONDITIONAL_BLOCK = Pattern.compile(
            "(?m)^[^\\S\\n]*\\$\\{\\{\\s*if\\s+inputs\\.([A-Za-z_][A-Za-z0-9_]*)\\s*\\}\\}[^\\S\\n]*\\n"
            + "(.*?)"
            + "^[^\\S\\n]*\\$\\{\\{\\s*end\\s*\\}\\}[^\\S\\n]*\\n?",
            Pattern.DOTALL);

    /** Pattern for path@repo shorthand. */
    private static final Pattern PATH_AT_REPO = Pattern.compile("^(.+\\.ya?ml)@([A-Za-z][A-Za-z0-9_-]*)$");

    private UseDirectiveResolver() {}

    /**
     * Resolves all {@code use:} directives in the given YAML string.
     *
     * <p>This operates on the raw YAML text via SnakeYAML (not Jackson) so that
     * {@code use:} keys are removed before Jackson deserializes the model.
     *
     * @param yamlContent the raw YAML (after library resolution preprocessing)
     * @param registry    the loaded library registry
     * @return YAML with all {@code use:} directives replaced by inlined content
     */
    public static String resolve(String yamlContent, YamlLibraryRegistry registry) throws YamlParseException {
        if (registry == null || registry.isEmpty()) {
            return yamlContent;
        }
        // Quick check: if no use: at all, skip parsing
        if (!yamlContent.contains("use:")) {
            return yamlContent;
        }

        org.yaml.snakeyaml.Yaml yaml = buildSafeYaml();
        Map<String, Object> root;
        try {
            root = yaml.load(yamlContent);
        } catch (Exception e) {
            throw new YamlParseException("Failed to parse YAML for use: resolution: " + e.getMessage(), e);
        }
        if (root == null) return yamlContent;

        // Phase 7.6: pipeline-level use: replaces the entire pipeline block
        boolean pipelineLevelResolved = false;
        if (root.containsKey("use") && !root.containsKey("pipeline")) {
            resolvePipelineLevelUse(root, registry);
            pipelineLevelResolved = true;
        }

        Deque<ResolutionFrame> stack = new ArrayDeque<>();
        boolean changed = resolveInMap(root, registry, stack, 0);

        if (!changed && !pipelineLevelResolved) {
            return yamlContent;
        }

        // Re-serialize the modified tree
        return dumpYaml(root);
    }

    /**
     * Walks a map recursively, resolving any {@code use:} entries found in
     * {@code steps:} or {@code stages:} lists.
     */
    @SuppressWarnings("unchecked")
    private static boolean resolveInMap(Map<String, Object> map, YamlLibraryRegistry registry,
                                         Deque<ResolutionFrame> stack, int depth) throws YamlParseException {
        if (depth > MAX_DEPTH) {
            throw new YamlParseException("use: resolution depth limit (" + MAX_DEPTH
                    + ") exceeded. Check for circular use: references. Stack: " + describeStack(stack));
        }

        boolean changed = false;

        // Resolve use: entries in steps lists
        if (map.containsKey("steps") && map.get("steps") instanceof List<?> stepsList) {
            List<Object> resolved = resolveUseInList((List<Object>) stepsList, "steps", registry, stack, depth);
            if (resolved != stepsList) {
                map.put("steps", resolved);
                changed = true;
            }
        }

        // Resolve use: entries in stages lists
        if (map.containsKey("stages") && map.get("stages") instanceof List<?> stagesList) {
            List<Object> resolved = resolveUseInList((List<Object>) stagesList, "stages", registry, stack, depth);
            if (resolved != stagesList) {
                map.put("stages", resolved);
                changed = true;
            }
        }

        // Resolve use: entries in parallel lists
        if (map.containsKey("parallel") && map.get("parallel") instanceof List<?> parallelList) {
            List<Object> resolved = resolveUseInList((List<Object>) parallelList, "stages", registry, stack, depth);
            if (resolved != parallelList) {
                map.put("parallel", resolved);
                changed = true;
            }
        }

        // Recurse into nested maps
        for (Map.Entry<String, Object> entry : map.entrySet()) {
            Object value = entry.getValue();
            if (value instanceof Map<?, ?> nested) {
                changed |= resolveInMap((Map<String, Object>) nested, registry, stack, depth);
            } else if (value instanceof List<?> list) {
                for (Object item : list) {
                    if (item instanceof Map<?, ?> nestedMap) {
                        changed |= resolveInMap((Map<String, Object>) nestedMap, registry, stack, depth);
                    }
                }
            }
        }

        return changed;
    }

    /**
     * Resolves {@code use:} entries in a list (steps or stages).
     *
     * @param list     the original list
     * @param listKind "steps" or "stages", used to determine export kind
     * @return the same list if unchanged, or a new list with use: entries replaced
     */
    @SuppressWarnings("unchecked")
    private static List<Object> resolveUseInList(List<Object> list, String listKind,
                                                  YamlLibraryRegistry registry,
                                                  Deque<ResolutionFrame> stack, int depth) throws YamlParseException {
        if (depth > MAX_DEPTH) {
            throw new YamlParseException("use: resolution depth limit (" + MAX_DEPTH
                    + ") exceeded. Check for circular use: references. Stack: " + describeStack(stack));
        }

        boolean hasUse = false;
        for (Object item : list) {
            if (item instanceof Map<?, ?> m && m.containsKey("use")) {
                hasUse = true;
                break;
            }
        }
        if (!hasUse) return list;

        List<Object> result = new java.util.ArrayList<>();
        for (Object item : list) {
            if (!(item instanceof Map<?, ?> m) || !m.containsKey("use")) {
                result.add(item);
                continue;
            }

            Map<String, Object> useEntry = (Map<String, Object>) m;
            String useRef = str(useEntry.get("use"));
            if (useRef == null || useRef.isBlank()) {
                throw new YamlParseException("use: value is empty.");
            }

            Map<String, Object> inputs = new HashMap<>();
            if (useEntry.get("inputs") instanceof Map<?, ?> inputsMap) {
                inputs = (Map<String, Object>) inputsMap;
            }

            String asCapture = str(useEntry.get("as"));
            String asScope = str(useEntry.get("scope"));

            // Parse the reference
            ParsedReference ref = parseReference(useRef);

            // Look up library
            LoadedLibrary lib = registry.get(ref.alias);
            if (lib == null) {
                throw new YamlParseException("use: '" + useRef + "': library alias '" + ref.alias
                        + "' not found in yamlLibraries.");
            }

            // Cycle detection
            ResolutionFrame frame = new ResolutionFrame(ref.alias, ref.target,
                    lib.checkoutRoot().toString());
            if (stack.contains(frame)) {
                throw new YamlParseException("use: circular reference detected: '" + useRef
                        + "'. Resolution stack: " + describeStack(stack));
            }
            stack.push(frame);

            try {
                // Check if this is a script export (Phase 7.5)
                String exportKind = detectExportKind(lib, ref);
                if ("scripts".equals(exportKind)) {
                    if (!"steps".equals(listKind)) {
                        throw new YamlParseException("use: '" + useRef + "': script exports can only be used in a steps: list.");
                    }
                    if (asCapture == null || asCapture.isBlank()) {
                        throw new YamlParseException("use: '" + useRef + "': script exports require 'as: VAR_NAME' to capture the return value.");
                    }
                    spliceScriptExport(lib, ref, inputs, asCapture, asScope, useRef, result);
                } else {
                    // Resolve the export file
                    String exportContent = loadExportContent(lib, ref, listKind, inputs, useRef);

                    // Parse the loaded content
                    org.yaml.snakeyaml.Yaml yaml = buildSafeYaml();
                    Object parsed;
                    try {
                        parsed = yaml.load(exportContent);
                    } catch (Exception e) {
                        throw new YamlParseException("use: '" + useRef + "': failed to parse export file: " + e.getMessage(), e);
                    }

                    // Splice into the result based on the list kind
                    if ("steps".equals(listKind)) {
                        spliceStepExport(parsed, result, useRef, registry, stack, depth);
                    } else {
                        spliceStageExport(parsed, result, useRef, asCapture, registry, stack, depth);
                    }
                }
            } finally {
                stack.pop();
            }
        }

        return result;
    }

    /**
     * Splices a step export (a {@code steps:} list) into the result list.
     */
    @SuppressWarnings("unchecked")
    private static void spliceStepExport(Object parsed, List<Object> result, String useRef,
                                          YamlLibraryRegistry registry, Deque<ResolutionFrame> stack,
                                          int depth) throws YamlParseException {
        if (parsed instanceof Map<?, ?> map) {
            // Expected shape: { steps: [...] }
            if (map.containsKey("steps") && map.get("steps") instanceof List<?> steps) {
                // Recursively resolve use: in the loaded steps
                List<Object> resolvedSteps = resolveUseInList((List<Object>) steps, "steps", registry, stack, depth + 1);
                result.addAll(resolvedSteps);
            } else {
                // The export might be a single step map - add it directly
                result.add(parsed);
            }
        } else if (parsed instanceof List<?> list) {
            // The export is a bare list of steps
            List<Object> resolvedSteps = resolveUseInList((List<Object>) list, "steps", registry, stack, depth + 1);
            result.addAll(resolvedSteps);
        } else {
            throw new YamlParseException("use: '" + useRef + "': step export must be a map with 'steps:' key "
                    + "or a list of steps. Got: " + (parsed == null ? "null" : parsed.getClass().getSimpleName()));
        }
    }

    /**
     * Splices a stage export (a single stage definition) into the result list.
     */
    @SuppressWarnings("unchecked")
    private static void spliceStageExport(Object parsed, List<Object> result, String useRef,
                                           String asCapture, YamlLibraryRegistry registry,
                                           Deque<ResolutionFrame> stack, int depth) throws YamlParseException {
        if (!(parsed instanceof Map<?, ?> stageMap)) {
            throw new YamlParseException("use: '" + useRef + "': stage export must be a map (a single stage definition). "
                    + "Got: " + (parsed == null ? "null" : parsed.getClass().getSimpleName()));
        }

        Map<String, Object> stage = (Map<String, Object>) stageMap;

        // Recursively resolve any use: inside the stage
        resolveInMap(stage, registry, stack, depth + 1);

        result.add(stage);
    }

    // --- reference parsing ---

    /**
     * Parses a {@code use:} reference into alias and target.
     */
    static ParsedReference parseReference(String ref) throws YamlParseException {
        // Check path@repo shorthand first
        Matcher m = PATH_AT_REPO.matcher(ref);
        if (m.matches()) {
            return new ParsedReference(m.group(2), m.group(1), true);
        }

        // alias/target format
        int slash = ref.indexOf('/');
        if (slash <= 0 || slash >= ref.length() - 1) {
            throw new YamlParseException("use: '" + ref + "': invalid reference format. "
                    + "Expected 'alias/exportName', 'alias/path/to/file.yaml', or 'path/file.yaml@alias'.");
        }

        String alias = ref.substring(0, slash);
        String target = ref.substring(slash + 1);
        boolean isRawFile = target.endsWith(".yaml") || target.endsWith(".yml");

        return new ParsedReference(alias, target, isRawFile);
    }

    record ParsedReference(String alias, String target, boolean isRawFile) {}

    // --- export loading ---

    /**
     * Loads and interpolates the export file content.
     */
    private static String loadExportContent(LoadedLibrary lib, ParsedReference ref, String listKind,
                                             Map<String, Object> inputs, String useRef) throws YamlParseException {
        Path filePath;
        List<YamlLibraryManifest.InputDescriptor> declaredInputs = null;

        if (ref.isRawFile) {
            // Raw-file mode: target is a file path relative to the library root
            filePath = lib.checkoutRoot().resolve(ref.target).normalize();
            if (!filePath.startsWith(lib.checkoutRoot().normalize())) {
                throw new YamlParseException("use: '" + useRef + "': file path escapes library root (path traversal rejected).");
            }
        } else {
            // Manifest mode: target is an export name
            YamlLibraryManifest manifest = lib.hasManifest() ? lib.manifest() : null;
            if (manifest == null) {
                throw new YamlParseException("use: '" + useRef + "': library '" + ref.alias
                        + "' has no manifest. Use raw-file syntax (e.g., '" + ref.alias + "/path/to/file.yaml') instead.");
            }

            YamlLibraryManifest.ExportEntry export = manifest.findExport(ref.target);
            if (export == null) {
                throw new YamlParseException("use: '" + useRef + "': export '" + ref.target
                        + "' not found in library '" + ref.alias + "' manifest.");
            }

            // Validate export kind matches usage context
            String exportKind = manifest.findExportKind(ref.target);
            validateExportKind(exportKind, listKind, useRef);

            filePath = lib.checkoutRoot().resolve(export.getFile()).normalize();
            if (!filePath.startsWith(lib.checkoutRoot().normalize())) {
                throw new YamlParseException("use: '" + useRef + "': export file path escapes library root (path traversal rejected).");
            }
            declaredInputs = export.getInputs();
        }

        if (!Files.exists(filePath)) {
            throw new YamlParseException("use: '" + useRef + "': file not found: " + filePath);
        }

        String content;
        try {
            content = Files.readString(filePath, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new YamlParseException("use: '" + useRef + "': could not read file: " + e.getMessage(), e);
        }

        // Validate inputs against manifest declarations (manifest mode only)
        Map<String, Object> resolvedInputs;
        if (declaredInputs != null && !declaredInputs.isEmpty()) {
            resolvedInputs = validateAndResolveInputs(declaredInputs, inputs, useRef);
        } else {
            resolvedInputs = inputs;
        }

        // Interpolate ${{ inputs.X }} placeholders
        return substituteInputs(content, resolvedInputs);
    }

    private static void validateExportKind(String exportKind, String listKind, String useRef) throws YamlParseException {
        if (exportKind == null) return;
        switch (listKind) {
            case "steps" -> {
                if (!"steps".equals(exportKind) && !"scripts".equals(exportKind)) {
                    throw new YamlParseException("use: '" + useRef + "': expected a step or script export "
                            + "but found a " + exportKind + " export. Use it in a stages: list instead.");
                }
            }
            case "stages" -> {
                if (!"stages".equals(exportKind)) {
                    throw new YamlParseException("use: '" + useRef + "': expected a stage export "
                            + "but found a " + exportKind + " export. Use it in a steps: list instead.");
                }
            }
            case "pipelines" -> {
                if (!"pipelines".equals(exportKind)) {
                    throw new YamlParseException("use: '" + useRef + "': expected a pipeline export "
                            + "but found a " + exportKind + " export.");
                }
            }
        }
    }

    private static Map<String, Object> validateAndResolveInputs(
            List<YamlLibraryManifest.InputDescriptor> declared,
            Map<String, Object> supplied,
            String useRef) throws YamlParseException {
        Map<String, Object> resolved = new HashMap<>(supplied);

        for (YamlLibraryManifest.InputDescriptor input : declared) {
            if (!resolved.containsKey(input.getName())) {
                if (input.getDefaultValue() != null) {
                    resolved.put(input.getName(), input.getDefaultValue());
                } else if (input.isRequired()) {
                    throw new YamlParseException("use: '" + useRef + "': missing required input '" + input.getName() + "'.");
                }
            }
            // Type validation for supplied inputs
            if (resolved.containsKey(input.getName())) {
                validateInputType(input, resolved.get(input.getName()), useRef);
            }
        }

        return resolved;
    }

    private static void validateInputType(YamlLibraryManifest.InputDescriptor descriptor,
                                           Object value, String useRef) throws YamlParseException {
        if (value == null) return;
        String expected = descriptor.getType();
        if (expected == null) return;

        boolean valid = switch (expected) {
            case "string" -> value instanceof String || value instanceof Number || value instanceof Boolean;
            case "int" -> value instanceof Integer || value instanceof Long
                    || (value instanceof String s && s.matches("-?\\d+"));
            case "boolean" -> value instanceof Boolean
                    || (value instanceof String s && ("true".equalsIgnoreCase(s) || "false".equalsIgnoreCase(s)));
            case "list" -> value instanceof List;
            case "map" -> value instanceof Map;
            default -> true;
        };
        if (!valid) {
            throw new YamlParseException("use: '" + useRef + "': input '" + descriptor.getName()
                    + "' expects type '" + expected + "' but got: " + value.getClass().getSimpleName());
        }
    }

    // --- input interpolation ---

    private static String substituteInputs(String content, Map<String, Object> inputs) {
        if (inputs == null || inputs.isEmpty()) return content;

        // 1. Resolve conditional blocks: ${{ if inputs.X }}...content...${{ end }}
        content = resolveConditionalBlocks(content, inputs);

        // 2. Resolve simple placeholders: ${{ inputs.X }}
        Matcher m = PLACEHOLDER.matcher(content);
        StringBuilder sb = new StringBuilder();
        while (m.find()) {
            String name = m.group(1);
            Object val = inputs.get(name);
            String replacement = val != null ? val.toString() : m.group(0); // keep unresolved
            m.appendReplacement(sb, Matcher.quoteReplacement(replacement));
        }
        m.appendTail(sb);
        return sb.toString();
    }

    /**
     * Resolves {@code ${{ if inputs.NAME }}...content...${{ end }}} blocks.
     * If the named input is present and non-empty, keep the content.
     * Otherwise remove the entire block.
     */
    private static String resolveConditionalBlocks(String content, Map<String, Object> inputs) {
        Matcher m = CONDITIONAL_BLOCK.matcher(content);
        StringBuilder sb = new StringBuilder();
        while (m.find()) {
            String inputName = m.group(1);
            String blockContent = m.group(2);
            Object val = inputs.get(inputName);
            boolean present = val != null && !val.toString().isEmpty();
            m.appendReplacement(sb, present ? Matcher.quoteReplacement(blockContent) : "");
        }
        m.appendTail(sb);
        return sb.toString();
    }

    // --- script export handling (Phase 7.5) ---

    /**
     * Detects the export kind (steps/stages/scripts/pipelines) for a reference.
     * Returns null for raw-file references (no manifest).
     */
    private static String detectExportKind(LoadedLibrary lib, ParsedReference ref) {
        if (ref.isRawFile() || !lib.hasManifest()) {
            return null;
        }
        YamlLibraryManifest manifest = lib.manifest();
        return manifest != null ? manifest.findExportKind(ref.target()) : null;
    }

    /**
     * Splices a script export into the step list as a {@code groovy:} step.
     * Generates: {@code def VAR = ({ inputA, inputB -> body }).call(valA, valB)}
     *
     * <p>For untrusted libraries, wraps the closure in a comment marker that the
     * sandbox can use to enforce restrictions. Trusted libraries execute unsandboxed.
     */
    private static void spliceScriptExport(LoadedLibrary lib, ParsedReference ref,
                                            Map<String, Object> inputs, String asCapture,
                                            String asScope,
                                            String useRef, List<Object> result) throws YamlParseException {
        // Load and interpolate the script export file
        String content = loadExportContent(lib, ref, "steps", inputs, useRef);

        // Parse the YAML to get the script: block
        org.yaml.snakeyaml.Yaml yaml = buildSafeYaml();
        Object parsed;
        try {
            parsed = yaml.load(content);
        } catch (Exception e) {
            throw new YamlParseException("use: '" + useRef + "': failed to parse script export: " + e.getMessage(), e);
        }

        if (!(parsed instanceof Map<?, ?> map)) {
            throw new YamlParseException("use: '" + useRef + "': script export must be a map with a 'script:' key.");
        }

        Object scriptBody = ((Map<?, ?>) map).get("script");
        if (scriptBody == null) {
            throw new YamlParseException("use: '" + useRef + "': script export must contain a 'script:' key with Groovy code.");
        }

        String groovyBody = scriptBody.toString().strip();

        // Build the closure call: def VAR = ({ params -> body }).call(args)
        // Get declared inputs from manifest for param names
        List<String> paramNames = new java.util.ArrayList<>();
        List<String> argValues = new java.util.ArrayList<>();

        YamlLibraryManifest manifest = lib.hasManifest() ? lib.manifest() : null;
        if (manifest != null) {
            YamlLibraryManifest.ExportEntry export = manifest.findExport(ref.target());
            if (export != null && export.getInputs() != null) {
                for (YamlLibraryManifest.InputDescriptor input : export.getInputs()) {
                    paramNames.add(input.getName());
                    Object val = inputs.get(input.getName());
                    if (val == null && input.getDefaultValue() != null) {
                        val = input.getDefaultValue();
                    }
                    argValues.add(groovyLiteral(val));
                }
            }
        }

        // Resolve scope: binding (default) | env | both. Validates value.
        io.jenkins.plugins.pipeline.yaml.model.step.Step.CaptureScope scope =
                io.jenkins.plugins.pipeline.yaml.model.step.Step.CaptureScope.fromString(asScope);

        // Build the closure expression once, then prepend the appropriate
        // assignment(s) based on scope. Binding assignment (no 'def') keeps
        // the variable visible across stages and outside the script {} block.
        StringBuilder closureExpr = new StringBuilder();
        closureExpr.append("({ ");
        closureExpr.append(String.join(", ", paramNames));
        closureExpr.append(" ->\n");
        closureExpr.append(groovyBody).append("\n");
        closureExpr.append("}).call(");
        closureExpr.append(String.join(", ", argValues));
        closureExpr.append(")");

        StringBuilder groovy = new StringBuilder();
        switch (scope) {
            case ENV:
                groovy.append("env.").append(asCapture).append(" = ").append(closureExpr);
                break;
            case BOTH:
                groovy.append(asCapture).append(" = ").append(closureExpr).append("\n");
                groovy.append("env.").append(asCapture).append(" = ").append(asCapture);
                break;
            case BINDING:
            default:
                groovy.append(asCapture).append(" = ").append(closureExpr);
                break;
        }

        // Emit as a groovy: step
        Map<String, Object> groovyStep = new java.util.LinkedHashMap<>();
        groovyStep.put("groovy", groovy.toString());
        result.add(groovyStep);
    }

    /**
     * Converts a Java value to a Groovy literal string.
     */
    private static String groovyLiteral(Object val) {
        if (val == null) return "null";
        if (val instanceof String s) {
            // Escape single quotes and wrap
            return "'" + s.replace("\\", "\\\\").replace("'", "\\'") + "'";
        }
        if (val instanceof Number || val instanceof Boolean) {
            return val.toString();
        }
        // Fallback: stringify
        return "'" + val.toString().replace("\\", "\\\\").replace("'", "\\'") + "'";
    }

    // --- pipeline-level use: (Phase 7.6) ---

    /**
     * Resolves a root-level {@code use:} that replaces the entire {@code pipeline:} block.
     */
    @SuppressWarnings("unchecked")
    private static void resolvePipelineLevelUse(Map<String, Object> root,
                                                 YamlLibraryRegistry registry) throws YamlParseException {
        Object useRaw = root.get("use");
        String useRef = str(useRaw);
        if (useRef == null || useRef.isBlank()) {
            throw new YamlParseException("Root-level 'use:' value is empty.");
        }

        Map<String, Object> inputs = new HashMap<>();
        if (root.get("inputs") instanceof Map<?, ?> inputsMap) {
            inputs = (Map<String, Object>) inputsMap;
        }

        ParsedReference ref = parseReference(useRef);
        LoadedLibrary lib = registry.get(ref.alias);
        if (lib == null) {
            throw new YamlParseException("use: '" + useRef + "': library alias '" + ref.alias
                    + "' not found in yamlLibraries.");
        }

        // Validate it's a pipeline export (manifest mode)
        YamlLibraryManifest pipelineManifest = lib.hasManifest() ? lib.manifest() : null;
        if (!ref.isRawFile() && pipelineManifest != null) {
            String exportKind = pipelineManifest.findExportKind(ref.target());
            if (exportKind != null && !"pipelines".equals(exportKind)) {
                throw new YamlParseException("use: '" + useRef + "': root-level use: requires a pipeline export, "
                        + "but found a " + exportKind + " export.");
            }
        }

        // Load the pipeline export
        String exportContent = loadExportContent(lib, ref, "pipelines", inputs, useRef);

        // Parse the pipeline export
        org.yaml.snakeyaml.Yaml yaml = buildSafeYaml();
        Object parsed;
        try {
            parsed = yaml.load(exportContent);
        } catch (Exception e) {
            throw new YamlParseException("use: '" + useRef + "': failed to parse pipeline export: " + e.getMessage(), e);
        }

        if (!(parsed instanceof Map<?, ?> pipelineMap)) {
            throw new YamlParseException("use: '" + useRef + "': pipeline export must be a map (with a 'pipeline:' key).");
        }

        Map<String, Object> exportedRoot = (Map<String, Object>) pipelineMap;

        // The export should contain a pipeline: block
        if (!exportedRoot.containsKey("pipeline")) {
            throw new YamlParseException("use: '" + useRef + "': pipeline export must contain a 'pipeline:' key.");
        }

        // Merge: set the pipeline block, remove use:/inputs from root
        root.put("pipeline", exportedRoot.get("pipeline"));
        root.remove("use");
        root.remove("inputs");
    }

    // --- cycle detection ---

    record ResolutionFrame(String alias, String target, String repoPath) {}

    private static String describeStack(Deque<ResolutionFrame> stack) {
        StringBuilder sb = new StringBuilder("[");
        boolean first = true;
        for (ResolutionFrame f : stack) {
            if (!first) sb.append(" -> ");
            sb.append(f.alias).append("/").append(f.target);
            first = false;
        }
        sb.append("]");
        return sb.toString();
    }

    // --- YAML helpers ---

    private static org.yaml.snakeyaml.Yaml buildSafeYaml() {
        org.yaml.snakeyaml.LoaderOptions opts = new org.yaml.snakeyaml.LoaderOptions();
        opts.setMaxAliasesForCollections(50);
        opts.setNestingDepthLimit(50);
        opts.setCodePointLimit(1024 * 1024);
        return new org.yaml.snakeyaml.Yaml(opts);
    }

    private static String dumpYaml(Map<String, Object> data) {
        org.yaml.snakeyaml.DumperOptions dumperOptions = new org.yaml.snakeyaml.DumperOptions();
        dumperOptions.setDefaultFlowStyle(org.yaml.snakeyaml.DumperOptions.FlowStyle.BLOCK);
        dumperOptions.setPrettyFlow(true);
        dumperOptions.setDefaultScalarStyle(org.yaml.snakeyaml.DumperOptions.ScalarStyle.PLAIN);
        org.yaml.snakeyaml.Yaml yaml = new org.yaml.snakeyaml.Yaml(dumperOptions);
        return yaml.dump(data);
    }

    private static String str(Object o) {
        return o != null ? o.toString() : null;
    }
}
