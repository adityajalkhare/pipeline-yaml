package io.jenkins.plugins.yamlpipeline;

/**
 * Shared logging constants for the plugin. Keeping the prefix in one place
 * means console / log output stays consistent and a single edit retitles
 * every message the plugin emits.
 */
public final class PluginLog {

    /** Prefix prepended to every line the plugin writes to a build console. */
    public static final String PREFIX = "[Pipeline As YAML - Next Gen] ";

    private PluginLog() {}
}
