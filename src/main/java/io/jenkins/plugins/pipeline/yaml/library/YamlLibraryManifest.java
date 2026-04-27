package io.jenkins.plugins.pipeline.yaml.library;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonSetter;
import com.fasterxml.jackson.annotation.Nulls;
import io.jenkins.plugins.pipeline.yaml.definition.YamlParseException;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * POJO for the {@code library.yaml} manifest at the root of a YAML shared library.
 *
 * <pre>
 * schemaVersion: 1
 * name: my-platform-lib
 * version: "1.4.0"
 * description: Platform team's shared CI building blocks.
 * maintainers:
 *   - platform-team@example.com
 * exports:
 *   steps:
 *     - name: buildMaven
 *       file: steps/build-maven.yaml
 *       inputs:
 *         - name: jdk
 *           type: string
 *           default: "17"
 *   stages: [...]
 *   scripts: [...]
 *   pipelines: [...]
 * </pre>
 */
public class YamlLibraryManifest {

    private static final Pattern EXPORT_NAME_PATTERN = Pattern.compile("[a-zA-Z][a-zA-Z0-9_-]*");
    private static final Set<String> VALID_INPUT_TYPES = Set.of("string", "int", "boolean", "list", "map");
    private static final Set<String> VALID_RETURN_TYPES = Set.of("string", "int", "boolean", "list", "map");

    @JsonProperty("schemaVersion")
    private Integer schemaVersion;

    @JsonProperty("name")
    private String name;

    @JsonProperty("version")
    private String version;

    @JsonProperty("description")
    private String description;

    @JsonProperty("maintainers")
    @JsonSetter(nulls = Nulls.AS_EMPTY)
    private List<String> maintainers = new ArrayList<>();

    @JsonProperty("exports")
    private Exports exports;

    // --- nested types ---

    public static class Exports {
        @JsonProperty("steps")
        @JsonSetter(nulls = Nulls.AS_EMPTY)
        private List<ExportEntry> steps = new ArrayList<>();

        @JsonProperty("stages")
        @JsonSetter(nulls = Nulls.AS_EMPTY)
        private List<ExportEntry> stages = new ArrayList<>();

        @JsonProperty("scripts")
        @JsonSetter(nulls = Nulls.AS_EMPTY)
        private List<ExportEntry> scripts = new ArrayList<>();

        @JsonProperty("pipelines")
        @JsonSetter(nulls = Nulls.AS_EMPTY)
        private List<ExportEntry> pipelines = new ArrayList<>();

        public List<ExportEntry> getSteps() { return steps; }
        public void setSteps(List<ExportEntry> steps) { this.steps = steps; }
        public List<ExportEntry> getStages() { return stages; }
        public void setStages(List<ExportEntry> stages) { this.stages = stages; }
        public List<ExportEntry> getScripts() { return scripts; }
        public void setScripts(List<ExportEntry> scripts) { this.scripts = scripts; }
        public List<ExportEntry> getPipelines() { return pipelines; }
        public void setPipelines(List<ExportEntry> pipelines) { this.pipelines = pipelines; }

        public boolean isEmpty() {
            return steps.isEmpty() && stages.isEmpty() && scripts.isEmpty() && pipelines.isEmpty();
        }
    }

    public static class ExportEntry {
        @JsonProperty("name")
        private String name;

        @JsonProperty("file")
        private String file;

        @JsonProperty("description")
        private String description;

        @JsonProperty("inputs")
        @JsonSetter(nulls = Nulls.AS_EMPTY)
        private List<InputDescriptor> inputs = new ArrayList<>();

        @JsonProperty("returns")
        private String returns;

        public String getName() { return name; }
        public void setName(String name) { this.name = name; }
        public String getFile() { return file; }
        public void setFile(String file) { this.file = file; }
        public String getDescription() { return description; }
        public void setDescription(String description) { this.description = description; }
        public List<InputDescriptor> getInputs() { return inputs; }
        public void setInputs(List<InputDescriptor> inputs) { this.inputs = inputs; }
        public String getReturns() { return returns; }
        public void setReturns(String returns) { this.returns = returns; }
    }

    public static class InputDescriptor {
        @JsonProperty("name")
        private String name;

        @JsonProperty("type")
        private String type;

        @JsonProperty("required")
        private Boolean required;

        @JsonProperty("default")
        private Object defaultValue;

        @JsonProperty("description")
        private String description;

        @JsonProperty("enum")
        private List<Object> enumValues;

        public String getName() { return name; }
        public void setName(String name) { this.name = name; }
        public String getType() { return type; }
        public void setType(String type) { this.type = type; }
        public Boolean getRequired() { return required; }
        public void setRequired(Boolean required) { this.required = required; }
        public Object getDefaultValue() { return defaultValue; }
        public void setDefaultValue(Object defaultValue) { this.defaultValue = defaultValue; }
        public String getDescription() { return description; }
        public void setDescription(String description) { this.description = description; }
        public List<Object> getEnumValues() { return enumValues; }
        public void setEnumValues(List<Object> enumValues) { this.enumValues = enumValues; }

        public boolean isRequired() {
            return required != null && required;
        }
    }

    // --- getters/setters ---

    public Integer getSchemaVersion() { return schemaVersion; }
    public void setSchemaVersion(Integer schemaVersion) { this.schemaVersion = schemaVersion; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getVersion() { return version; }
    public void setVersion(String version) { this.version = version; }
    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }
    public List<String> getMaintainers() { return maintainers; }
    public void setMaintainers(List<String> maintainers) { this.maintainers = maintainers; }
    public Exports getExports() { return exports; }
    public void setExports(Exports exports) { this.exports = exports; }

    // --- validation ---

    /**
     * Validates this manifest, throwing {@link YamlParseException} on any errors.
     * Call after Jackson deserialization.
     *
     * @param libraryRoot the checkout root, used for path-traversal validation on
     *                    export {@code file:} fields
     */
    public void validate(Path libraryRoot) throws YamlParseException {
        if (schemaVersion == null) {
            throw new YamlParseException("library.yaml: 'schemaVersion' is required.");
        }
        if (schemaVersion != 1) {
            throw new YamlParseException("library.yaml: unsupported schemaVersion " + schemaVersion + ". Expected 1.");
        }
        if (name == null || name.isBlank()) {
            throw new YamlParseException("library.yaml: 'name' is required.");
        }
        if (version == null || version.isBlank()) {
            throw new YamlParseException("library.yaml: 'version' is required.");
        }
        if (exports == null || exports.isEmpty()) {
            throw new YamlParseException("library.yaml: 'exports' must declare at least one step, stage, script, or pipeline export.");
        }

        validateExportList("steps", exports.steps, libraryRoot, false);
        validateExportList("stages", exports.stages, libraryRoot, false);
        validateExportList("scripts", exports.scripts, libraryRoot, true);
        validateExportList("pipelines", exports.pipelines, libraryRoot, false);
    }

    private void validateExportList(String kind, List<ExportEntry> entries, Path libraryRoot,
                                    boolean expectReturns) throws YamlParseException {
        Set<String> names = new HashSet<>();
        for (ExportEntry entry : entries) {
            if (entry.name == null || entry.name.isBlank()) {
                throw new YamlParseException("library.yaml exports." + kind + ": 'name' is required on every export entry.");
            }
            if (!EXPORT_NAME_PATTERN.matcher(entry.name).matches()) {
                throw new YamlParseException("library.yaml exports." + kind + "['" + entry.name
                        + "']: name must match [a-zA-Z][a-zA-Z0-9_-]* pattern.");
            }
            if (!names.add(entry.name)) {
                throw new YamlParseException("library.yaml exports." + kind
                        + ": duplicate export name '" + entry.name + "'.");
            }
            if (entry.file == null || entry.file.isBlank()) {
                throw new YamlParseException("library.yaml exports." + kind + "['" + entry.name + "']: 'file' is required.");
            }

            // Path traversal check
            validateFilePath(kind, entry.name, entry.file, libraryRoot);

            if (expectReturns && entry.returns != null && !VALID_RETURN_TYPES.contains(entry.returns)) {
                throw new YamlParseException("library.yaml exports." + kind + "['" + entry.name
                        + "']: 'returns' must be one of " + VALID_RETURN_TYPES + ". Got: " + entry.returns);
            }

            validateInputDescriptors(kind, entry.name, entry.inputs);
        }
    }

    private void validateFilePath(String kind, String exportName, String filePath, Path libraryRoot)
            throws YamlParseException {
        Path resolved = libraryRoot.resolve(filePath).normalize();
        if (!resolved.startsWith(libraryRoot.normalize())) {
            throw new YamlParseException("library.yaml exports." + kind + "['" + exportName
                    + "']: file path '" + filePath + "' escapes the library root (path traversal rejected).");
        }
    }

    private void validateInputDescriptors(String kind, String exportName, List<InputDescriptor> inputs)
            throws YamlParseException {
        if (inputs == null) return;
        Set<String> inputNames = new HashSet<>();
        for (InputDescriptor input : inputs) {
            if (input.name == null || input.name.isBlank()) {
                throw new YamlParseException("library.yaml exports." + kind + "['" + exportName
                        + "']: every input must have a 'name'.");
            }
            if (!inputNames.add(input.name)) {
                throw new YamlParseException("library.yaml exports." + kind + "['" + exportName
                        + "']: duplicate input name '" + input.name + "'.");
            }
            if (input.type == null || input.type.isBlank()) {
                throw new YamlParseException("library.yaml exports." + kind + "['" + exportName
                        + "'].inputs['" + input.name + "']: 'type' is required.");
            }
            if (!VALID_INPUT_TYPES.contains(input.type)) {
                throw new YamlParseException("library.yaml exports." + kind + "['" + exportName
                        + "'].inputs['" + input.name + "']: type must be one of " + VALID_INPUT_TYPES
                        + ". Got: '" + input.type + "'.");
            }

            // Default-vs-type mismatch check
            if (input.defaultValue != null) {
                validateDefaultType(kind, exportName, input);
            }
        }
    }

    private void validateDefaultType(String kind, String exportName, InputDescriptor input) throws YamlParseException {
        String prefix = "library.yaml exports." + kind + "['" + exportName + "'].inputs['" + input.name + "']";
        Object val = input.defaultValue;
        switch (input.type) {
            case "string" -> {
                if (!(val instanceof String)) {
                    throw new YamlParseException(prefix + ": default value must be a string. Got: " + val.getClass().getSimpleName());
                }
            }
            case "int" -> {
                if (!(val instanceof Integer) && !(val instanceof Long)) {
                    throw new YamlParseException(prefix + ": default value must be an integer. Got: " + val.getClass().getSimpleName());
                }
            }
            case "boolean" -> {
                if (!(val instanceof Boolean)) {
                    throw new YamlParseException(prefix + ": default value must be a boolean. Got: " + val.getClass().getSimpleName());
                }
            }
            case "list" -> {
                if (!(val instanceof List)) {
                    throw new YamlParseException(prefix + ": default value must be a list. Got: " + val.getClass().getSimpleName());
                }
            }
            case "map" -> {
                if (!(val instanceof java.util.Map)) {
                    throw new YamlParseException(prefix + ": default value must be a map. Got: " + val.getClass().getSimpleName());
                }
            }
            default -> { /* already validated above */ }
        }
    }

    // --- lookup helpers ---

    /**
     * Finds an export by name across all export kinds. Returns null if no manifest
     * or no matching export.
     */
    public ExportEntry findExport(String exportName) {
        if (exports == null) return null;
        for (ExportEntry e : exports.steps) {
            if (exportName.equals(e.name)) return e;
        }
        for (ExportEntry e : exports.stages) {
            if (exportName.equals(e.name)) return e;
        }
        for (ExportEntry e : exports.scripts) {
            if (exportName.equals(e.name)) return e;
        }
        for (ExportEntry e : exports.pipelines) {
            if (exportName.equals(e.name)) return e;
        }
        return null;
    }

    /**
     * Returns the export kind ("steps", "stages", "scripts", "pipelines") for a given
     * export name, or null if not found.
     */
    public String findExportKind(String exportName) {
        if (exports == null) return null;
        for (ExportEntry e : exports.steps) {
            if (exportName.equals(e.name)) return "steps";
        }
        for (ExportEntry e : exports.stages) {
            if (exportName.equals(e.name)) return "stages";
        }
        for (ExportEntry e : exports.scripts) {
            if (exportName.equals(e.name)) return "scripts";
        }
        for (ExportEntry e : exports.pipelines) {
            if (exportName.equals(e.name)) return "pipelines";
        }
        return null;
    }
}
