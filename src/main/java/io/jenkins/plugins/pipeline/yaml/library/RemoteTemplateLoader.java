package io.jenkins.plugins.pipeline.yaml.library;

import com.cloudbees.plugins.credentials.CredentialsMatchers;
import com.cloudbees.plugins.credentials.CredentialsProvider;
import com.cloudbees.plugins.credentials.common.StandardUsernamePasswordCredentials;
import hudson.model.Item;
import hudson.security.ACL;
import io.jenkins.plugins.pipeline.yaml.definition.YamlParseException;

import java.io.File;
import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Logger;

import edu.umd.cs.findbugs.annotations.CheckForNull;
import edu.umd.cs.findbugs.annotations.NonNull;
import edu.umd.cs.findbugs.annotations.Nullable;

/**
 * Clones remote git repositories for YAML shared library loading.
 *
 * <p>Supports a {@code resources.repositories} block so that
 * {@code yamlLibraries[].repository} can reference a named repo alias, optionally
 * authenticated via a Jenkins credential ID:
 *
 * <pre>
 * resources:
 *   repositories:
 *     - repository: platform-lib
 *       type: git
 *       name: https://github.com/org/platform-lib.git
 *       ref: main
 *       credentials: github-pat   # optional: Jenkins credential ID
 *
 * yamlLibraries:
 *   - name: platform
 *     repository: platform-lib
 *     version: "1.4.0"
 * </pre>
 *
 * <p>The remote repo is shallow-cloned into a temp directory and cached per
 * {@code (url, ref, credentialsId)} for the lifetime of this resolver instance.
 *
 * <p><b>Credentials support (Phase 7.0):</b> only
 * {@link StandardUsernamePasswordCredentials username/password} credentials are
 * resolved in this release; the username and password are URL-encoded into the
 * clone URL, never logged, and stripped from the cache key. SSH-key credentials
 * are a planned follow-up.
 */
public class RemoteTemplateLoader {

    private static final Logger LOG = Logger.getLogger(RemoteTemplateLoader.class.getName());

    /** Cache of (cacheKey -&gt; local checkout directory). */
    private final ConcurrentHashMap<String, File> checkouts = new ConcurrentHashMap<>();

    /** Maximum allowed URL length to prevent abuse. */
    private static final int MAX_URL_LENGTH = 1024;

    /**
     * Resolves a named repository alias from the {@code resources.repositories}
     * block and returns the local checkout directory for it.
     *
     * <p>Equivalent to {@link #resolve(String, Map, Item)} with a {@code null}
     * Jenkins context. Use this overload only from contexts that do not have
     * access to an {@link Item} (unit tests, anonymous repositories).
     */
    public File resolve(String repositoryAlias, Map<String, Object> resources) throws YamlParseException {
        return resolve(repositoryAlias, resources, null);
    }

    /**
     * Resolves a named repository alias and returns the local checkout directory.
     *
     * @param repositoryAlias the alias (e.g. "shared-templates")
     * @param resources       the parsed {@code resources:} map from the YAML root
     * @param context         Jenkins {@link Item} (typically the {@code Job}) used
     *                        for the credentials ACL lookup. May be {@code null}
     *                        when no {@code credentials:} field is set on the
     *                        repository entry; required when it is.
     * @return the directory containing the checked-out repository content
     * @throws YamlParseException if the alias is not found, credentials cannot be
     *                            resolved, or the clone fails
     */
    @SuppressWarnings("unchecked")
    public File resolve(String repositoryAlias, Map<String, Object> resources, @CheckForNull Item context)
            throws YamlParseException {
        if (resources == null || !resources.containsKey("repositories")) {
            throw new YamlParseException(
                    "repository: '" + repositoryAlias + "' referenced, but no resources.repositories block found.");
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
            String credentialsId = str(repoMap.get("credentials"));

            if (url == null || url.isBlank()) {
                throw new YamlParseException(
                        "resources.repositories['" + repositoryAlias + "']: 'name' (or 'url') is required.");
            }

            validateUrl(url);
            return checkout(url, ref, type, credentialsId, context);
        }

        throw new YamlParseException(
                "repository: '" + repositoryAlias + "' not found in resources.repositories.");
    }

    /** Anonymous-clone overload, retained for callers that don't need credentials. */
    File checkout(String url, String ref, String type) throws YamlParseException {
        return checkout(url, ref, type, null, null);
    }

    /**
     * Clones or reuses a cached shallow clone of the given repo at the given ref.
     *
     * <p>When {@code credentialsId} is non-null, the credential is resolved against
     * {@code context} and injected into the clone URL. The resolved credential is
     * never written to logs and is stripped from the cache key.
     */
    File checkout(@NonNull String url, @NonNull String ref, @Nullable String type,
                  @Nullable String credentialsId, @Nullable Item context) throws YamlParseException {
        // Cache key uses the credential ID (not the resolved value) so two different
        // credential IDs on the same URL get separate caches, and rotated credentials
        // force a fresh clone on next ID change.
        String cacheKey = url + "@" + ref + "#" + (credentialsId == null ? "" : credentialsId);
        File existing = checkouts.get(cacheKey);
        if (existing != null && existing.exists()) {
            return existing;
        }

        String effectiveUrl = url;
        if (credentialsId != null && !credentialsId.isBlank()) {
            effectiveUrl = injectCredentialsIntoUrl(url, credentialsId, context);
        }

        try {
            Path tmpDir = Files.createTempDirectory("yaml-template-repo-");
            File dir = tmpDir.toFile();
            dir.deleteOnExit();

            // Log only the redacted URL.
            LOG.info("Cloning template repository: " + url + " @ " + ref + " into " + dir
                    + (credentialsId != null ? " (credentials='" + credentialsId + "')" : ""));

            ProcessBuilder pb = new ProcessBuilder(
                    "git", "clone", "--depth=1", "--branch", ref, "--single-branch", effectiveUrl, "."
            );
            pb.directory(dir);
            pb.redirectErrorStream(true);

            Process process = pb.start();
            String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            int exitCode = process.waitFor();

            if (exitCode != 0) {
                // Redact: never echo the credentialed URL back into an error message.
                String safeOutput = (credentialsId != null) ? redactUrl(output, effectiveUrl, url) : output;
                throw new YamlParseException(
                        "Failed to clone template repository '" + url + "' @ '" + ref + "': " + safeOutput);
            }

            checkouts.put(cacheKey, dir);
            return dir;
        } catch (IOException | InterruptedException e) {
            if (e instanceof InterruptedException) Thread.currentThread().interrupt();
            throw new YamlParseException("Failed to clone template repository '" + url + "': " + e.getMessage(), e);
        }
    }

    /** Cleans up all temporary checkout directories. */
    public void cleanup() {
        for (File dir : checkouts.values()) {
            deleteRecursively(dir);
        }
        checkouts.clear();
    }

    // ---- credential helpers -------------------------------------------------

    /**
     * Resolves the given credential ID and returns a URL with username:password
     * embedded. Only http(s) URLs are supported for username/password injection;
     * other schemes throw a clear error.
     */
    @SuppressWarnings("deprecation")
    private static String injectCredentialsIntoUrl(String url, String credentialsId, @Nullable Item context)
            throws YamlParseException {
        if (!(url.startsWith("https://") || url.startsWith("http://"))) {
            throw new YamlParseException(
                    "credentials: '" + credentialsId + "' is configured but only username/password "
                    + "credentials over http(s) are supported in this release. URL was: " + url);
        }

        StandardUsernamePasswordCredentials cred;
        try {
            cred = CredentialsMatchers.firstOrNull(
                    CredentialsProvider.lookupCredentialsInItem(
                            StandardUsernamePasswordCredentials.class,
                            context,
                            ACL.SYSTEM2,
                            Collections.emptyList()),
                    CredentialsMatchers.withId(credentialsId));
        } catch (LinkageError e) {
            // Older credentials API: fall back to the deprecated method.
            // LinkageError covers NoSuchMethodError + NoClassDefFoundError + AbstractMethodError.
            cred = CredentialsMatchers.firstOrNull(
                    CredentialsProvider.lookupCredentials(
                            StandardUsernamePasswordCredentials.class,
                            context,
                            ACL.SYSTEM,
                            Collections.emptyList()),
                    CredentialsMatchers.withId(credentialsId));
        }

        if (cred == null) {
            throw new YamlParseException(
                    "credentials: '" + credentialsId + "' could not be resolved. Either the ID does "
                    + "not exist, the credential is not a username/password credential, or the calling "
                    + "context lacks USE_ITEM permission on it.");
        }

        try {
            URI orig = new URI(url);
            String userInfo = URLEncoder.encode(cred.getUsername(), StandardCharsets.UTF_8)
                    + ":"
                    + URLEncoder.encode(cred.getPassword().getPlainText(), StandardCharsets.UTF_8);
            URI authed = new URI(
                    orig.getScheme(),
                    userInfo,
                    orig.getHost(),
                    orig.getPort(),
                    orig.getPath(),
                    orig.getQuery(),
                    orig.getFragment());
            return authed.toASCIIString();
        } catch (URISyntaxException e) {
            throw new YamlParseException("Could not parse repository URL for credential injection: " + url, e);
        }
    }

    /**
     * Replace any occurrence of the credentialed URL with the redacted (original) URL
     * in error output, so credentials never leak through git's stderr.
     */
    private static String redactUrl(String message, String credentialedUrl, String originalUrl) {
        if (message == null || credentialedUrl == null) return message;
        return message.replace(credentialedUrl, originalUrl);
    }

    // ---- shared helpers -----------------------------------------------------

    private static void validateUrl(String url) throws YamlParseException {
        if (url.length() > MAX_URL_LENGTH) {
            throw new YamlParseException("Repository URL exceeds maximum length (" + MAX_URL_LENGTH + ").");
        }
        if (!(url.startsWith("https://") || url.startsWith("http://")
                || url.startsWith("git@") || url.startsWith("ssh://") || url.startsWith("git://"))) {
            throw new YamlParseException(
                    "Repository URL must use https://, http://, ssh://, git://, or git@ protocol. Got: " + url);
        }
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
        if (!f.delete() && f.exists()) {
            // Best-effort cleanup of a temp checkout. Log at fine and continue
            // rather than failing the whole template load over a stray file.
            java.util.logging.Logger.getLogger(RemoteTemplateLoader.class.getName())
                    .fine(() -> "Could not delete " + f);
        }
    }
}
