package io.jenkins.plugins.pipeline_as_yaml_ng.validation;

/**
 * A single validation problem found by {@link YamlValidator}.
 *
 * Includes a 1-based source line number, a YAML path (e.g. {@code pipeline.stages}),
 * a human-readable message, and a severity level.
 */
public final class ValidationIssue {

    public enum Severity {
        /** Blocks the build. */
        ERROR,
        /** Logged but does not block. */
        WARNING,
        /** Informational only. */
        INFO
    }

    private final Severity severity;
    private final int line;
    private final String path;
    private final String message;

    private ValidationIssue(Severity severity, int line, String path, String message) {
        this.severity = severity;
        this.line     = line;
        this.path     = path;
        this.message  = message;
    }

    public static ValidationIssue error(int line, String path, String message) {
        return new ValidationIssue(Severity.ERROR, line, path, message);
    }

    public static ValidationIssue warning(int line, String path, String message) {
        return new ValidationIssue(Severity.WARNING, line, path, message);
    }

    public static ValidationIssue info(int line, String path, String message) {
        return new ValidationIssue(Severity.INFO, line, path, message);
    }

    public Severity getSeverity() { return severity; }

    /** 1-based line number in the source YAML. 0 means the line is unknown. */
    public int getLine()     { return line; }
    public String getPath()  { return path; }
    public String getMessage() { return message; }

    public boolean isError() { return severity == Severity.ERROR; }

    @Override
    public String toString() {
        String lineStr = line > 0 ? "line " + line : "unknown line";
        return "[" + severity + "] " + lineStr + " (" + path + "): " + message;
    }
}
