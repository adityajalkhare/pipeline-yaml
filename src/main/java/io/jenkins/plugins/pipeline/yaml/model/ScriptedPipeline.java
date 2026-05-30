package io.jenkins.plugins.pipeline.yaml.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonSetter;
import com.fasterxml.jackson.annotation.Nulls;
import io.jenkins.plugins.pipeline.yaml.model.post.Post;

import java.util.List;

/**
 * Represents the {@code scripted:} block of a scripted pipeline YAML file.
 *
 * <p>Generates:
 * <pre>
 * node('label') {
 *     try {
 *         stage('S1') { ... }
 *         stage('S2') { ... }
 *     } catch (err) {
 *         // failure steps
 *         throw err
 *     } finally {
 *         // always steps
 *     }
 * }
 * </pre>
 *
 * <p>Example YAML:
 * <pre>
 * scripted:
 *   agent: "docker-agent"
 *   stages:
 *     - stage: Build
 *       steps:
 *         - sh: "mvn clean package"
 *     - stage: Deploy
 *       when:
 *         expression: "env.BRANCH_NAME == 'main'"
 *       steps:
 *         - sh: "kubectl apply -f deploy.yaml"
 *   post:
 *     always:
 *       - sh: "echo done"
 *     failure:
 *       - sh: "echo failed"
 * </pre>
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class ScriptedPipeline {

    /**
     * Node label or map. A plain string becomes {@code node('label') {}}.
     * {@code null} or the string {@code "any"} becomes bare {@code node {}}.
     *
     * <p>Supported shapes:
     * <ul>
     *   <li>{@code agent: "label-string"}</li>
     *   <li>{@code agent: any} (bare)</li>
     * </ul>
     */
    @JsonProperty("agent")
    private Object agent;

    /**
     * Initialization code emitted inside node() before any stage.
     * Each entry is a raw Groovy snippet (variable definitions, expressions, etc.).
     * Preserves arbitrary scripted code that lives outside stages.
     */
    /**
     * Top-level options (wrapper calls that surround all stages).
     * Each entry is a single-key map: {@code {timeout: {time: 30, unit: MINUTES}}},
     * {@code {timestamps: true}}, {@code {retry: 3}}.
     * Emitted as nested wrapper calls around the stage block in generated Groovy.
     */
    @JsonProperty("options")
    @JsonSetter(nulls = Nulls.AS_EMPTY)
    private List<Object> options;

    @JsonProperty("init")
    @JsonSetter(nulls = Nulls.AS_EMPTY)
    private List<String> init;

    @JsonProperty("stages")
    @JsonSetter(nulls = Nulls.AS_EMPTY)
    private List<ScriptedStage> stages;

    /**
     * Post-build actions. Mapped to {@code try/catch/finally} around the stage block:
     * <ul>
     *   <li>{@code always} → {@code finally} block</li>
     *   <li>{@code failure} → {@code catch (err)} block (re-throws)</li>
     *   <li>{@code success} → {@code if (currentBuild.result == null || currentBuild.result == 'SUCCESS')}
     *       inside {@code finally}</li>
     *   <li>{@code unstable} → {@code if (currentBuild.result == 'UNSTABLE')} inside {@code finally}</li>
     * </ul>
     * <p>Reuses the existing {@link Post} model class so the same step lists and
     * {@code StepDeserializer} apply here as in the declarative post block.
     */
    @JsonProperty("post")
    private Post post;

    public Object getAgent() { return agent; }
    public void setAgent(Object agent) { this.agent = agent; }

    public List<Object> getOptions() { return options; }
    public void setOptions(List<Object> options) { this.options = options; }

    public List<String> getInit() { return init; }
    public void setInit(List<String> init) { this.init = init; }

    public List<ScriptedStage> getStages() { return stages; }
    public void setStages(List<ScriptedStage> stages) { this.stages = stages; }

    public Post getPost() { return post; }
    public void setPost(Post post) { this.post = post; }
}
