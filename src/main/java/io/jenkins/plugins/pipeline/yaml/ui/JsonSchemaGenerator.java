package io.jenkins.plugins.pipeline.yaml.ui;

import io.jenkins.plugins.pipeline.yaml.registry.ArgKind;
import io.jenkins.plugins.pipeline.yaml.registry.StepRegistry;
import io.jenkins.plugins.pipeline.yaml.registry.StepRegistry.StepDescriptorEntry;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Generates a JSON Schema for {@code Jenkinsfile.yaml}.
 *
 * <p>The schema combines a hand-authored static skeleton (top-level keys, agent, stages,
 * post, parameter shapes - constructs that don't depend on installed plugins) with a
 * dynamic {@code "stepDefinitions"} section composed at request time from
 * {@link StepRegistry#all()}. Phase 8b: when Jenkins is running, the schema served at
 * {@code GET /pipeline-yaml/schema} reflects the steps actually installed on this
 * controller, giving IDE clients (VS Code YAML extension, IntelliJ JSON Schema) accurate
 * autocomplete with no hand-curation. Per Rule 6: no per-step branches anywhere - the
 * shape of each step entry is derived from {@link StepDescriptorEntry#getArgKinds()}.
 *
 * <p>When the registry is empty (offline / unit test) the schema falls back to the
 * permissive {@code additionalProperties: true} steps shape so static use cases (the
 * SchemaStore-style {@code https://.../Jenkinsfile.yaml.json} reference) still work.
 *
 * <p>SchemaStore registration: schemas published from a Jenkins instance carry
 * controller-specific step definitions, so they are NOT suitable for SchemaStore. Use
 * {@link #generate()} (no registry) for the static SchemaStore copy and the live endpoint
 * for in-Jenkins editor integration.
 */
public class JsonSchemaGenerator {

    private JsonSchemaGenerator() {}

    /** Static schema with permissive steps (SchemaStore-friendly). */
    public static String generate() {
        return composeSchema(null);
    }

    /**
     * Schema with steps composed from the live registry. Falls back to {@link #generate()}
     * shape when {@code registry} is null or empty.
     */
    public static String generate(StepRegistry registry) {
        if (registry == null) return generate();
        Map<String, StepDescriptorEntry> all = registry.all();
        if (all == null || all.isEmpty()) return generate();
        return composeSchema(all);
    }

    private static String composeSchema(Map<String, StepDescriptorEntry> registryEntries) {
        String stepsItems = (registryEntries == null)
                ? PERMISSIVE_STEPS_ITEMS
                : registryDrivenStepsItems(registryEntries);
        return SCHEMA_HEAD + stepsItems + SCHEMA_TAIL;
    }

    /**
     * Returns the {@code "items"} value for the {@code steps} definition: a {@code oneOf}
     * of one branch per discovered step. Each branch requires a single key (the step name)
     * whose value is shaped by the step's {@link ArgKind} parameters. Heterogeneous shapes
     * (UNKNOWN ArgKind, no parameters) get a permissive object.
     */
    private static String registryDrivenStepsItems(Map<String, StepDescriptorEntry> entries) {
        List<String> branches = new ArrayList<>();
        // Always allow control-flow / generic-step shapes alongside the discovered list.
        branches.add(PERMISSIVE_STEP_BRANCH);
        for (StepDescriptorEntry e : entries.values()) {
            if (e == null || e.getFunctionName() == null) continue;
            branches.add(stepBranch(e));
        }
        StringBuilder sb = new StringBuilder();
        sb.append("{\n").append("        \"oneOf\": [\n");
        for (int i = 0; i < branches.size(); i++) {
            sb.append("          ").append(branches.get(i));
            if (i < branches.size() - 1) sb.append(",");
            sb.append("\n");
        }
        sb.append("        ]\n      }");
        return sb.toString();
    }

    /** One {@code oneOf} branch: an object with the step name as a single property. */
    private static String stepBranch(StepDescriptorEntry e) {
        StringBuilder sb = new StringBuilder();
        sb.append("{ \"type\": \"object\", \"required\": [")
                .append(jsonString(e.getFunctionName()))
                .append("], \"properties\": { ")
                .append(jsonString(e.getFunctionName())).append(": ")
                .append(stepValueSchema(e))
                .append(" } }");
        return sb.toString();
    }

    /**
     * Shape of the value attached to a step key. Drives:
     *  - bare scalar shorthand (sole positional, e.g. {@code echo: hello}),
     *  - object form with named args (with property type inferred per-param ArgKind),
     *  - block-bearing wrappers (also accept an array of nested steps via {@code body}).
     */
    private static String stepValueSchema(StepDescriptorEntry e) {
        Map<String, ArgKind> kinds = e.getArgKinds();
        boolean hasParams = kinds != null && !kinds.isEmpty();
        boolean takesBlock = e.takesBlock();
        StringBuilder sb = new StringBuilder("{ \"oneOf\": [");
        // Always allow null/empty (`- step:`) for shorthand.
        sb.append(" { \"type\": \"null\" }");
        // Allow scalar (positional shorthand) when there's a positional arg.
        if (e.getPositionalArgName() != null) {
            sb.append(", { \"type\": [\"string\", \"integer\", \"number\", \"boolean\"] }");
        }
        // Object form with named args.
        if (hasParams) {
            sb.append(", { \"type\": \"object\", \"properties\": {");
            int i = 0;
            for (Map.Entry<String, ArgKind> p : kinds.entrySet()) {
                if (i++ > 0) sb.append(",");
                String paramTypeHint = e.getParameters().get(p.getKey());
                sb.append(" ").append(jsonString(p.getKey())).append(": ")
                        .append(paramSchema(p.getValue(), paramTypeHint));
            }
            sb.append(" }, \"additionalProperties\": true }");
        } else {
            sb.append(", { \"type\": \"object\", \"additionalProperties\": true }");
        }
        // Block-bearing: also allow an array (treated as the body's step list at parse time).
        if (takesBlock) {
            sb.append(", { \"type\": \"array\", \"items\": { \"$ref\": \"#/definitions/steps/items\" } }");
        }
        sb.append(" ] }");
        return sb.toString();
    }

    /** Maps {@link ArgKind} (+ optional Java simple-name hint) to JSON-Schema type. */
    private static String paramSchema(ArgKind kind, String javaTypeHint) {
        if (kind == null) kind = ArgKind.UNKNOWN;
        switch (kind) {
            case SCALAR:           return "{ \"type\": " + jsonScalarType(javaTypeHint) + " }";
            case LIST_OF_SCALARS:  return "{ \"type\": \"array\", \"items\": { \"type\": " + jsonScalarType(javaTypeHint) + " } }";
            case LIST_OF_MAPS:     return "{ \"type\": \"array\", \"items\": { \"type\": \"object\", \"additionalProperties\": true } }";
            case LIST_OF_DESCRIBABLE:
                                   return "{ \"type\": \"array\", \"items\": { \"type\": \"object\", \"additionalProperties\": true } }";
            case MAP:              return "{ \"type\": \"object\", \"additionalProperties\": true }";
            case CLOSURE_BODY:     return "{ \"$ref\": \"#/definitions/steps\" }";
            case HEREDOC_STRING:   return "{ \"type\": \"string\" }";
            case RAW_GROOVY_BODY:  return "{ \"type\": \"string\" }";
            case UNKNOWN:
            default:               return "{}"; // permissive
        }
    }

    /** Java simple-name -> JSON-Schema scalar type token (or union for unknowns). */
    private static String jsonScalarType(String javaTypeHint) {
        if (javaTypeHint == null) return "[\"string\", \"integer\", \"number\", \"boolean\"]";
        switch (javaTypeHint) {
            case "int": case "Integer": case "long": case "Long":
                return "\"integer\"";
            case "double": case "Double": case "float": case "Float":
                return "\"number\"";
            case "boolean": case "Boolean":
                return "\"boolean\"";
            case "String":
                return "\"string\"";
            default:
                return "[\"string\", \"integer\", \"number\", \"boolean\"]";
        }
    }

    /** Minimal JSON string escaping for the step-name keys we emit. */
    private static String jsonString(String s) {
        if (s == null) return "null";
        StringBuilder sb = new StringBuilder("\"");
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '\\': sb.append("\\\\"); break;
                case '"':  sb.append("\\\""); break;
                case '\n': sb.append("\\n"); break;
                case '\r': sb.append("\\r"); break;
                case '\t': sb.append("\\t"); break;
                default:
                    if (c < 0x20) sb.append(String.format("\\u%04x", (int) c));
                    else sb.append(c);
            }
        }
        sb.append("\"");
        return sb.toString();
    }

    private static final String PERMISSIVE_STEP_BRANCH =
            "{ \"type\": \"object\", \"additionalProperties\": true }";

    private static final String PERMISSIVE_STEPS_ITEMS = """
{
        "type": "object",
        "description": "A pipeline step. Built-in typed steps have explicit schemas; auto-discovered plugin steps are also valid at runtime.",
        "additionalProperties": true
      }""";

    // ------------------------------------------------------------------------
    // Static schema skeleton split around the steps[].items shape so the
    // dynamic part can be spliced in without re-emitting the whole schema.
    // ------------------------------------------------------------------------

    private static final String SCHEMA_HEAD = """
{
  "$schema": "http://json-schema.org/draft-07/schema#",
  "$id": "https://plugins.jenkins.io/pipeline-yaml/schema/Jenkinsfile.yaml.json",
  "title": "Jenkinsfile.yaml",
  "description": "Jenkins YAML Pipeline definition (pipeline-yaml plugin). Step shapes are populated from the live StepRegistry when served by a running Jenkins controller.",
  "type": "object",
  "additionalProperties": false,
  "properties": {
    "libraries": {
      "type": "array",
      "description": "Standard Jenkins shared libraries. Emits @Library annotations. For YAML-native libraries, use yamlLibraries: instead.",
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
    "pipeline": { "$ref": "#/definitions/pipeline" },
    "scripted": { "$ref": "#/definitions/scripted" }
  },
  "definitions": {
    "scripted": {
      "type": "object",
      "required": ["stages"],
      "additionalProperties": false,
      "description": "Scripted pipeline. Generates node('label') { try { stages } catch(err) { failure } finally { always } }",
      "properties": {
        "agent":  { "oneOf": [{ "type": "string" }, { "type": "object" }] },
        "stages": { "type": "array", "items": { "$ref": "#/definitions/scriptedStage" }, "minItems": 1 },
        "post":   { "$ref": "#/definitions/post" }
      }
    },
    "scriptedStage": {
      "type": "object",
      "required": ["stage"],
      "additionalProperties": false,
      "properties": {
        "stage":    { "type": "string" },
        "agent":    { "oneOf": [{ "type": "string" }, { "type": "object" }] },
        "when":     {
          "type": "object",
          "additionalProperties": false,
          "properties": { "expression": { "type": "string" } }
        },
        "steps":    { "$ref": "#/definitions/steps" },
        "parallel": {
          "type": "object",
          "additionalProperties": { "$ref": "#/definitions/steps" },
          "description": "Parallel branches. Each key is the branch name, value is a list of steps."
        }
      }
    },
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
      "items": """;

    private static final String SCHEMA_TAIL = """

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
