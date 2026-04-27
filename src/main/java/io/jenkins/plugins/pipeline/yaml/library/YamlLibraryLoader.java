package io.jenkins.plugins.pipeline.yaml.library;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import edu.umd.cs.findbugs.annotations.CheckForNull;
import hudson.model.Item;
import io.jenkins.plugins.pipeline.yaml.definition.YamlParseException;
import org.yaml.snakeyaml.LoaderOptions;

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
 * Loads YAML shared libraries from local directories or remote git repositories.
 *
 * <p>Each library is loaded once per parse and cached by alias. The loader reads
 * the optional {@code library.yaml} manifest, validates it, and returns a
 * {@link LoadedLibrary} that the {@link YamlLibraryRegistry} can use for
 * export resolution.
 */
public class YamlLibraryLoader {

    private static final Logger LOG = Logger.getLogger(YamlLibraryLoader.class.getName());
    private static final String MANIFEST_FILENAME = "library.yaml";

    private final ObjectMapper yamlMapper;
    private final ConcurrentHashMap<String, LoadedLibrary> cache = new ConcurrentHashMap<>();

    public YamlLibraryLoader() {
        LoaderOptions opts = new LoaderOptions();
        opts.setMaxAliasesForCollections(50);
        opts.setNestingDepthLimit(50);
        opts.setCodePointLimit(512 * 1024); // 512KB - manifests are small

        YAMLFactory yamlFactory = YAMLFactory.builder()
                .loaderOptions(opts)
                .build();

        yamlMapper = new ObjectMapper(yamlFactory);
        yamlMapper.configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);
    }

    /**
     * Loads a library from a local directory.
     *
     * @param alias        the consumer-side alias
     * @param checkoutRoot the directory containing the library files
     * @return loaded library (with or without manifest)
     */
    public LoadedLibrary loadLocal(String alias, Path checkoutRoot) throws YamlParseException {
        LoadedLibrary existing = cache.get(alias);
        if (existing != null) return existing;
        LoadedLibrary loaded = doLoad(alias, checkoutRoot, null);
        cache.putIfAbsent(alias, loaded);
        return cache.get(alias);
    }

    /**
     * Loads a library from a local directory with a pre-known commit SHA.
     * Used when a remote repo was cloned and then re-rooted into a subdirectory.
     *
     * @param alias        the consumer-side alias
     * @param checkoutRoot the subdirectory containing the library files
     * @param commitSha    the git commit SHA from the parent clone
     * @return loaded library (with or without manifest)
     */
    public LoadedLibrary loadLocalWithSha(String alias, Path checkoutRoot, @CheckForNull String commitSha)
            throws YamlParseException {
        // Skip cache - this is a re-rooted load under a different path
        return doLoad(alias, checkoutRoot, commitSha);
    }

    /**
     * Loads a library from a remote git repository, using the existing
     * {@link RemoteTemplateLoader} infrastructure for clone + cache.
     *
     * @param alias           the consumer-side alias
     * @param repositoryAlias the repository alias from {@code resources.repositories}
     * @param resources       the parsed {@code resources:} block
     * @param context         Jenkins item for credential lookup (may be null)
     * @param remoteLoader    the shared remote template loader
     * @return loaded library
     */
    public LoadedLibrary loadRemote(String alias, String repositoryAlias,
                                     Map<String, Object> resources,
                                     @CheckForNull Item context,
                                     RemoteTemplateLoader remoteLoader) throws YamlParseException {
        LoadedLibrary existing = cache.get(alias);
        if (existing != null) return existing;
        File checkoutDir = remoteLoader.resolve(repositoryAlias, resources, context);
        String sha = readHeadSha(checkoutDir.toPath());
        LoadedLibrary loaded = doLoad(alias, checkoutDir.toPath(), sha);
        cache.putIfAbsent(alias, loaded);
        return cache.get(alias);
    }

    private LoadedLibrary doLoad(String alias, Path checkoutRoot, @CheckForNull String commitSha)
            throws YamlParseException {
        Path manifestPath = checkoutRoot.resolve(MANIFEST_FILENAME);

        if (!Files.isDirectory(checkoutRoot)) {
            throw new YamlParseException(
                    "yamlLibraries['" + alias + "']: library root does not exist or is not a directory: " + checkoutRoot);
        }

        YamlLibraryManifest manifest = null;
        if (Files.exists(manifestPath)) {
            try {
                String content = Files.readString(manifestPath, StandardCharsets.UTF_8);
                manifest = yamlMapper.readValue(content, YamlLibraryManifest.class);
                manifest.validate(checkoutRoot);
                YamlLibraryManifest loaded = manifest;
                LOG.fine(() -> "Loaded manifest for library '" + alias + "': " + loaded.getName()
                        + " v" + loaded.getVersion());
            } catch (IOException e) {
                throw new YamlParseException(
                        "yamlLibraries['" + alias + "']: failed to read/parse " + MANIFEST_FILENAME + ": " + e.getMessage(), e);
            }
        } else {
            LOG.fine(() -> "Library '" + alias + "' has no " + MANIFEST_FILENAME + " - raw-file mode only.");
        }

        return new LoadedLibrary(alias, checkoutRoot, manifest, commitSha);
    }

    @CheckForNull
    private String readHeadSha(Path repoDir) {
        try {
            Path headFile = repoDir.resolve(".git/HEAD");
            if (!Files.exists(headFile)) return null;

            String head = Files.readString(headFile, StandardCharsets.UTF_8).trim();
            if (head.startsWith("ref: ")) {
                Path refFile = repoDir.resolve(".git/" + head.substring(5));
                if (Files.exists(refFile)) {
                    return Files.readString(refFile, StandardCharsets.UTF_8).trim();
                }
            }
            // Detached HEAD or packed ref - the value is the SHA
            if (head.matches("[0-9a-f]{40}")) {
                return head;
            }
        } catch (IOException e) {
            LOG.log(Level.FINE, "Could not read HEAD SHA from " + repoDir, e);
        }
        return null;
    }

    /**
     * Returns a previously loaded library by alias, or null.
     */
    @CheckForNull
    public LoadedLibrary get(String alias) {
        return cache.get(alias);
    }

    /**
     * Clears the loader cache.
     */
    public void clear() {
        cache.clear();
    }
}
