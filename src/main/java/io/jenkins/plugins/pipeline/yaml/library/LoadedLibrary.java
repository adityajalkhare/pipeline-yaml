package io.jenkins.plugins.pipeline.yaml.library;

import edu.umd.cs.findbugs.annotations.CheckForNull;

import java.nio.file.Path;

/**
 * A loaded YAML shared library, ready for export resolution.
 *
 * @param alias        the local alias declared in {@code yamlLibraries[].name}
 * @param checkoutRoot the directory containing the library files
 * @param manifest     the parsed {@code library.yaml}, or {@code null} for raw-file-only libraries
 * @param commitSha    the git commit SHA at load time (for the library lock), or {@code null} for local libs
 * @param trusted      whether this library is trusted (unsandboxed script execution)
 */
public record LoadedLibrary(
        String alias,
        Path checkoutRoot,
        @CheckForNull YamlLibraryManifest manifest,
        @CheckForNull String commitSha,
        boolean trusted
) {

    /**
     * Convenience constructor for untrusted libraries (backward compatible).
     */
    public LoadedLibrary(String alias, Path checkoutRoot,
                         @CheckForNull YamlLibraryManifest manifest,
                         @CheckForNull String commitSha) {
        this(alias, checkoutRoot, manifest, commitSha, false);
    }

    /**
     * Whether this library has a manifest. When false, only raw-file references
     * ({@code use: alias/path/to/file.yaml}) are allowed.
     */
    public boolean hasManifest() {
        return manifest != null;
    }
}
