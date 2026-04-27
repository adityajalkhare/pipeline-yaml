package io.jenkins.plugins.pipeline.yaml.model;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonSetter;
import com.fasterxml.jackson.annotation.Nulls;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import io.jenkins.plugins.pipeline.yaml.model.agent.Agent;
import io.jenkins.plugins.pipeline.yaml.model.option.PipelineOption;
import io.jenkins.plugins.pipeline.yaml.model.parameter.ParameterDefinition;
import io.jenkins.plugins.pipeline.yaml.model.post.Post;
import io.jenkins.plugins.pipeline.yaml.model.trigger.TriggerDefinition;

import java.util.List;
import java.util.Map;

/**
 * Represents the {@code pipeline:} block in a declarative YAML pipeline.
 */
public class Pipeline {

    @JsonProperty("agent")
    private Agent agent;

    @JsonProperty("stages")
    @JsonSetter(nulls = Nulls.AS_EMPTY)
    private List<Stage> stages;

    @JsonProperty("environment")
    @JsonSetter(nulls = Nulls.AS_EMPTY)
    private Map<String, Object> environment;

    @JsonProperty("parameters")
    @JsonSetter(nulls = Nulls.AS_EMPTY)
    private List<ParameterDefinition> parameters;

    @JsonProperty("post")
    private Post post;

    @JsonProperty("options")
    @JsonSetter(nulls = Nulls.AS_EMPTY)
    @JsonDeserialize(contentUsing = PipelineOption.Deserializer.class)
    private List<PipelineOption> options;

    @JsonProperty("triggers")
    @JsonSetter(nulls = Nulls.AS_EMPTY)
    @JsonDeserialize(contentUsing = TriggerDefinition.Deserializer.class)
    private List<TriggerDefinition> triggers;

    @JsonProperty("libraries")
    @JsonSetter(nulls = Nulls.AS_EMPTY)
    private List<Map<String, Object>> libraries;

    @JsonProperty("helpers")
    @JsonSetter(nulls = Nulls.AS_EMPTY)
    private List<Map<String, Object>> helpers;

    @JsonProperty("tools")
    @JsonSetter(nulls = Nulls.AS_EMPTY)
    @JsonDeserialize(contentUsing = io.jenkins.plugins.pipeline.yaml.model.tool.ToolDefinition.Deserializer.class)
    private List<io.jenkins.plugins.pipeline.yaml.model.tool.ToolDefinition> tools;

    public Agent getAgent() {
        return agent;
    }

    public void setAgent(Agent agent) {
        this.agent = agent;
    }

    public List<Stage> getStages() {
        return stages;
    }

    public void setStages(List<Stage> stages) {
        this.stages = stages;
    }

    public Map<String, Object> getEnvironment() {
        return environment;
    }

    public void setEnvironment(Map<String, Object> environment) {
        this.environment = environment;
    }

    public List<ParameterDefinition> getParameters() {
        return parameters;
    }

    public void setParameters(List<ParameterDefinition> parameters) {
        this.parameters = parameters;
    }

    public Post getPost() {
        return post;
    }

    public void setPost(Post post) {
        this.post = post;
    }

    public List<PipelineOption> getOptions() {
        return options;
    }

    public void setOptions(List<PipelineOption> options) {
        this.options = options;
    }

    public List<TriggerDefinition> getTriggers() {
        return triggers;
    }

    public void setTriggers(List<TriggerDefinition> triggers) {
        this.triggers = triggers;
    }

    public List<Map<String, Object>> getLibraries() {
        return libraries;
    }

    public void setLibraries(List<Map<String, Object>> libraries) {
        this.libraries = libraries;
    }

    public List<Map<String, Object>> getHelpers() {
        return helpers;
    }

    public void setHelpers(List<Map<String, Object>> helpers) {
        this.helpers = helpers;
    }

    public List<io.jenkins.plugins.pipeline.yaml.model.tool.ToolDefinition> getTools() {
        return tools;
    }

    public void setTools(List<io.jenkins.plugins.pipeline.yaml.model.tool.ToolDefinition> tools) {
        this.tools = tools;
    }
}
