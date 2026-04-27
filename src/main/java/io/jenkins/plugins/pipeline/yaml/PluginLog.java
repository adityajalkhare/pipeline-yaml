package io.jenkins.plugins.pipeline.yaml;

/**
 * Shared logging constants for the plugin. Keeping the prefix in one place
 * means console / log output stays consistent and a single edit retitles
 * every message the plugin emits.
 */
public final class PluginLog {

    /** Prefix prepended to every line the plugin writes to a build console. */
    public static final String PREFIX = "[YAML Pipeline] ";

    private PluginLog() {}
}
