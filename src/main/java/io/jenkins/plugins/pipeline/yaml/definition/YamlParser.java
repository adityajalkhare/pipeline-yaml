package io.jenkins.plugins.pipeline.yaml.definition;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import hudson.model.Item;
import io.jenkins.plugins.pipeline.yaml.library.LibraryLock;
import io.jenkins.plugins.pipeline.yaml.library.RemoteTemplateLoader;
import io.jenkins.plugins.pipeline.yaml.library.UseDirectiveResolver;
import io.jenkins.plugins.pipeline.yaml.library.YamlLibraryLoader;
import io.jenkins.plugins.pipeline.yaml.library.YamlLibraryRegistry;
import io.jenkins.plugins.pipeline.yaml.model.PipelineRoot;
import org.yaml.snakeyaml.LoaderOptions;

import java.io.File;
import java.io.IOException;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import edu.umd.cs.findbugs.annotations.CheckForNull;

/**
 * Parses YAML pipeline files into the {@link PipelineRoot} model.
 *
 * Security limits applied to SnakeYAML's {@link LoaderOptions}:
 * <ul>
 *   <li>Alias expansion depth limit: 50 - prevents YAML alias bomb attacks</li>
 *   <li>Max document size: 5MB - prevents memory exhaustion</li>
 *   <li>Max aliases for collections: 50 - additional protection</li>
 * </ul>
 *
 * The limit values are intentionally conservative defaults. They can be
 * overridden via JCasC plugin configuration (Phase 5, step 50).
 */
public class YamlParser {

    static final int ALIAS_DEPTH_LIMIT = 50;
    static final int MAX_ALIASES_FOR_COLLECTIONS = 50;
    static final int MAX_DOCUMENT_SIZE_MB = 1;
    static final int MAX_DOCUMENT_SIZE_BYTES = MAX_DOCUMENT_SIZE_MB * 1024 * 1024;

    private final ObjectMapper mapper;

    public YamlParser() {
        LoaderOptions loaderOptions = new LoaderOptions();
        loaderOptions.setMaxAliasesForCollections(MAX_ALIASES_FOR_COLLECTIONS);
        loaderOptions.setNestingDepthLimit(ALIAS_DEPTH_LIMIT);
        loaderOptions.setCodePointLimit(MAX_DOCUMENT_SIZE_BYTES);

        YAMLFactory yamlFactory = YAMLFactory.builder()
            .loaderOptions(loaderOptions)
            .build();

        mapper = new ObjectMapper(yamlFactory);
        mapper.configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, true);
    }

    /**
     * Parses a YAML string into a {@link PipelineRoot}.
     *
     * @param yaml the raw YAML content from Jenkinsfile.yaml
     * @return parsed model root
     * @throws YamlParseException if the YAML is invalid, the schemaVersion is missing,
     *                             or the content violates safety limits
     */
    public PipelineRoot parse(String yaml) throws YamlParseException {
        return parse(yaml, null, null);
    }

    /**
     * Parses a YAML string into a {@link PipelineRoot}, resolving any
     * {@code yamlLibraries:} / {@code use:} directives relative to {@code baseDir}.
     *
     * @param yaml    the raw YAML content
     * @param baseDir directory used to resolve local library paths; may be {@code null}
     * @return parsed model root
     * @throws YamlParseException on parse errors or missing schemaVersion
     */
    public PipelineRoot parse(String yaml, File baseDir) throws YamlParseException {
        return parse(yaml, baseDir, null);
    }

    /**
     * Same as {@link #parse(String, File)} but threads a Jenkins {@link Item}
     * context through for cross-repo library resolution with credentials.
     */
    public PipelineRoot parse(String yaml, @CheckForNull File baseDir, @CheckForNull Item context) throws YamlParseException {
        if (yaml == null || yaml.isBlank()) {
            throw new YamlParseException("YAML content is empty.");
        }

        // YAML spec forbids tabs for indentation. Replace leading tabs with
        // spaces, sensing the indent width from existing space-indented lines.
        if (yaml.indexOf('\t') >= 0) {
            yaml = convertLeadingTabs(yaml);
        }

        // Resolve yamlLibraries + use: directives (Phase 7.1-7.4)
        // This runs BEFORE Jackson so that use: keys are removed from the tree.
        yaml = resolveLibraries(yaml, baseDir, context);

        PipelineRoot root;
        try {
            root = mapper.readValue(yaml, PipelineRoot.class);
        } catch (IOException e) {
            throw new YamlParseException("Failed to parse YAML: " + e.getMessage(), e);
        }

        if (root.getSchemaVersion() == null) {
            throw new YamlParseException(
                "schemaVersion is required. Add 'schemaVersion: 1' to your Jenkinsfile.yaml. " +
                "This field is required to ensure old pipelines keep working when the plugin upgrades.");
        }

        if (root.getPipeline() == null && !hasScriptedKey(yaml)) {
            throw new YamlParseException(
                "YAML must contain a 'pipeline:' key (declarative) or 'scripted:' key (scripted). " +
                "Neither was found.");
        }

        return root;
    }

    private boolean hasScriptedKey(String yaml) {
        // Quick check - full scripted support is Phase 2
        return yaml.contains("scripted:");
    }

    /**
     * Converts tabs in leading whitespace to spaces. Handles pure-tab,
     * pure-space, and mixed (space+tab) indentation. The tab width is
     * detected from existing space-indented lines; falls back to 2.
     */
    public static String convertLeadingTabs(String yaml) {
        String[] lines = yaml.split("\n", -1);

        // Detect indent unit from space-indented lines
        int indentUnit = Integer.MAX_VALUE;
        for (String line : lines) {
            if (line.isEmpty() || line.charAt(0) != ' ') continue;
            int spaces = 0;
            while (spaces < line.length() && line.charAt(spaces) == ' ') spaces++;
            if (spaces > 0 && spaces < line.length()) {
                indentUnit = Math.min(indentUnit, spaces);
            }
        }
        if (indentUnit == Integer.MAX_VALUE) indentUnit = 2;

        String pad = " ".repeat(indentUnit);
        StringBuilder sb = new StringBuilder();
        for (int idx = 0; idx < lines.length; idx++) {
            String line = lines[idx];
            // Walk leading whitespace, replacing each tab with `indentUnit` spaces
            int i = 0;
            StringBuilder prefix = new StringBuilder();
            while (i < line.length()) {
                char c = line.charAt(i);
                if (c == '\t') {
                    prefix.append(pad);
                } else if (c == ' ') {
                    prefix.append(' ');
                } else {
                    break;
                }
                i++;
            }
            sb.append(prefix).append(line.substring(i));
            if (idx < lines.length - 1) sb.append('\n');
        }
        return sb.toString();
    }

    public ObjectMapper getMapper() {
        return mapper;
    }

    /** Library locks from the most recent parse, for capture by the build action. */
    private List<LibraryLock> lastLibraryLocks = Collections.emptyList();

    /**
     * Returns the library lock entries from the most recent {@link #parse} call.
     * Empty if no {@code yamlLibraries:} were declared.
     */
    public List<LibraryLock> getLastLibraryLocks() {
        return lastLibraryLocks;
    }

    /**
     * Resolves {@code yamlLibraries:} and {@code use:} directives in the YAML.
     * Runs between tab conversion and Jackson deserialization.
     */
    @SuppressWarnings("unchecked")
    private String resolveLibraries(String yaml, @CheckForNull File baseDir, @CheckForNull Item context)
            throws YamlParseException {
        // Quick check: if no yamlLibraries, skip entirely
        if (!yaml.contains("yamlLibraries:")) {
            lastLibraryLocks = Collections.emptyList();
            return yaml;
        }

        // Parse minimal root to extract yamlLibraries and resources blocks
        org.yaml.snakeyaml.Yaml snakeYaml = buildSafeSnakeYaml();
        Map<String, Object> root;
        try {
            root = snakeYaml.load(yaml);
        } catch (Exception e) {
            // Let Jackson handle the real error later
            lastLibraryLocks = Collections.emptyList();
            return yaml;
        }
        if (root == null || !root.containsKey("yamlLibraries")) {
            lastLibraryLocks = Collections.emptyList();
            return yaml;
        }

        Object yamlLibsRaw = root.get("yamlLibraries");
        if (!(yamlLibsRaw instanceof List<?>)) {
            throw new YamlParseException("yamlLibraries: must be a list.");
        }

        Map<String, Object> resources = root.get("resources") instanceof Map
                ? (Map<String, Object>) root.get("resources") : null;

        YamlLibraryLoader loader = new YamlLibraryLoader();
        RemoteTemplateLoader remoteLoader = new RemoteTemplateLoader();
        YamlLibraryRegistry registry = YamlLibraryRegistry.build(
                (List<Map<String, Object>>) yamlLibsRaw, resources, context, loader, remoteLoader,
                baseDir != null ? baseDir.toPath() : null);

        lastLibraryLocks = registry.getLocks();

        // Resolve use: directives
        return UseDirectiveResolver.resolve(yaml, registry);
    }

    private static org.yaml.snakeyaml.Yaml buildSafeSnakeYaml() {
        org.yaml.snakeyaml.LoaderOptions opts = new org.yaml.snakeyaml.LoaderOptions();
        opts.setMaxAliasesForCollections(50);
        opts.setNestingDepthLimit(50);
        opts.setCodePointLimit(1024 * 1024);
        return new org.yaml.snakeyaml.Yaml(opts);
    }
}
