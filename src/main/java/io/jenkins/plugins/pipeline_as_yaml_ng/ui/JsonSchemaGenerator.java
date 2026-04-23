package io.jenkins.plugins.pipeline_as_yaml_ng.ui;

/**
 * Generates a JSON Schema for {@code Jenkinsfile.yaml} (Step 23).
 *
 * The schema covers the statically-known constructs (built-in typed steps).
 * Auto-discovered steps via the {@link io.jenkins.plugins.pipeline_as_yaml_ng.registry.StepRegistry}
 * are NOT included because they depend on which plugins are installed on a specific
 * Jenkins instance, making them impossible to enumerate in a static offline schema.
 *
 * The schema is intentionally permissive for {@code steps:} arrays (using
 * {@code additionalProperties: true}) so that generic/auto-discovered steps do not
 * produce false schema violations in IDE tooling.
 *
 * <b>Where the schema is served:</b>
 * {@code GET /pipeline-as-yaml-ng/schema}
 *
 * <b>SchemaStore registration:</b>
 * The schema is designed to be registered at
 * {@code https://raw.githubusercontent.com/.../schema/Jenkinsfile.yaml.json}
 * so that IDEs auto-associate it with files named {@code Jenkinsfile.yaml}.
 */
public class JsonSchemaGenerator {

    private JsonSchemaGenerator() {}

    /**
     * Returns the complete JSON Schema as a string.
     * This is a hand-authored schema (not auto-generated from reflection) to keep
     * the output stable and readable for IDE tooling.
     */
    public static String generate() {
        return SCHEMA;
    }

    // Language note: the schema is defined as a Java string literal rather than
    // a resource file so it travels with the plugin JAR and is always in sync
    // with the plugin version.  A future Phase 6 task can move it to a file and
    // serve it with proper versioning.

    private static final String SCHEMA = """
{
  "$schema": "http://json-schema.org/draft-07/schema#",
  "$id": "https://plugins.jenkins.io/pipeline-as-yaml-ng/schema/Jenkinsfile.yaml.json",
  "title": "Jenkinsfile.yaml",
  "description": "Jenkins YAML Pipeline definition (pipeline-as-yaml-ng plugin). Auto-discovered steps (those contributed by installed plugins) are not listed here but are valid at runtime.",
  "type": "object",
  "required": ["schemaVersion", "pipeline"],
  "additionalProperties": false,
  "properties": {
    "schemaVersion": {
      "type": "integer",
      "description": "Schema version. Currently must be 1.",
      "enum": [1]
    },
    "extends": {
      "type": "object",
      "description": "Extend a pipeline template (Step 19).",
      "required": ["template"],
      "additionalProperties": false,
      "properties": {
        "template": { "type": "string", "description": "Relative path to the template YAML file." },
        "inputs": { "type": "object", "description": "Input values to pass to the template.", "additionalProperties": true }
      }
    },
    "libraries": {
      "type": "array",
      "description": "Shared libraries to import via @Library annotation.",
      "items": {
        "type": "object",
        "properties": {
          "name": { "type": "string" },
          "version": { "type": "string" },
          "implicit": { "type": "boolean" }
        }
      }
    },
    "helpers": {
      "type": "array",
      "description": "Groovy helper method definitions emitted before the pipeline block.",
      "items": {
        "type": "object",
        "required": ["name"],
        "properties": {
          "name": { "type": "string" },
          "nonCPS": { "type": "boolean", "default": false },
          "body": { "type": "string" },
          "params": {
            "type": "array",
            "items": {
              "type": "object",
              "properties": {
                "name": { "type": "string" },
                "type": { "type": "string" }
              }
            }
          }
        }
      }
    },
    "vars": {
      "type": "object",
      "description": "Pipeline-scoped variable definitions (def VAR = value).",
      "additionalProperties": true
    },
    "commands": {
      "type": "array",
      "description": "Named reusable step sequences emitted as Groovy closures.",
      "items": {
        "type": "object",
        "required": ["name"],
        "properties": {
          "name": { "type": "string" },
          "inputs": {
            "type": "array",
            "items": {
              "type": "object",
              "properties": {
                "name": { "type": "string" },
                "type": { "type": "string", "default": "string" }
              }
            }
          },
          "steps": { "$ref": "#/definitions/steps" }
        }
      }
    },
    "properties": {
      "type": "array",
      "description": "Generates properties([...]) before pipeline {}. Cannot be combined with pipeline.parameters.",
      "items": { "type": "object", "additionalProperties": true }
    },
    "pipeline": { "$ref": "#/definitions/pipeline" }
  },
  "definitions": {
    "pipeline": {
      "type": "object",
      "required": ["agent", "stages"],
      "additionalProperties": false,
      "properties": {
        "agent":       { "$ref": "#/definitions/agent" },
        "stages":      { "type": "array", "items": { "$ref": "#/definitions/stage" }, "minItems": 1 },
        "environment": { "$ref": "#/definitions/environment" },
        "parameters":  { "type": "array", "items": { "$ref": "#/definitions/parameter" } },
        "options":     { "type": "array", "items": { "type": "object", "additionalProperties": true } },
        "triggers":    { "type": "array", "items": { "type": "object", "additionalProperties": true } },
        "tools":       { "type": "array", "items": { "type": "object", "additionalProperties": true } },
        "post":        { "$ref": "#/definitions/post" },
        "libraries":   { "type": "array", "items": { "type": "object" } },
        "helpers":     { "type": "array", "items": { "type": "object" } }
      }
    },
    "agent": {
      "oneOf": [
        { "type": "string", "enum": ["any", "none"] },
        {
          "type": "object",
          "additionalProperties": false,
          "properties": {
            "label":      { "type": "string" },
            "node":       { "type": "object" },
            "docker":     { "oneOf": [{ "type": "string" }, { "type": "object" }] },
            "dockerfile": { "oneOf": [{ "type": "boolean" }, { "type": "object" }] },
            "kubernetes": { "type": "object" }
          }
        }
      ]
    },
    "environment": {
      "type": "object",
      "additionalProperties": { "oneOf": [{ "type": "string" }, { "type": "object" }] }
    },
    "parameter": {
      "type": "object",
      "additionalProperties": false,
      "properties": {
        "string":         { "type": "object" },
        "booleanParam":   { "type": "object" },
        "choice":         { "type": "object" },
        "text":           { "type": "object" },
        "password":       { "type": "object" },
        "file":           { "type": "object" }
      }
    },
    "stage": {
      "type": "object",
      "required": ["stage"],
      "additionalProperties": false,
      "properties": {
        "stage":       { "type": "string" },
        "agent":       { "$ref": "#/definitions/agent" },
        "when":        { "type": "object", "additionalProperties": true },
        "environment": { "$ref": "#/definitions/environment" },
        "tools":       { "type": "array" },
        "options":     { "type": "array" },
        "input":       { "type": "object" },
        "steps":       { "$ref": "#/definitions/steps" },
        "parallel":    { "type": "array", "items": { "$ref": "#/definitions/stage" } },
        "stages":      { "type": "array", "items": { "$ref": "#/definitions/stage" } },
        "matrix":      { "type": "object" },
        "post":        { "$ref": "#/definitions/post" }
      }
    },
    "steps": {
      "type": "array",
      "items": {
        "type": "object",
        "description": "A pipeline step. Built-in typed steps have explicit schemas; auto-discovered plugin steps are also valid at runtime.",
        "additionalProperties": true
      }
    },
    "post": {
      "type": "object",
      "additionalProperties": false,
      "properties": {
        "always":     { "$ref": "#/definitions/steps" },
        "success":    { "$ref": "#/definitions/steps" },
        "failure":    { "$ref": "#/definitions/steps" },
        "unstable":   { "$ref": "#/definitions/steps" },
        "aborted":    { "$ref": "#/definitions/steps" },
        "notBuilt":   { "$ref": "#/definitions/steps" },
        "changed":    { "$ref": "#/definitions/steps" },
        "fixed":      { "$ref": "#/definitions/steps" },
        "regression": { "$ref": "#/definitions/steps" },
        "cleanup":    { "$ref": "#/definitions/steps" }
      }
    }
  }
}
""";
}
