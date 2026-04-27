package io.jenkins.plugins.pipeline.yaml.library;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Migration helper that detects Groovy {@code @Library('name@version')} calls
 * and produces a YAML-library replacement skeleton (Phase 7.13).
 *
 * <p>When converting a Groovy Jenkinsfile to YAML, this utility detects shared-library
 * imports and generates a {@code yamlLibraries:} block skeleton that the user can
 * fill in with the actual repository URL and export references.
 */
public class LibraryMigrationHelper {

    private LibraryMigrationHelper() {}

    /**
     * A detected Groovy shared-library import.
     */
    public record DetectedLibrary(String name, String version) {}

    // @Library('name@version') or @Library(['lib1@v1', 'lib2'])
    private static final Pattern SINGLE_LIB = Pattern.compile(
            "@Library\\s*\\(\\s*'([^']+)'\\s*\\)");
    private static final Pattern MULTI_LIB = Pattern.compile(
            "@Library\\s*\\(\\s*\\[([^]]+)]\\s*\\)");
    private static final Pattern LIB_ENTRY = Pattern.compile("'([^']+)'");

    /**
     * Detects {@code @Library} annotations in Groovy source.
     *
     * @param groovySource the Jenkinsfile Groovy source
     * @return list of detected libraries (may be empty)
     */
    public static List<DetectedLibrary> detectLibraries(String groovySource) {
        if (groovySource == null) return List.of();

        List<DetectedLibrary> result = new ArrayList<>();

        // Try multi-library form: @Library(['lib1@v1', 'lib2'])
        Matcher multi = MULTI_LIB.matcher(groovySource);
        while (multi.find()) {
            String content = multi.group(1);
            Matcher entries = LIB_ENTRY.matcher(content);
            while (entries.find()) {
                result.add(parseLibRef(entries.group(1)));
            }
        }

        // Try single-library form: @Library('name@version')
        if (result.isEmpty()) {
            Matcher single = SINGLE_LIB.matcher(groovySource);
            while (single.find()) {
                result.add(parseLibRef(single.group(1)));
            }
        }

        return result;
    }

    private static DetectedLibrary parseLibRef(String ref) {
        int at = ref.indexOf('@');
        if (at > 0) {
            return new DetectedLibrary(ref.substring(0, at), ref.substring(at + 1));
        }
        return new DetectedLibrary(ref, null);
    }

    /**
     * Generates a {@code yamlLibraries:} skeleton from detected libraries.
     *
     * @param detected the detected libraries
     * @return YAML snippet for the user to fill in
     */
    public static String generateSkeleton(List<DetectedLibrary> detected) {
        if (detected == null || detected.isEmpty()) return "";

        StringBuilder sb = new StringBuilder();
        sb.append("# TODO: Replace Groovy @Library imports with YAML shared libraries\n");
        sb.append("# Fill in the repository URLs and convert library calls to use: directives\n");
        sb.append("resources:\n");
        sb.append("  repositories:\n");
        for (DetectedLibrary lib : detected) {
            sb.append("    - repository: ").append(lib.name).append("\n");
            sb.append("      url: \"https://github.com/YOUR_ORG/").append(lib.name).append(".git\"\n");
            if (lib.version != null) {
                sb.append("      ref: \"").append(lib.version).append("\"\n");
            }
            sb.append("      # credentials: your-credential-id  # uncomment if private\n");
        }
        sb.append("yamlLibraries:\n");
        for (DetectedLibrary lib : detected) {
            sb.append("  - name: ").append(lib.name).append("\n");
            sb.append("    repository: ").append(lib.name).append("\n");
            if (lib.version != null) {
                sb.append("    version: \"").append(lib.version).append("\"\n");
            }
        }
        return sb.toString();
    }

    /**
     * Detects libraries and generates a migration skeleton in one step.
     *
     * @param groovySource the Jenkinsfile Groovy source
     * @return YAML skeleton, or empty string if no libraries detected
     */
    public static String migrate(String groovySource) {
        List<DetectedLibrary> detected = detectLibraries(groovySource);
        return generateSkeleton(detected);
    }
}
