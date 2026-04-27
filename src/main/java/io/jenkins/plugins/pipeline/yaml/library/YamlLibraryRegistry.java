package io.jenkins.plugins.pipeline.yaml.library;

import edu.umd.cs.findbugs.annotations.CheckForNull;
import hudson.model.Item;
import io.jenkins.plugins.pipeline.yaml.definition.YamlParseException;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Registry of loaded YAML shared libraries for a single parse invocation.
 *
 * <p>Built from the {@code yamlLibraries:} block at the YAML root. Resolves
 * each alias to a {@link LoadedLibrary} via {@link YamlLibraryLoader} and
 * validates alias uniqueness, repository references, and version pinning.
 */
public class YamlLibraryRegistry {

    private final Map<String, LoadedLibrary> libraries = new LinkedHashMap<>();
    private final List<LibraryLock> locks = new ArrayList<>();

    /**
     * Builds a registry from the parsed {@code yamlLibraries:} list and the
     * {@code resources:} block.
     *
     * @param yamlLibraries the deserialized {@code yamlLibraries:} entries
     * @param resources     the parsed {@code resources:} block (for repository lookup)
     * @param context       Jenkins item for credential ACL (may be null)
     * @param loader        the shared library loader
     * @param remoteLoader  the shared remote template loader (for git clones)
     * @return a populated registry
     */
    @SuppressWarnings("unchecked")
    public static YamlLibraryRegistry build(List<Map<String, Object>> yamlLibraries,
                                             @CheckForNull Map<String, Object> resources,
                                             @CheckForNull Item context,
                                             YamlLibraryLoader loader,
                                             RemoteTemplateLoader remoteLoader) throws YamlParseException {
        return build(yamlLibraries, resources, context, loader, remoteLoader, (Path) null);
    }

    /**
     * Builds a registry, resolving local relative paths against {@code baseDir}.
     *
     * @param baseDir  base directory for resolving relative local library paths (may be null)
     */
    @SuppressWarnings("unchecked")
    public static YamlLibraryRegistry build(List<Map<String, Object>> yamlLibraries,
                                             @CheckForNull Map<String, Object> resources,
                                             @CheckForNull Item context,
                                             YamlLibraryLoader loader,
                                             RemoteTemplateLoader remoteLoader,
                                             @CheckForNull Path baseDir) throws YamlParseException {
        return build(yamlLibraries, resources, context, loader, remoteLoader,
                java.util.Collections.emptySet(), baseDir);
    }

    /**
     * Builds a registry with a trusted-library URL set (Phase 7.9).
     *
     * @param trustedUrls   set of repository URLs that are trusted (unsandboxed)
     */
    @SuppressWarnings("unchecked")
    public static YamlLibraryRegistry build(List<Map<String, Object>> yamlLibraries,
                                             @CheckForNull Map<String, Object> resources,
                                             @CheckForNull Item context,
                                             YamlLibraryLoader loader,
                                             RemoteTemplateLoader remoteLoader,
                                             Set<String> trustedUrls) throws YamlParseException {
        return build(yamlLibraries, resources, context, loader, remoteLoader, trustedUrls, null);
    }

    /**
     * Full build method with all parameters.
     */
    @SuppressWarnings("unchecked")
    public static YamlLibraryRegistry build(List<Map<String, Object>> yamlLibraries,
                                             @CheckForNull Map<String, Object> resources,
                                             @CheckForNull Item context,
                                             YamlLibraryLoader loader,
                                             RemoteTemplateLoader remoteLoader,
                                             Set<String> trustedUrls,
                                             @CheckForNull Path baseDir) throws YamlParseException {
        YamlLibraryRegistry registry = new YamlLibraryRegistry();
        if (yamlLibraries == null || yamlLibraries.isEmpty()) {
            return registry;
        }

        for (int i = 0; i < yamlLibraries.size(); i++) {
            Map<String, Object> entry = yamlLibraries.get(i);
            String alias = str(entry.get("name"));
            String repositoryAlias = str(entry.get("repository"));
            String version = str(entry.get("version"));

            if (alias == null || alias.isBlank()) {
                throw new YamlParseException("yamlLibraries[" + i + "]: 'name' is required.");
            }
            if (registry.libraries.containsKey(alias)) {
                throw new YamlParseException("yamlLibraries: duplicate alias '" + alias + "'.");
            }
            if (repositoryAlias == null || repositoryAlias.isBlank()) {
                throw new YamlParseException("yamlLibraries['" + alias + "']: 'repository' is required.");
            }

            // Resolve repository type
            String repoType = resolveRepoType(repositoryAlias, resources);
            String subPath = resolveRepoPath(repositoryAlias, resources);

            // Path traversal check on subdirectory
            if (subPath != null && (subPath.contains("..") || subPath.startsWith("/"))) {
                throw new YamlParseException("resources.repositories['" + repositoryAlias + "']: "
                        + "'path' must not contain '..' or start with '/': " + subPath);
            }

            LoadedLibrary loaded;
            if ("local".equals(repoType)) {
                String localPath = resolveLocalPath(repositoryAlias, resources);
                Path root = Path.of(localPath);
                if (!root.isAbsolute() && baseDir != null) {
                    root = baseDir.resolve(root);
                }
                if (subPath != null) root = root.resolve(subPath);
                loaded = loader.loadLocal(alias, root);
            } else {
                loaded = loader.loadRemote(alias, repositoryAlias, resources, context, remoteLoader);
                if (subPath != null) {
                    // Re-root into subdirectory within the cloned repo
                    Path subRoot = loaded.checkoutRoot().resolve(subPath);
                    String commitSha = loaded.commitSha();
                    loaded = loader.loadLocalWithSha(alias, subRoot, commitSha);
                }
            }

            // Phase 7.9: set trusted flag based on resolved URL
            String resolvedUrl = resolveRepoUrl(repositoryAlias, resources);
            if (trustedUrls != null && !trustedUrls.isEmpty() && resolvedUrl != null
                    && trustedUrls.contains(resolvedUrl)) {
                loaded = new LoadedLibrary(loaded.alias(), loaded.checkoutRoot(),
                        loaded.manifest(), loaded.commitSha(), true);
            }

            // Version pinning: if manifest exists, caller must declare version and it must match
            if (loaded.hasManifest()) {
                YamlLibraryManifest manifest = loaded.manifest();
                String manifestVersion = manifest != null ? manifest.getVersion() : null;
                if (version == null || version.isBlank()) {
                    throw new YamlParseException("yamlLibraries['" + alias + "']: 'version' is required "
                            + "because the library has a manifest (manifest version: " + manifestVersion + ").");
                }
                if (!version.equals(manifestVersion)) {
                    throw new YamlParseException("yamlLibraries['" + alias + "']: version mismatch. "
                            + "Declared: '" + version + "', manifest: '" + manifestVersion + "'. "
                            + "Versions must match exactly.");
                }
            }

            registry.libraries.put(alias, loaded);
            registry.locks.add(new LibraryLock(
                    alias,
                    resolveRepoUrl(repositoryAlias, resources),
                    resolveRepoRef(repositoryAlias, resources),
                    loaded.commitSha(),
                    version
            ));
        }

        return registry;
    }

    /**
     * Looks up a loaded library by alias.
     *
     * @return the loaded library, or null if not found
     */
    @CheckForNull
    public LoadedLibrary get(String alias) {
        return libraries.get(alias);
    }

    /**
     * Returns an unmodifiable view of all loaded libraries.
     */
    public Map<String, LoadedLibrary> all() {
        return Collections.unmodifiableMap(libraries);
    }

    /**
     * Returns the library lock entries, capturing the resolved state at build time.
     */
    public List<LibraryLock> getLocks() {
        return Collections.unmodifiableList(locks);
    }

    public boolean isEmpty() {
        return libraries.isEmpty();
    }

    // --- helpers ---

    @SuppressWarnings("unchecked")
    private static String resolveRepoType(String repositoryAlias, @CheckForNull Map<String, Object> resources)
            throws YamlParseException {
        Map<String, Object> repo = findRepo(repositoryAlias, resources);
        String type = str(repo.get("type"));
        return type != null ? type : "git";
    }

    @SuppressWarnings("unchecked")
    private static String resolveLocalPath(String repositoryAlias, @CheckForNull Map<String, Object> resources)
            throws YamlParseException {
        Map<String, Object> repo = findRepo(repositoryAlias, resources);
        String path = str(repo.get("path"));
        if (path == null || path.isBlank()) {
            throw new YamlParseException("resources.repositories['" + repositoryAlias + "']: "
                    + "'path' is required for type: local repositories.");
        }
        return path;
    }

    /**
     * Resolves the optional {@code path:} field from a repository entry.
     * When present, the library root is a subdirectory within the cloned repo.
     */
    @SuppressWarnings("unchecked")
    @CheckForNull
    private static String resolveRepoPath(String repositoryAlias, @CheckForNull Map<String, Object> resources) {
        try {
            Map<String, Object> repo = findRepo(repositoryAlias, resources);
            String path = str(repo.get("path"));
            // For local repos, 'path' is the root directory (handled by resolveLocalPath).
            // For git repos, 'path' is a subdirectory within the clone.
            String type = str(repo.get("type"));
            if ("local".equals(type)) return null; // path already used as root
            return (path != null && !path.isBlank()) ? path : null;
        } catch (YamlParseException e) {
            return null;
        }
    }

    @SuppressWarnings("unchecked")
    @CheckForNull
    private static String resolveRepoUrl(String repositoryAlias, @CheckForNull Map<String, Object> resources) {
        try {
            Map<String, Object> repo = findRepo(repositoryAlias, resources);
            String url = str(repo.get("url"));
            if (url == null) url = str(repo.get("name"));
            return url;
        } catch (YamlParseException e) {
            return null;
        }
    }

    @SuppressWarnings("unchecked")
    @CheckForNull
    private static String resolveRepoRef(String repositoryAlias, @CheckForNull Map<String, Object> resources) {
        try {
            Map<String, Object> repo = findRepo(repositoryAlias, resources);
            return str(repo.get("ref"));
        } catch (YamlParseException e) {
            return null;
        }
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> findRepo(String repositoryAlias, @CheckForNull Map<String, Object> resources)
            throws YamlParseException {
        if (resources == null || !resources.containsKey("repositories")) {
            throw new YamlParseException("yamlLibraries: repository '" + repositoryAlias
                    + "' referenced, but no resources.repositories block found.");
        }
        Object reposRaw = resources.get("repositories");
        if (!(reposRaw instanceof List<?> repoList)) {
            throw new YamlParseException("resources.repositories must be a list.");
        }
        for (Object entry : repoList) {
            if (!(entry instanceof Map<?, ?> repoMap)) continue;
            if (repositoryAlias.equals(str(repoMap.get("repository")))) {
                return (Map<String, Object>) repoMap;
            }
        }
        throw new YamlParseException("yamlLibraries: repository '" + repositoryAlias
                + "' not found in resources.repositories.");
    }

    private static String str(Object o) {
        return o != null ? o.toString() : null;
    }
}
