package io.jenkins.plugins.pipeline.yaml.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonSetter;
import com.fasterxml.jackson.annotation.Nulls;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import io.jenkins.plugins.pipeline.yaml.model.agent.Agent;
import io.jenkins.plugins.pipeline.yaml.model.parameter.ParameterDefinition;
import io.jenkins.plugins.pipeline.yaml.model.post.Post;
import io.jenkins.plugins.pipeline.yaml.model.when.WhenCondition;

import java.util.List;
import java.util.Map;

/**
 * Top-level model for a declarative pipeline YAML file.
 *
 * <pre>
 * # Step 13 - properties([...]) preamble before pipeline {}
 * properties:
 *   - buildDiscarder:
 *       logRotator: { numToKeepStr: '10' }
 *   - disableConcurrentBuilds: {}
 *   - script: "parametersProvider.branches('master')"
 * # Step 16 - pipeline-scoped variable definitions
 * vars:
 *   MY_VAR: hello
 *   ITEMS: [a, b, c]
 * # Step 16 - reusable step sequences with inputs
 * commands:
 *   - name: deployApp
 *     inputs:
 *       - name: env
 *         type: string
 *     steps:
 *       - sh: "deploy.sh ${env}"
 * pipeline:
 *   agent: ...
 *   stages: [...]
 * </pre>
 */
@JsonIgnoreProperties({"resources", "yamlLibraries", "use", "schemaVersion"})
public class PipelineRoot {

    @JsonProperty("pipeline")
    private Pipeline pipeline;

    @JsonProperty("scripted")
    private ScriptedPipeline scripted;

    /**
     * Raw Groovy code snippets emitted before the node() block.
     * Used for helper function definitions, @Library annotations, etc.
     */
    @JsonProperty("preamble")
    @JsonSetter(nulls = Nulls.AS_EMPTY)
    private List<String> preamble;

    /**
     * Generates a {@code properties([...])} call before {@code pipeline {}}.
     * Each entry is a map with one key (the property function name) whose value
     * is either a nested map of named params or an empty map for no-arg calls.
     * A special {@code script:} entry emits raw Groovy (for shared-lib calls).
     */
    @JsonProperty("properties")
    @JsonSetter(nulls = Nulls.AS_EMPTY)
    private List<Map<String, Object>> propertiesPreamble;

    /**
     * Pipeline-scoped Groovy variable definitions emitted as {@code def} statements
     * before the {@code pipeline {}} block.  Values can be strings, numbers, booleans,
     * or lists/maps (emitted as Groovy literals).
     */
    @JsonProperty("vars")
    @JsonSetter(nulls = Nulls.AS_EMPTY)
    private Map<String, Object> vars;

    /**
     * Named reusable step sequences.  Each command is emitted as a Groovy closure
     * {@code def commandName = { inputs -> steps }} before the pipeline block.
     */
    @JsonProperty("commands")
    @JsonSetter(nulls = Nulls.AS_EMPTY)
    private List<Map<String, Object>> commands;

    public Pipeline getPipeline() {
        return pipeline;
    }

    public void setPipeline(Pipeline pipeline) {
        this.pipeline = pipeline;
    }

    public ScriptedPipeline getScripted() {
        return scripted;
    }

    public void setScripted(ScriptedPipeline scripted) {
        this.scripted = scripted;
    }

    public List<Map<String, Object>> getPropertiesPreamble() {
        return propertiesPreamble;
    }

    public void setPropertiesPreamble(List<Map<String, Object>> propertiesPreamble) {
        this.propertiesPreamble = propertiesPreamble;
    }

    public Map<String, Object> getVars() {
        return vars;
    }

    public void setVars(Map<String, Object> vars) {
        this.vars = vars;
    }

    public List<Map<String, Object>> getCommands() {
        return commands;
    }

    public void setCommands(List<Map<String, Object>> commands) {
        this.commands = commands;
    }

    public List<String> getPreamble() {
        return preamble;
    }

    public void setPreamble(List<String> preamble) {
        this.preamble = preamble;
    }
}

