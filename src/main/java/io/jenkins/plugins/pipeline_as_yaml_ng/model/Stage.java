package io.jenkins.plugins.pipeline_as_yaml_ng.model;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.agent.Agent;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.input.InputDirective;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.matrix.MatrixDirective;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.option.PipelineOption;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.post.Post;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.Step;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.StepDeserializer;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.control.ItemsExpression;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.tool.ToolDefinition;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.when.WhenCondition;

import java.util.List;
import java.util.Map;

/**
 * Represents a {@code stage:} entry under {@code stages:}.
 *
 * When the {@code each:} field is set (no {@code stage:} name required), this entry becomes
 * a dynamic loop that generates {@code items.each { as -> }} Groovy wrapping the sub-stages.
 *
 * <pre>
 * stages:
 *   - each:
 *       items: "['api', 'web', 'worker']"
 *       as: svc
 *     stages:
 *       - stage: "Deploy ${svc}"
 *         steps:
 *           - sh: "deploy.sh ${svc}"
 * </pre>
 */
public class Stage {

    /**
     * Iteration directive for stage-level {@code each:} loops.
     */
    public static class EachDirective {
        @JsonProperty("items") private ItemsExpression items;
        @JsonProperty("as") private String as;

        public ItemsExpression getItems() { return items; }
        public void setItems(ItemsExpression items) { this.items = items; }
        public String getAs() { return as; }
        public void setAs(String as) { this.as = as; }
    }

    @JsonProperty("stage")
    private String name;

    @JsonProperty("each")
    private EachDirective each;

    @JsonProperty("agent")
    private Agent agent;

    @JsonProperty("when")
    private WhenCondition when;

    @JsonProperty("environment")
    private Map<String, Object> environment;

    @JsonProperty("steps")
    @JsonDeserialize(contentUsing = StepDeserializer.class)
    private List<Step> steps;

    @JsonProperty("parallel")
    private List<Stage> parallel;

    @JsonProperty("stages")
    private List<Stage> stages;

    @JsonProperty("post")
    private Post post;

    @JsonProperty("matrix")
    private MatrixDirective matrix;

    @JsonProperty("input")
    private InputDirective input;

    @JsonProperty("tools")
    @JsonDeserialize(contentUsing = ToolDefinition.Deserializer.class)
    private List<ToolDefinition> tools;

    @JsonProperty("options")
    @JsonDeserialize(contentUsing = PipelineOption.Deserializer.class)
    private List<PipelineOption> options;

    public String getName() { return name; }
    public void setName(String name) { this.name = name; }

    public EachDirective getEach() { return each; }
    public void setEach(EachDirective each) { this.each = each; }

    public Agent getAgent() { return agent; }
    public void setAgent(Agent agent) { this.agent = agent; }

    public WhenCondition getWhen() { return when; }
    public void setWhen(WhenCondition when) { this.when = when; }

    public Map<String, Object> getEnvironment() { return environment; }
    public void setEnvironment(Map<String, Object> environment) { this.environment = environment; }

    public List<Step> getSteps() { return steps; }
    public void setSteps(List<Step> steps) { this.steps = steps; }

    public List<Stage> getParallel() { return parallel; }
    public void setParallel(List<Stage> parallel) { this.parallel = parallel; }

    public List<Stage> getStages() { return stages; }
    public void setStages(List<Stage> stages) { this.stages = stages; }

    public Post getPost() { return post; }
    public void setPost(Post post) { this.post = post; }

    public MatrixDirective getMatrix() { return matrix; }
    public void setMatrix(MatrixDirective matrix) { this.matrix = matrix; }

    public InputDirective getInput() { return input; }
    public void setInput(InputDirective input) { this.input = input; }

    public List<ToolDefinition> getTools() { return tools; }
    public void setTools(List<ToolDefinition> tools) { this.tools = tools; }

    public List<PipelineOption> getOptions() { return options; }
    public void setOptions(List<PipelineOption> options) { this.options = options; }
}

