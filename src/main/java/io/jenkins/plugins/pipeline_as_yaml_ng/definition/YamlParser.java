package io.jenkins.plugins.pipeline_as_yaml_ng.definition;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.PipelineRoot;
import io.jenkins.plugins.pipeline_as_yaml_ng.template.TemplateResolver;
import org.yaml.snakeyaml.LoaderOptions;

import java.io.File;
import java.io.IOException;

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
        return parse(yaml, null);
    }

    /**
     * Parses a YAML string into a {@link PipelineRoot}, resolving any {@code !include}
     * tags relative to {@code baseDir} (Step 17).
     *
     * @param yaml    the raw YAML content
     * @param baseDir directory used to resolve {@code !include} paths; may be {@code null}
     *                to disable include support
     * @return parsed model root
     * @throws YamlParseException on parse errors, missing schemaVersion, or include errors
     */
    public PipelineRoot parse(String yaml, File baseDir) throws YamlParseException {
        if (yaml == null || yaml.isBlank()) {
            throw new YamlParseException("YAML content is empty.");
        }

        // YAML spec forbids tabs for indentation. Replace leading tabs with
        // spaces, sensing the indent width from existing space-indented lines.
        if (yaml.indexOf('\t') >= 0) {
            yaml = convertLeadingTabs(yaml);
        }

        // Resolve !include tags before Jackson sees the YAML (Step 17)
        if (baseDir != null) {
            yaml = IncludeResolver.resolve(yaml, baseDir);
        }

        // Resolve extends: template references (Steps 18/19)
        yaml = TemplateResolver.resolve(yaml, baseDir);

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
}
