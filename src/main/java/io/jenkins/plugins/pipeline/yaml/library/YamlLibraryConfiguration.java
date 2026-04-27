package io.jenkins.plugins.pipeline.yaml.library;

import edu.umd.cs.findbugs.annotations.CheckForNull;
import hudson.Extension;
import hudson.model.AbstractDescribableImpl;
import hudson.model.Descriptor;
import jenkins.model.GlobalConfiguration;
import net.sf.json.JSONObject;
import org.kohsuke.stapler.DataBoundConstructor;
import org.kohsuke.stapler.DataBoundSetter;
import org.kohsuke.stapler.StaplerRequest;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Global configuration for YAML shared libraries (Phase 7.12).
 *
 * <p>Provides:
 * <ul>
 *   <li><b>Global libraries:</b> pre-declared libraries available to all jobs
 *       without a per-job {@code yamlLibraries:} block.</li>
 *   <li><b>Trusted library URLs:</b> repository URLs whose script exports
 *       run unsandboxed (Phase 7.9).</li>
 *   <li><b>Library recursion limit:</b> max depth for nested {@code use:} calls.</li>
 * </ul>
 *
 * <p>Configurable via Manage Jenkins or JCasC:
 * <pre>
 * unclassified:
 *   yamlLibraryConfiguration:
 *     trustedLibraryUrls:
 *       - "https://github.com/org/platform-lib.git"
 *     libraryRecursionLimit: 10
 *     globalLibraries:
 *       - name: platform
 *         url: "https://github.com/org/platform-lib.git"
 *         ref: "v1.4.0"
 *         credentials: github-pat
 * </pre>
 */
@Extension
public class YamlLibraryConfiguration extends GlobalConfiguration {

    private List<String> trustedLibraryUrls = new ArrayList<>();
    private List<TrustedUrlEntry> trustedUrlEntries = new ArrayList<>();
    private int libraryRecursionLimit = 10;
    private List<GlobalLibraryEntry> globalLibraries = new ArrayList<>();

    public YamlLibraryConfiguration() {
        // load() requires Jenkins context; skip in headless/test environments
        try {
            load();
        } catch (Exception ignored) {
            // Running outside Jenkins (e.g. unit tests) - defaults are fine
        }
    }

    /**
     * Gets the singleton instance.
     */
    public static YamlLibraryConfiguration get() {
        return GlobalConfiguration.all().get(YamlLibraryConfiguration.class);
    }

    // --- Trusted library URLs ---

    public List<String> getTrustedLibraryUrls() {
        return trustedLibraryUrls != null ? trustedLibraryUrls : Collections.emptyList();
    }

    @DataBoundSetter
    public void setTrustedLibraryUrls(List<String> trustedLibraryUrls) {
        this.trustedLibraryUrls = trustedLibraryUrls != null ? new ArrayList<>(trustedLibraryUrls) : new ArrayList<>();
        this.trustedUrlEntries = this.trustedLibraryUrls.stream()
            .map(TrustedUrlEntry::new).collect(java.util.stream.Collectors.toCollection(ArrayList::new));
        safeSave();
    }

    public List<TrustedUrlEntry> getTrustedUrlEntries() {
        if (trustedUrlEntries == null || trustedUrlEntries.isEmpty()) {
            // Migrate from legacy trustedLibraryUrls
            if (trustedLibraryUrls != null && !trustedLibraryUrls.isEmpty()) {
                trustedUrlEntries = trustedLibraryUrls.stream()
                    .map(TrustedUrlEntry::new).collect(java.util.stream.Collectors.toCollection(ArrayList::new));
            } else {
                trustedUrlEntries = new ArrayList<>();
            }
        }
        return trustedUrlEntries;
    }

    @DataBoundSetter
    public void setTrustedUrlEntries(List<TrustedUrlEntry> entries) {
        this.trustedUrlEntries = entries != null ? new ArrayList<>(entries) : new ArrayList<>();
        this.trustedLibraryUrls = this.trustedUrlEntries.stream()
            .map(TrustedUrlEntry::getUrl)
            .filter(u -> u != null && !u.isBlank())
            .collect(java.util.stream.Collectors.toCollection(ArrayList::new));
        safeSave();
    }

    /**
     * Returns the trusted URLs as a set for fast lookup.
     */
    public Set<String> getTrustedUrlSet() {
        return trustedLibraryUrls != null ? new HashSet<>(trustedLibraryUrls) : Collections.emptySet();
    }

    // --- Library recursion limit ---

    public int getLibraryRecursionLimit() {
        return libraryRecursionLimit;
    }

    @DataBoundSetter
    public void setLibraryRecursionLimit(int libraryRecursionLimit) {
        this.libraryRecursionLimit = Math.max(1, Math.min(100, libraryRecursionLimit));
        safeSave();
    }

    // --- Global libraries ---

    public List<GlobalLibraryEntry> getGlobalLibraries() {
        return globalLibraries != null ? globalLibraries : Collections.emptyList();
    }

    @DataBoundSetter
    public void setGlobalLibraries(List<GlobalLibraryEntry> globalLibraries) {
        this.globalLibraries = globalLibraries != null ? new ArrayList<>(globalLibraries) : new ArrayList<>();
        safeSave();
    }

    @Override
    public boolean configure(StaplerRequest req, JSONObject json) throws FormException {
        req.bindJSON(this, json);
        safeSave();
        return true;
    }

    private void safeSave() {
        try {
            save();
        } catch (Exception ignored) {
            // Outside Jenkins context (e.g. unit tests)
        }
    }

    /**
     * A globally configured library entry.
     */
    public static class GlobalLibraryEntry extends AbstractDescribableImpl<GlobalLibraryEntry> {
        private String name;
        private String url;
        private String ref;
        private String credentials;
        private boolean trusted;

        @DataBoundConstructor
        public GlobalLibraryEntry() {}

        public GlobalLibraryEntry(String name, String url, String ref,
                                   @CheckForNull String credentials, boolean trusted) {
            this.name = name;
            this.url = url;
            this.ref = ref;
            this.credentials = credentials;
            this.trusted = trusted;
        }

        public String getName() { return name; }
        @DataBoundSetter public void setName(String name) { this.name = name; }
        public String getUrl() { return url; }
        @DataBoundSetter public void setUrl(String url) { this.url = url; }
        public String getRef() { return ref; }
        @DataBoundSetter public void setRef(String ref) { this.ref = ref; }
        public String getCredentials() { return credentials; }
        @DataBoundSetter public void setCredentials(String credentials) { this.credentials = credentials; }
        public boolean isTrusted() { return trusted; }
        @DataBoundSetter public void setTrusted(boolean trusted) { this.trusted = trusted; }

        @Extension
        public static class DescriptorImpl extends Descriptor<GlobalLibraryEntry> {
            @Override
            public String getDisplayName() {
                return "YAML Library";
            }
        }
    }

    /**
     * Describable wrapper for a single trusted library URL string,
     * so that {@code f:repeatableProperty} can bind it in Jelly.
     */
    public static class TrustedUrlEntry extends AbstractDescribableImpl<TrustedUrlEntry> {
        private String url;

        @DataBoundConstructor
        public TrustedUrlEntry(String url) {
            this.url = url;
        }

        public String getUrl() { return url; }

        @Extension
        public static class DescriptorImpl extends Descriptor<TrustedUrlEntry> {
            @Override
            public String getDisplayName() {
                return "Trusted URL";
            }
        }
    }
}
