package io.jenkins.plugins.pipeline.yaml.model;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonSetter;
import com.fasterxml.jackson.annotation.Nulls;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import io.jenkins.plugins.pipeline.yaml.model.step.Step;
import io.jenkins.plugins.pipeline.yaml.model.step.StepDeserializer;

import java.util.List;
import java.util.Map;

/**
 * Represents a single stage inside a {@code scripted:} pipeline.
 *
 * <p>Emits as:
 * <pre>
 * [if (when.expression) {]
 *   [node('agent') {]
 *     stage('name') {
 *       // steps or parallel branches
 *     }
 *   [}]
 * [}]
 * </pre>
 *
 * <p>At least one of {@code steps:} or {@code parallel:} must be present.
 */
public class ScriptedStage {

    @JsonProperty("stage")
    private String name;

    @JsonProperty("steps")
    @JsonSetter(nulls = Nulls.AS_EMPTY)
    @JsonDeserialize(contentUsing = StepDeserializer.class)
    private List<Step> steps;

    @JsonProperty("when")
    private ScriptedWhen when;

    /**
     * Parallel branches. Each entry key is the branch name; the value is the list
     * of steps for that branch. Emitted as {@code parallel(name: { steps }, ...)}.
     *
     * <p>Typed as {@code Map<String, List<Step>>}. Jackson deserializes this as a plain
     * map of lists; {@code StepDeserializer} is applied per-list via a custom deserializer
     * on {@link ScriptedPipeline} when reading the map values.
     */
    @JsonProperty("parallel")
    private Map<String, Object> parallel;

    /**
     * Optional per-stage node label or node-config map. When present, the stage body
     * is wrapped in an additional {@code node('label') { }} call.
     */
    @JsonProperty("agent")
    private Object agent;

    public String getName() { return name; }
    public void setName(String name) { this.name = name; }

    public List<Step> getSteps() { return steps; }
    public void setSteps(List<Step> steps) { this.steps = steps; }

    public ScriptedWhen getWhen() { return when; }
    public void setWhen(ScriptedWhen when) { this.when = when; }

    public Map<String, Object> getParallel() { return parallel; }
    public void setParallel(Map<String, Object> parallel) { this.parallel = parallel; }

    public Object getAgent() { return agent; }
    public void setAgent(Object agent) { this.agent = agent; }
}
