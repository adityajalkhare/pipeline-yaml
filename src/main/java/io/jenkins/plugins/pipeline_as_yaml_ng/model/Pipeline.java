package io.jenkins.plugins.pipeline_as_yaml_ng.model;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.agent.Agent;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.option.PipelineOption;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.parameter.ParameterDefinition;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.post.Post;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.trigger.TriggerDefinition;

import java.util.List;
import java.util.Map;

/**
 * Represents the {@code pipeline:} block in a declarative YAML pipeline.
 */
public class Pipeline {

    @JsonProperty("agent")
    private Agent agent;

    @JsonProperty("stages")
    private List<Stage> stages;

    @JsonProperty("environment")
    private Map<String, Object> environment;

    @JsonProperty("parameters")
    private List<ParameterDefinition> parameters;

    @JsonProperty("post")
    private Post post;

    @JsonProperty("options")
    @JsonDeserialize(contentUsing = PipelineOption.Deserializer.class)
    private List<PipelineOption> options;

    @JsonProperty("triggers")
    @JsonDeserialize(contentUsing = TriggerDefinition.Deserializer.class)
    private List<TriggerDefinition> triggers;

    @JsonProperty("libraries")
    private List<Map<String, Object>> libraries;

    @JsonProperty("helpers")
    private List<Map<String, Object>> helpers;

    @JsonProperty("tools")
    @JsonDeserialize(contentUsing = io.jenkins.plugins.pipeline_as_yaml_ng.model.tool.ToolDefinition.Deserializer.class)
    private List<io.jenkins.plugins.pipeline_as_yaml_ng.model.tool.ToolDefinition> tools;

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

    public List<io.jenkins.plugins.pipeline_as_yaml_ng.model.tool.ToolDefinition> getTools() {
        return tools;
    }

    public void setTools(List<io.jenkins.plugins.pipeline_as_yaml_ng.model.tool.ToolDefinition> tools) {
        this.tools = tools;
    }
}
