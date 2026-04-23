package io.jenkins.plugins.pipeline_as_yaml_ng.template;

import io.jenkins.plugins.pipeline_as_yaml_ng.definition.YamlParseException;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Loads template files from remote git repositories.
 *
 * <p>Supports an Azure-DevOps-style {@code resources.repositories} block so that
 * {@code extends.repository} can reference a named repo alias:
 *
 * <pre>
 * resources:
 *   repositories:
 *     - repository: shared-templates
 *       type: git
 *       name: https://github.com/org/shared-templates.git
 *       ref: main
 *
 * extends:
 *   template: pipelines/java-build.yaml
 *   repository: shared-templates
 *   inputs:
 *     jdk: "17"
 * </pre>
 *
 * The remote repo is shallow-cloned into a temp directory and cached per
 * (url, ref) pair for the lifetime of this resolver instance.
 */
public class RemoteTemplateLoader {

    private static final Logger LOG = Logger.getLogger(RemoteTemplateLoader.class.getName());

    /** Cache of (cacheKey -> local checkout directory) */
    private final ConcurrentHashMap<String, File> checkouts = new ConcurrentHashMap<>();

    /** Maximum allowed URL length to prevent abuse. */
    private static final int MAX_URL_LENGTH = 1024;

    /**
     * Resolves a named repository alias from the {@code resources.repositories}
     * block and returns the local checkout directory for it.
     *
     * @param repositoryAlias the alias (e.g. "shared-templates")
     * @param resources       the parsed {@code resources:} map from the YAML root
     * @return the directory containing the checked-out repository content
     * @throws YamlParseException if the alias is not found or the clone fails
     */
    @SuppressWarnings("unchecked")
    public File resolve(String repositoryAlias, Map<String, Object> resources) throws YamlParseException {
        if (resources == null || !resources.containsKey("repositories")) {
            throw new YamlParseException(
                    "extends.repository: '" + repositoryAlias + "' referenced, but no resources.repositories block found.");
        }

        Object reposRaw = resources.get("repositories");
        if (!(reposRaw instanceof java.util.List<?> repoList)) {
            throw new YamlParseException("resources.repositories must be a list.");
        }

        for (Object entry : repoList) {
            if (!(entry instanceof Map<?, ?> repoMap)) continue;
            String alias = str(repoMap.get("repository"));
            if (!repositoryAlias.equals(alias)) continue;

            String url = str(repoMap.get("name"));
            if (url == null) url = str(repoMap.get("url"));
            String ref = str(repoMap.get("ref"));
            if (ref == null) ref = "main";
            String type = str(repoMap.get("type"));

            if (url == null || url.isBlank()) {
                throw new YamlParseException(
                        "resources.repositories['" + repositoryAlias + "']: 'name' (or 'url') is required.");
            }

            validateUrl(url);
            return checkout(url, ref, type);
        }

        throw new YamlParseException(
                "extends.repository: '" + repositoryAlias + "' not found in resources.repositories.");
    }

    /**
     * Clones or reuses a cached shallow clone of the given repo at the given ref.
     */
    File checkout(String url, String ref, String type) throws YamlParseException {
        String cacheKey = url + "@" + ref;
        File existing = checkouts.get(cacheKey);
        if (existing != null && existing.exists()) {
            return existing;
        }

        try {
            Path tmpDir = Files.createTempDirectory("yaml-template-repo-");
            File dir = tmpDir.toFile();
            dir.deleteOnExit();

            LOG.info("Cloning template repository: " + url + " @ " + ref + " into " + dir);

            ProcessBuilder pb = new ProcessBuilder(
                    "git", "clone", "--depth=1", "--branch", ref, "--single-branch", url, "."
            );
            pb.directory(dir);
            pb.redirectErrorStream(true);

            Process process = pb.start();
            String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            int exitCode = process.waitFor();

            if (exitCode != 0) {
                throw new YamlParseException(
                        "Failed to clone template repository '" + url + "' @ '" + ref + "': " + output);
            }

            checkouts.put(cacheKey, dir);
            return dir;
        } catch (IOException | InterruptedException e) {
            if (e instanceof InterruptedException) Thread.currentThread().interrupt();
            throw new YamlParseException("Failed to clone template repository '" + url + "': " + e.getMessage(), e);
        }
    }

    /**
     * Cleans up all temporary checkout directories.
     */
    public void cleanup() {
        for (File dir : checkouts.values()) {
            deleteRecursively(dir);
        }
        checkouts.clear();
    }

    private static void validateUrl(String url) throws YamlParseException {
        if (url.length() > MAX_URL_LENGTH) {
            throw new YamlParseException("Repository URL exceeds maximum length (" + MAX_URL_LENGTH + ").");
        }
        // Only allow http(s), ssh, and git protocols
        if (!(url.startsWith("https://") || url.startsWith("http://")
                || url.startsWith("git@") || url.startsWith("ssh://") || url.startsWith("git://"))) {
            throw new YamlParseException(
                    "Repository URL must use https://, http://, ssh://, git://, or git@ protocol. Got: " + url);
        }
        // Reject URLs with shell metacharacters
        if (url.matches(".*[;&|`$(){}\\[\\]!#].*")) {
            throw new YamlParseException("Repository URL contains disallowed characters: " + url);
        }
    }

    private static String str(Object o) {
        return o != null ? o.toString() : null;
    }

    private static void deleteRecursively(File f) {
        if (f.isDirectory()) {
            File[] children = f.listFiles();
            if (children != null) {
                for (File child : children) deleteRecursively(child);
            }
        }
        f.delete();
    }
}
