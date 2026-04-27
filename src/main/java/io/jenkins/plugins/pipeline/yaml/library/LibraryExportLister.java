package io.jenkins.plugins.pipeline.yaml.library;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Utility for listing available library exports from a {@link YamlLibraryRegistry}.
 * Used by the Snippet Generator and live validation to show available exports.
 */
public class LibraryExportLister {

    private LibraryExportLister() {}

    /**
     * An available export entry for UI display.
     */
    public record ExportInfo(
            String alias,
            String exportName,
            String kind,
            String description,
            String referenceSnippet,
            List<InputInfo> inputs
    ) {}

    /**
     * An input descriptor for UI display.
     */
    public record InputInfo(
            String name,
            String type,
            boolean required,
            String defaultValue
    ) {}

    /**
     * Lists all available exports from all loaded libraries.
     *
     * @param registry the library registry
     * @return map of kind ("steps", "stages", "scripts", "pipelines") to list of exports
     */
    public static Map<String, List<ExportInfo>> listAll(YamlLibraryRegistry registry) {
        if (registry == null || registry.isEmpty()) {
            return Collections.emptyMap();
        }

        Map<String, List<ExportInfo>> result = new LinkedHashMap<>();
        result.put("steps", new ArrayList<>());
        result.put("stages", new ArrayList<>());
        result.put("scripts", new ArrayList<>());
        result.put("pipelines", new ArrayList<>());

        for (var entry : registry.all().entrySet()) {
            String alias = entry.getKey();
            LoadedLibrary lib = entry.getValue();
            if (!lib.hasManifest()) continue;

            YamlLibraryManifest manifest = lib.manifest();
            if (manifest == null) continue;
            YamlLibraryManifest.Exports exports = manifest.getExports();
            if (exports == null) continue;

            addExports(alias, "steps", exports.getSteps(), result);
            addExports(alias, "stages", exports.getStages(), result);
            addExports(alias, "scripts", exports.getScripts(), result);
            addExports(alias, "pipelines", exports.getPipelines(), result);
        }

        return result;
    }

    /**
     * Generates a YAML snippet for using an export.
     */
    public static String generateSnippet(String alias, String exportName, String kind,
                                          List<YamlLibraryManifest.InputDescriptor> inputs) {
        StringBuilder sb = new StringBuilder();
        sb.append("- use: ").append(alias).append("/").append(exportName).append("\n");

        if ("scripts".equals(kind)) {
            sb.append("  as: RESULT\n");
        }

        if (inputs != null && !inputs.isEmpty()) {
            sb.append("  inputs:\n");
            for (YamlLibraryManifest.InputDescriptor input : inputs) {
                String val = input.getDefaultValue() != null
                        ? input.getDefaultValue().toString()
                        : "<" + input.getType() + ">";
                sb.append("    ").append(input.getName()).append(": ").append(val).append("\n");
            }
        }

        return sb.toString();
    }

    private static void addExports(String alias, String kind,
                                    List<YamlLibraryManifest.ExportEntry> entries,
                                    Map<String, List<ExportInfo>> result) {
        for (YamlLibraryManifest.ExportEntry export : entries) {
            List<InputInfo> inputs = new ArrayList<>();
            if (export.getInputs() != null) {
                for (YamlLibraryManifest.InputDescriptor input : export.getInputs()) {
                    inputs.add(new InputInfo(
                            input.getName(),
                            input.getType(),
                            input.isRequired(),
                            input.getDefaultValue() != null ? input.getDefaultValue().toString() : null
                    ));
                }
            }

            String snippet = generateSnippet(alias, export.getName(), kind, export.getInputs());

            result.get(kind).add(new ExportInfo(
                    alias,
                    export.getName(),
                    kind,
                    export.getDescription(),
                    snippet,
                    inputs
            ));
        }
    }
}
