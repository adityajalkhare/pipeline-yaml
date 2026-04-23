package io.jenkins.plugins.pipeline_as_yaml_ng.model.post;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.Step;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.StepDeserializer;

import java.util.List;

/**
 * Represents the {@code post:} block.
 *
 * <pre>
 * post:
 *   always:
 *     - junit: ...
 *   success:
 *     - slackSend: ...
 *   failure:
 *     - emailext: ...
 *   cleanup:
 *     - cleanWs: ...
 * </pre>
 */
public class Post {

    @JsonProperty("always")
    @JsonDeserialize(contentUsing = StepDeserializer.class)
    private List<Step> always;

    @JsonProperty("changed")
    @JsonDeserialize(contentUsing = StepDeserializer.class)
    private List<Step> changed;

    @JsonProperty("fixed")
    @JsonDeserialize(contentUsing = StepDeserializer.class)
    private List<Step> fixed;

    @JsonProperty("regression")
    @JsonDeserialize(contentUsing = StepDeserializer.class)
    private List<Step> regression;

    @JsonProperty("aborted")
    @JsonDeserialize(contentUsing = StepDeserializer.class)
    private List<Step> aborted;

    @JsonProperty("failure")
    @JsonDeserialize(contentUsing = StepDeserializer.class)
    private List<Step> failure;

    @JsonProperty("success")
    @JsonDeserialize(contentUsing = StepDeserializer.class)
    private List<Step> success;

    @JsonProperty("unstable")
    @JsonDeserialize(contentUsing = StepDeserializer.class)
    private List<Step> unstable;

    @JsonProperty("unsuccessful")
    @JsonDeserialize(contentUsing = StepDeserializer.class)
    private List<Step> unsuccessful;

    @JsonProperty("cleanup")
    @JsonDeserialize(contentUsing = StepDeserializer.class)
    private List<Step> cleanup;

    public List<Step> getAlways() { return always; }
    public void setAlways(List<Step> always) { this.always = always; }

    public List<Step> getChanged() { return changed; }
    public void setChanged(List<Step> changed) { this.changed = changed; }

    public List<Step> getFixed() { return fixed; }
    public void setFixed(List<Step> fixed) { this.fixed = fixed; }

    public List<Step> getRegression() { return regression; }
    public void setRegression(List<Step> regression) { this.regression = regression; }

    public List<Step> getAborted() { return aborted; }
    public void setAborted(List<Step> aborted) { this.aborted = aborted; }

    public List<Step> getFailure() { return failure; }
    public void setFailure(List<Step> failure) { this.failure = failure; }

    public List<Step> getSuccess() { return success; }
    public void setSuccess(List<Step> success) { this.success = success; }

    public List<Step> getUnstable() { return unstable; }
    public void setUnstable(List<Step> unstable) { this.unstable = unstable; }

    public List<Step> getUnsuccessful() { return unsuccessful; }
    public void setUnsuccessful(List<Step> unsuccessful) { this.unsuccessful = unsuccessful; }

    public List<Step> getCleanup() { return cleanup; }
    public void setCleanup(List<Step> cleanup) { this.cleanup = cleanup; }
}
