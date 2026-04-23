package io.jenkins.plugins.pipeline_as_yaml_ng.definition;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Resolves {@code !include path} tags in YAML files by substituting the content
 * of the referenced files inline before parsing.
 *
 * Rules:
 * <ul>
 *   <li>Included paths are relative to the including file's directory.</li>
 *   <li>Circular references are detected and rejected with a clear error.</li>
 *   <li>Max include depth is {@value #MAX_DEPTH} levels.</li>
 *   <li>Each included file must exist; missing files fail immediately.</li>
 *   <li>The resolved content preserves YAML anchors across included files.</li>
 * </ul>
 *
 * Example:
 * <pre>
 * stages: !include stages/build.yaml
 * </pre>
 */
public class IncludeResolver {

    static final int MAX_DEPTH = 10;

    // Matches:  key: !include some/path.yaml
    // Captures: (leading whitespace)(key colon space)(path)
    private static final Pattern INCLUDE_PATTERN = Pattern.compile(
            "^([ \\t]*)(\\S[^:]*:\\s*)!include\\s+(\\S+)\\s*$",
            Pattern.MULTILINE
    );

    // Matches bare top-level !include (for sequence members):
    // - !include some/path.yaml
    private static final Pattern SEQ_INCLUDE_PATTERN = Pattern.compile(
            "^([ \\t]*- )!include\\s+(\\S+)\\s*$",
            Pattern.MULTILINE
    );

    private IncludeResolver() {}

    /**
     * Resolves all {@code !include} tags in {@code content}, loading referenced
     * files relative to {@code baseDir}.
     *
     * @param content  raw YAML string potentially containing {@code !include} tags
     * @param baseDir  directory from which relative paths are resolved;
     *                 may be {@code null} when running without a real filesystem
     *                 (in that case any {@code !include} tag throws)
     * @return YAML string with all includes substituted
     * @throws YamlParseException on circular references, missing files, or depth exceeded
     */
    public static String resolve(String content, File baseDir) throws YamlParseException {
        return resolve(content, baseDir, new HashSet<>(), 0);
    }

    private static String resolve(String content, File baseDir, Set<String> visitedPaths, int depth)
            throws YamlParseException {
        if (depth > MAX_DEPTH) {
            throw new YamlParseException(
                    "!include depth limit (" + MAX_DEPTH + ") exceeded. Check for deeply nested or circular includes.");
        }

        // Process key-value includes: key: !include path
        content = resolvePattern(content, INCLUDE_PATTERN, 3, baseDir, visitedPaths, depth, false);
        // Process sequence includes: - !include path
        content = resolvePattern(content, SEQ_INCLUDE_PATTERN, 2, baseDir, visitedPaths, depth, true);
        return content;
    }

    private static String resolvePattern(
            String content,
            Pattern pattern,
            int pathGroup,
            File baseDir,
            Set<String> visitedPaths,
            int depth,
            boolean isSequence) throws YamlParseException {

        Matcher m = pattern.matcher(content);
        StringBuilder sb = new StringBuilder();
        int last = 0;
        while (m.find()) {
            sb.append(content, last, m.start());
            String includePath = m.group(pathGroup).trim();

            if (baseDir == null) {
                throw new YamlParseException(
                        "!include is not supported when no base directory is available (in-memory YAML). " +
                        "Offending tag: '!include " + includePath + "'");
            }

            Path resolved = baseDir.toPath().resolve(includePath).normalize();
            String canonicalPath;
            try {
                canonicalPath = resolved.toFile().getCanonicalPath();
            } catch (IOException e) {
                throw new YamlParseException("Could not resolve !include path '" + includePath + "': " + e.getMessage(), e);
            }

            if (visitedPaths.contains(canonicalPath)) {
                throw new YamlParseException(
                        "Circular !include detected: '" + includePath + "' is already being included. " +
                        "Inclusion chain: " + visitedPaths);
            }

            if (!resolved.toFile().exists()) {
                throw new YamlParseException(
                        "!include target not found: '" + includePath + "' (resolved to: " + canonicalPath + ")");
            }

            String includedContent;
            try {
                includedContent = Files.readString(resolved, StandardCharsets.UTF_8);
            } catch (IOException e) {
                throw new YamlParseException("Could not read !include file '" + includePath + "': " + e.getMessage(), e);
            }

            // Indent the included content to match the indentation of the include site
            String indent = isSequence ? m.group(1) + "  " : m.group(1) + "  ";
            includedContent = indentBlock(includedContent, indent);

            // Recurse into the included file with the canonical path added to the visited set
            Set<String> childVisited = new HashSet<>(visitedPaths);
            childVisited.add(canonicalPath);
            File includedBaseDir = resolved.toFile().getParentFile();
            includedContent = resolve(includedContent, includedBaseDir, childVisited, depth + 1);

            if (isSequence) {
                // Replace "- !include path" with "- " + first line + subsequent indented lines
                sb.append(m.group(1)).append(includedContent.stripLeading());
            } else {
                // Replace "key: !include path" with "key:\n  <included content>"
                sb.append(m.group(1)).append(m.group(2).stripTrailing()).append("\n");
                sb.append(includedContent);
            }
            last = m.end();
        }
        sb.append(content, last, content.length());
        return sb.toString();
    }

    /**
     * Indents each non-empty line of {@code block} with {@code indent}.
     */
    private static String indentBlock(String block, String indent) {
        String[] lines = block.split("\n", -1);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i];
            if (!line.isBlank()) {
                sb.append(indent).append(line);
            } else {
                sb.append(line);
            }
            if (i < lines.length - 1) sb.append("\n");
        }
        return sb.toString();
    }
}
