package io.jenkins.plugins.pipeline.yaml.library;

import edu.umd.cs.findbugs.annotations.CheckForNull;

import java.io.Serializable;
import java.util.Objects;

/**
 * Captures the resolved state of a library at build time, used for deterministic replay.
 *
 * <p>This is a plain class (not a record) because Jenkins XStream2 cannot
 * reliably deserialize Java records on restart, which causes the entire
 * {@code build.xml} unmarshal to fail and all Run fields (timestamp, etc.)
 * to revert to defaults (epoch 0).
 */
public final class LibraryLock implements Serializable {

    private static final long serialVersionUID = 1L;

    private String alias;
    private @CheckForNull String url;
    private @CheckForNull String ref;
    private @CheckForNull String commitSha;
    private @CheckForNull String version;

    /** No-arg constructor required by XStream. */
    public LibraryLock() {
    }

    public LibraryLock(String alias, @CheckForNull String url,
                       @CheckForNull String ref, @CheckForNull String commitSha,
                       @CheckForNull String version) {
        this.alias = alias;
        this.url = url;
        this.ref = ref;
        this.commitSha = commitSha;
        this.version = version;
    }

    public String alias() { return alias; }
    public @CheckForNull String url() { return url; }
    public @CheckForNull String ref() { return ref; }
    public @CheckForNull String commitSha() { return commitSha; }
    public @CheckForNull String version() { return version; }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof LibraryLock that)) return false;
        return Objects.equals(alias, that.alias)
                && Objects.equals(url, that.url)
                && Objects.equals(ref, that.ref)
                && Objects.equals(commitSha, that.commitSha)
                && Objects.equals(version, that.version);
    }

    @Override
    public int hashCode() {
        return Objects.hash(alias, url, ref, commitSha, version);
    }

    @Override
    public String toString() {
        return "LibraryLock[alias=" + alias + ", url=" + url
                + ", ref=" + ref + ", commitSha=" + commitSha
                + ", version=" + version + "]";
    }
}
