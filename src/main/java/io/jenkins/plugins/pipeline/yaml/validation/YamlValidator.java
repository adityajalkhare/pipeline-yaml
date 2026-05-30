package io.jenkins.plugins.pipeline.yaml.validation;

import com.fasterxml.jackson.core.JsonLocation;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import io.jenkins.plugins.pipeline.yaml.definition.YamlParser;
import org.yaml.snakeyaml.LoaderOptions;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Set;
import java.util.TreeMap;
import java.util.HashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Multi-error YAML validator. Collects all detectable problems in one pass. */
public class YamlValidator {

    private static final int MAX_ALIASES = 50;
    private static final int NESTING_DEPTH = 50;
    private static final int MAX_BYTES = 1024 * 1024;

    private static final Pattern DANGLING_QUOTE = Pattern.compile("^[ \\t]*-?\\s*\\w[\\w-]*:\\s+(.+)$");
    private static final Pattern YAML_LINE_PATTERN = Pattern.compile("in 'reader',\\s*line (\\d+),\\s*column \\d+:");
    private static final Pattern KEY_PATTERN = Pattern.compile("^([ ]*)([\\w][\\w.-]*)\\s*:");
    private static final Pattern LIST_ITEM_PATTERN = Pattern.compile("^([ ]*)- ");

    private static final Set<String> KNOWN_ROOT_KEYS = Set.of(
            "pipeline", "scripted", "properties", "vars", "schemaVersion",
            "commands", "libraries", "helpers", "resources", "yamlLibraries", "use");

    /** Validates raw YAML and returns every problem found (empty list = valid). */
    public List<ValidationIssue> validate(String yaml) {
        List<ValidationIssue> issues = new ArrayList<>();
        if (yaml == null || yaml.isBlank()) {
            issues.add(ValidationIssue.error(0, "root", "YAML content is empty."));
            return issues;
        }

        if (yaml.indexOf('\t') >= 0) yaml = YamlParser.convertLeadingTabs(yaml);

        lintRawYaml(yaml, issues); // Phase 0: pre-parse lint

        JsonNode root = null;
        try {
            ObjectMapper mapper = buildMapper();
            root = mapper.readTree(yaml);
        } catch (IOException e) {
            int[] lines = extractAllLinesFromMessage(e.getMessage());
            int line = lines.length > 0 ? lines[0] : 0;
            // ObjectMapper.readTree(String) only throws JsonProcessingException
            // (and its subclasses), so the runtime location lookup is always available.
            if (line == 0) {
                JsonLocation loc = ((JsonProcessingException) e).getLocation();
                if (loc != null) line = loc.getLineNr();
            }
            String prefix = "Parse error";
            if (lines.length >= 2) {
                prefix = "Parse error (lines " + lines[0] + "-" + lines[lines.length - 1] + ")";
            } else if (line > 0) {
                prefix = "Parse error (line " + line + ")";
            }
            issues.add(ValidationIssue.error(line, "root", prefix + ": " + e.getMessage()));
            return issues; // Can't do structural checks without a tree
        }

        if (root == null || root.isNull()) {
            issues.add(ValidationIssue.error(1, "root", "Document is empty or null."));
            return issues;
        }

        validateRoot(root, issues, yaml); // Phase 2: structural checks
        return issues;
    }

    private void validateRoot(JsonNode root, List<ValidationIssue> issues, String rawYaml) {
        boolean hasPipeline = root.has("pipeline") && !root.get("pipeline").isNull();
        boolean hasScripted = root.has("scripted") && !root.get("scripted").isNull();
        if (!hasPipeline && !hasScripted) {
            issues.add(ValidationIssue.error(1, "root",
                    "Top-level 'pipeline:' (declarative) or 'scripted:' (scripted) key is required."));
        }

        if (hasPipeline && hasScripted) {
            issues.add(ValidationIssue.error(1, "root",
                    "Cannot use both 'pipeline:' and 'scripted:' in the same file. Choose one."));
        }

        if (hasPipeline) {
            JsonNode pipeline = root.get("pipeline");
            boolean hasDeclParams = pipeline.has("parameters") && !pipeline.get("parameters").isNull();
            boolean hasDeclTriggers = pipeline.has("triggers") && !pipeline.get("triggers").isNull();
            boolean hasPropertiesPreamble = root.has("properties") && !root.get("properties").isNull();
            if (hasDeclParams && hasPropertiesPreamble) {
                issues.add(ValidationIssue.error(
                        lineOf(rawYaml, "properties"),
                        "properties",
                        "Cannot use both declarative 'pipeline.parameters:' and top-level 'properties:'. " +
                        "Use one approach: either 'pipeline.parameters:' (declarative) or 'properties:' preamble (scripted-style), not both."));
            }
            if (hasDeclTriggers && hasPropertiesPreamble) {
                issues.add(ValidationIssue.error(
                        lineOf(rawYaml, "properties"),
                        "properties",
                        "Cannot use both declarative 'pipeline.triggers:' and top-level 'properties:'. " +
                        "Use one approach: either 'pipeline.triggers:' (declarative) or 'properties:' preamble (scripted-style), not both."));
            }

            if (!pipeline.has("agent") || pipeline.get("agent").isNull()) {
                issues.add(ValidationIssue.error(lineOf(rawYaml, "agent"),
                        "pipeline.agent",
                        "pipeline.agent is required."));
            }

            if (!pipeline.has("stages") || !pipeline.get("stages").isArray() || pipeline.get("stages").isEmpty()) {
                issues.add(ValidationIssue.error(lineOf(rawYaml, "stages"),
                        "pipeline.stages",
                        "pipeline.stages must be a non-empty list."));
            } else {
                validateStages(pipeline.get("stages"), issues, rawYaml);
            }
        }

        if (hasScripted) {
            validateScripted(root.get("scripted"), issues, rawYaml);
        }

        validateNoUnknownKeys(root, KNOWN_ROOT_KEYS, "root", issues, rawYaml);
    }

    private void validateScripted(JsonNode scripted, List<ValidationIssue> issues, String rawYaml) {
        if (!scripted.has("stages") || !scripted.get("stages").isArray() || scripted.get("stages").isEmpty()) {
            issues.add(ValidationIssue.error(lineOf(rawYaml, "stages"),
                    "scripted.stages",
                    "scripted.stages must be a non-empty list."));
        } else {
            JsonNode stages = scripted.get("stages");
            for (JsonNode stage : stages) {
                String stageName = stage.has("stage") ? stage.get("stage").asText("<unnamed>") : "<unnamed>";
                if (!stage.has("stage") || stage.get("stage").isNull()) {
                    issues.add(ValidationIssue.error(0, "scripted.stages",
                            "Each scripted stage must have a 'stage:' name."));
                }
                boolean hasContent = stage.has("steps") || stage.has("parallel");
                if (!hasContent) {
                    issues.add(ValidationIssue.warning(lineOf(rawYaml, stageName),
                            "scripted.stage(" + stageName + ")",
                            "Scripted stage '" + stageName + "' has no steps or parallel branches."));
                }
            }
        }

        Set<String> knownScriptedKeys = Set.of("agent", "stages", "post");
        validateNoUnknownKeys(scripted, knownScriptedKeys, "scripted", issues, rawYaml);
    }

    private void validateStages(JsonNode stages, List<ValidationIssue> issues, String rawYaml) {
        for (JsonNode stage : stages) {
            String stageName = stage.has("stage") ? stage.get("stage").asText("<unnamed>") : "<unnamed>";
            if (!stage.has("stage") || stage.get("stage").isNull())
                issues.add(ValidationIssue.error(0, "stages", "Each stage must have a 'stage:' name."));
            boolean hasContent = stage.has("steps") || stage.has("parallel")
                    || stage.has("stages") || stage.has("matrix");
            if (!hasContent) {
                issues.add(ValidationIssue.warning(lineOf(rawYaml, stageName),
                        "stage(" + stageName + ")",
                        "Stage '" + stageName + "' has no steps, parallel, stages, or matrix."));
            }
        }
    }

    private void validateNoUnknownKeys(JsonNode node, Set<String> known,
                                       String context, List<ValidationIssue> issues, String rawYaml) {
        Iterator<String> fieldNames = node.fieldNames();
        while (fieldNames.hasNext()) {
            String key = fieldNames.next();
            if (!known.contains(key)) {
                issues.add(ValidationIssue.warning(lineOf(rawYaml, key),
                        context + "." + key,
                        "Unknown key '" + key + "' at " + context + ". This field will be ignored."));
            }
        }
    }

    // ---- Pre-parse lint (Phase 0) ----

    static void lintRawYaml(String yaml, List<ValidationIssue> issues) {
        String[] lines = yaml.split("\n", -1);
        checkInconsistentIndentation(lines, issues);
        checkDuplicateKeys(lines, issues);
        checkDanglingQuotesOnLines(lines, issues);
    }

    private static void checkInconsistentIndentation(String[] lines, List<ValidationIssue> issues) {
        int[] counts = new int[9];
        for (String line : lines) {
            if (line.isBlank() || line.trim().startsWith("#")) continue;
            int s = leadingSpaces(line);
            if (s > 0 && s <= 8) counts[s]++;
        }
        int width = 2, best = 0;
        for (int w = 2; w <= 4; w++) {
            int total = 0;
            for (int s = w; s <= 8; s += w) total += counts[s];
            if (total > best) { best = total; width = w; }
        }
        for (int i = 0; i < lines.length; i++) {
            if (lines[i].isBlank() || lines[i].trim().startsWith("#")) continue;
            int s = leadingSpaces(lines[i]);
            if (s > 0 && s % width != 0)
                issues.add(ValidationIssue.warning(i + 1, "indent",
                        "Line " + (i + 1) + " has " + s + " spaces of indentation, "
                        + "not a multiple of " + width + ". This may cause unexpected nesting."));
        }
    }

    private static void checkDuplicateKeys(String[] lines, List<ValidationIssue> issues) {
        var seen = new TreeMap<Integer, HashMap<String, Integer>>();
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i];
            if (line.isBlank() || line.trim().startsWith("#")) continue;
            Matcher listMatch = LIST_ITEM_PATTERN.matcher(line);
            if (listMatch.find()) {
                seen.tailMap(listMatch.group(1).length() + 1).clear();
                continue;
            }
            Matcher m = KEY_PATTERN.matcher(line);
            if (!m.find()) continue;
            int indent = m.group(1).length();
            String key = m.group(2);
            seen.tailMap(indent + 1).clear();
            var keysAtIndent = seen.computeIfAbsent(indent, k -> new HashMap<>());
            Integer prevLine = keysAtIndent.get(key);
            if (prevLine != null)
                issues.add(ValidationIssue.warning(i + 1, key,
                        "Duplicate key '" + key + "' at indent " + indent
                        + " (also on line " + prevLine + "). YAML silently uses the last occurrence."));
            keysAtIndent.put(key, i + 1);
        }
    }

    private static void checkDanglingQuotesOnLines(String[] lines, List<ValidationIssue> issues) {
        for (int i = 0; i < lines.length; i++) {
            Matcher m = DANGLING_QUOTE.matcher(lines[i]);
            if (!m.matches()) continue;
            String v = m.group(1).trim();
            if (v.isEmpty() || v.equals("|") || v.equals(">") || v.startsWith("#")) continue;
            if ((v.startsWith("\"") && v.endsWith("\"") && v.length() > 1)
                    || (v.startsWith("'") && v.endsWith("'") && v.length() > 1)) continue;
            // Only warn if the value looks like an unterminated quoted string
            // (starts with a quote but doesn't end with the same quote).
            // Don't flag values that merely contain quotes somewhere in the middle.
            boolean startsDouble = v.startsWith("\""), endsDouble = v.endsWith("\"");
            boolean startsSingle = v.startsWith("'"), endsSingle = v.endsWith("'");
            if ((startsDouble && !endsDouble) || (startsSingle && !endsSingle))
                issues.add(ValidationIssue.warning(i + 1, "value",
                        "Mismatched quote on line " + (i + 1) + ": '" + v
                        + "'. Check that quotes are balanced."));
        }
    }

    private static int leadingSpaces(String line) {
        int n = 0;
        while (n < line.length() && line.charAt(n) == ' ') n++;
        return n;
    }

    // ---- Line number extraction ----

    static int[] extractAllLinesFromMessage(String message) {
        if (message == null) return new int[0];
        Matcher m = YAML_LINE_PATTERN.matcher(message);
        var result = new ArrayList<Integer>();
        while (m.find()) {
            try {
                int l = Integer.parseInt(m.group(1));
                if (!result.contains(l)) result.add(l);
            } catch (NumberFormatException ignored) {}
        }
        return result.stream().mapToInt(Integer::intValue).toArray();
    }

    static int extractLineFromMessage(String message) {
        int[] lines = extractAllLinesFromMessage(message);
        return lines.length > 0 ? lines[0] : 0;
    }

    /** Finds 1-based line number of first occurrence of {@code key} as a YAML key. */
    public static int lineOf(String yaml, String key) {
        if (yaml == null || key == null) return 0;
        String[] lines = yaml.split("\n", -1);
        Pattern pattern = Pattern.compile("^[ \\t]*" + Pattern.quote(key) + "\\s*:");
        for (int i = 0; i < lines.length; i++)
            if (pattern.matcher(lines[i]).find()) return i + 1;
        return 0;
    }

    private static ObjectMapper buildMapper() {
        LoaderOptions opts = new LoaderOptions();
        opts.setMaxAliasesForCollections(MAX_ALIASES);
        opts.setNestingDepthLimit(NESTING_DEPTH);
        opts.setCodePointLimit(MAX_BYTES);
        return new ObjectMapper(YAMLFactory.builder().loaderOptions(opts).build());
    }
}
