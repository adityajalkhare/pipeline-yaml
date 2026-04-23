package io.jenkins.plugins.pipeline_as_yaml_ng.template;

import io.jenkins.plugins.pipeline_as_yaml_ng.definition.YamlParseException;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Resolves {@code extends:} pipeline template references (Steps 18/19).
 *
 * <h3>Template tiers:</h3>
 * <ol>
 *   <li><b>Pipeline templates</b> - full pipeline definitions. Extended via {@code extends:} at the
 *       root of a {@code Jenkinsfile.yaml}.</li>
 *   <li><b>Stage templates</b> - a single stage definition referenced via
 *       {@code template: name} inside a stage.</li>
 *   <li><b>Step templates</b> - a list of steps referenced via
 *       {@code - template: name} inside a steps block.</li>
 * </ol>
 *
 * <h3>Syntax (pipeline templates):</h3>
 * <pre>
 * # Jenkinsfile.yaml
 * extends:
 *   template: templates/java-build.yaml
 *   inputs:
 *     mavenGoals: "clean verify"
 *     jdk: "17"
 *
 * # templates/java-build.yaml
 * inputs:
 *   - name: mavenGoals
 *     type: string
 *     default: "clean package"
 *   - name: jdk
 *     type: string
 *     required: true
 * pipeline:
 *   agent:
 *     docker: maven:${{ inputs.jdk }}
 *   stages:
 *     - stage: Build
 *       steps:
 *         - sh: "mvn ${{ inputs.mavenGoals }}"
 * </pre>
 *
 * <h3>Security:</h3>
 * Inputs are substituted strictly into the template string using
 * {@code $\{{ inputs.NAME }}} placeholders. The substitution is value-only
 * (no YAML structure injection). Circular template references are detected up
 * to a depth of {@value #MAX_DEPTH}.
 */
public class TemplateResolver {

    /** Maximum template extension depth to prevent circular references. */
    public static final int MAX_DEPTH = 10;

    /** Placeholder pattern: ${{ inputs.NAME }} */
    private static final Pattern PLACEHOLDER = Pattern.compile(
            "\\$\\{\\{\\s*inputs\\.([A-Za-z_][A-Za-z0-9_]*)\\s*\\}\\}");

    private TemplateResolver() {}

    /**
     * If {@code yamlContent} contains a top-level {@code extends:} key, loads the
     * referenced template, validates inputs, substitutes {@code $\{{ inputs.X }}}
     * placeholders, and returns the resolved YAML.  If no {@code extends:} key is
     * present, returns {@code yamlContent} unchanged.
     *
     * <p>Supports remote templates via {@code extends.repository} referencing
     * a named entry in {@code resources.repositories} (Azure-DevOps style):
     * <pre>
     * resources:
     *   repositories:
     *     - repository: shared-templates
     *       type: git
     *       name: https://github.com/org/shared-templates.git
     *       ref: main
     *
     * extends:
     *   template: pipelines/build.yaml
     *   repository: shared-templates
     *   inputs:
     *     jdk: "17"
     * </pre>
     *
     * @param yamlContent raw YAML string (may contain {@code extends:})
     * @param baseDir     directory used to resolve relative template paths (local templates)
     * @return YAML string with template fully resolved
     * @throws YamlParseException on missing templates, invalid inputs, or circular references
     */
    @SuppressWarnings("unchecked")
    public static String resolve(String yamlContent, File baseDir) throws YamlParseException {
        return resolve(yamlContent, baseDir, new HashSet<>(), 0, new RemoteTemplateLoader());
    }

    @SuppressWarnings("unchecked")
    private static String resolve(String yamlContent, File baseDir, Set<String> visited, int depth,
                                  RemoteTemplateLoader remoteLoader)
            throws YamlParseException {
        if (depth > MAX_DEPTH) {
            throw new YamlParseException(
                    "Template extends: depth limit (" + MAX_DEPTH + ") exceeded. Check for circular template references.");
        }

        // Quick check: does the YAML have an 'extends:' key?
        if (!yamlContent.contains("extends:")) {
            return yamlContent;
        }

        // Parse the minimal structure needed - just extract the extends block via simple string search
        // We use a lightweight approach: parse only the extends section with a simple YAML loader
        Map<String, Object> root;
        try {
            org.yaml.snakeyaml.Yaml yaml = buildSafeYaml();
            root = yaml.load(yamlContent);
        } catch (Exception e) {
            throw new YamlParseException("Failed to parse YAML for template resolution: " + e.getMessage(), e);
        }

        if (root == null || !root.containsKey("extends")) {
            return yamlContent;
        }

        Object extendsVal = root.get("extends");
        if (!(extendsVal instanceof Map)) {
            throw new YamlParseException("'extends:' must be a map with 'template:' and optional 'inputs:' keys.");
        }

        Map<String, Object> extendsMap = (Map<String, Object>) extendsVal;
        String templatePath = extendsMap.get("template") != null ? extendsMap.get("template").toString() : null;
        if (templatePath == null) {
            throw new YamlParseException("'extends.template:' is required.");
        }

        Map<String, Object> suppliedInputs = new HashMap<>();
        if (extendsMap.get("inputs") instanceof Map) {
            suppliedInputs = (Map<String, Object>) extendsMap.get("inputs");
        }

        // Determine the effective base directory for resolving the template path.
        // If extends.repository is set, clone/fetch the remote repo and use its root.
        File effectiveBaseDir = baseDir;
        String repositoryAlias = extendsMap.get("repository") != null ? extendsMap.get("repository").toString() : null;
        if (repositoryAlias != null) {
            Map<String, Object> resources = root.get("resources") instanceof Map
                    ? (Map<String, Object>) root.get("resources") : null;
            effectiveBaseDir = remoteLoader.resolve(repositoryAlias, resources);
        }

        if (effectiveBaseDir == null) {
            throw new YamlParseException(
                    "Template 'extends:' requires a base directory to resolve '" + templatePath + "'.");
        }

        Path resolved = effectiveBaseDir.toPath().resolve(templatePath).normalize();
        String canonicalPath;
        try {
            canonicalPath = resolved.toFile().getCanonicalPath();
        } catch (IOException e) {
            throw new YamlParseException("Could not resolve template path '" + templatePath + "': " + e.getMessage(), e);
        }

        if (visited.contains(canonicalPath)) {
            throw new YamlParseException(
                    "Circular template reference detected: '" + templatePath + "' is already being extended.");
        }

        if (!resolved.toFile().exists()) {
            throw new YamlParseException(
                    "Template file not found: '" + templatePath + "' (resolved to: " + canonicalPath + ")");
        }

        String templateContent;
        try {
            templateContent = Files.readString(resolved, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new YamlParseException("Could not read template '" + templatePath + "': " + e.getMessage(), e);
        }

        // Parse template to extract declared inputs for validation
        Map<String, Object> templateRoot;
        try {
            org.yaml.snakeyaml.Yaml yaml = buildSafeYaml();
            templateRoot = yaml.load(templateContent);
        } catch (Exception e) {
            throw new YamlParseException("Failed to parse template '" + templatePath + "': " + e.getMessage(), e);
        }

        Map<String, Object> resolvedInputs = resolveInputs(templateRoot, suppliedInputs, templatePath);

        // Substitute all ${{ inputs.X }} placeholders in the template
        String substituted = substituteInputs(templateContent, resolvedInputs);

        // Remove the 'inputs:' declaration block from the resolved template
        substituted = stripInputsBlock(substituted);

        // Recurse: the template itself might extend another template
        Set<String> childVisited = new HashSet<>(visited);
        childVisited.add(canonicalPath);
        File templateBaseDir = resolved.toFile().getParentFile();
        return resolve(substituted, templateBaseDir, childVisited, depth + 1, remoteLoader);
    }

    // -----------------------------------------------------------------------
    // Input validation and resolution
    // -----------------------------------------------------------------------

    @SuppressWarnings("unchecked")
    private static Map<String, Object> resolveInputs(
            Map<String, Object> templateRoot,
            Map<String, Object> suppliedInputs,
            String templatePath) throws YamlParseException {

        Map<String, Object> resolved = new HashMap<>();
        if (!templateRoot.containsKey("inputs")) {
            return suppliedInputs; // No declared inputs - accept all supplied
        }

        Object inputsSpec = templateRoot.get("inputs");
        if (!(inputsSpec instanceof List)) {
            throw new YamlParseException("Template '" + templatePath + "': 'inputs:' must be a list of {name, type, default?, required?} maps.");
        }

        for (Object item : (List<?>) inputsSpec) {
            if (!(item instanceof Map)) continue;
            Map<String, Object> spec = (Map<String, Object>) item;
            String name = spec.get("name") != null ? spec.get("name").toString() : null;
            if (name == null) continue;

            boolean required = Boolean.TRUE.equals(spec.get("required"));
            Object defaultVal = spec.get("default");
            Object supplied = suppliedInputs.get(name);

            if (supplied != null) {
                resolved.put(name, supplied.toString());
            } else if (defaultVal != null) {
                resolved.put(name, defaultVal.toString());
            } else if (required) {
                throw new YamlParseException(
                        "Template '" + templatePath + "': required input '" + name + "' was not supplied.");
            }
        }

        return resolved;
    }

    // -----------------------------------------------------------------------
    // Placeholder substitution
    // -----------------------------------------------------------------------

    private static String substituteInputs(String template, Map<String, Object> inputs) {
        Matcher m = PLACEHOLDER.matcher(template);
        StringBuilder sb = new StringBuilder();
        while (m.find()) {
            String inputName = m.group(1);
            Object value = inputs.get(inputName);
            String replacement = value != null ? Matcher.quoteReplacement(value.toString()) : m.group(0);
            m.appendReplacement(sb, replacement);
        }
        m.appendTail(sb);
        return sb.toString();
    }

    // -----------------------------------------------------------------------
    // Strip 'inputs:' declaration block from resolved template
    // -----------------------------------------------------------------------

    private static String stripInputsBlock(String yaml) {
        // Remove the top-level 'inputs:' block (list) from the template output -
        // it was only a declaration and should not appear in the final YAML.
        return yaml.replaceFirst("(?m)^inputs:[\\s\\S]*?(?=^\\S|\\z)", "");
    }

    // -----------------------------------------------------------------------
    // Safe SnakeYAML instance
    // -----------------------------------------------------------------------

    private static org.yaml.snakeyaml.Yaml buildSafeYaml() {
        org.yaml.snakeyaml.LoaderOptions options = new org.yaml.snakeyaml.LoaderOptions();
        options.setMaxAliasesForCollections(50);
        options.setNestingDepthLimit(50);
        options.setCodePointLimit(1024 * 1024);
        return new org.yaml.snakeyaml.Yaml(
                new org.yaml.snakeyaml.constructor.SafeConstructor(options));
    }
}
