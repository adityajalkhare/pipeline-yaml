package io.jenkins.plugins.pipeline_as_yaml_ng.definition;

/**
 * Thrown when the YAML pipeline file cannot be parsed or fails validation.
 */
public class YamlParseException extends Exception {

    public YamlParseException(String message) {
        super(message);
    }

    public YamlParseException(String message, Throwable cause) {
        super(message, cause);
    }
}
