package io.jenkins.plugins.pipeline_as_yaml_ng.model.step.core;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.Step;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.StepVisitor;

import java.util.Map;

/**
 * {@code checkout:} step.
 *
 * <pre>
 * - checkout: scm
 * # or
 * - checkout:
 *     scm: scm
 *     poll: false
 *     changelog: false
 * </pre>
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class CheckoutStep extends Step {

    /** The SCM object - "scm" means the project's configured SCM. */
    @JsonProperty("scm")
    private String scm;

    @JsonProperty("poll")
    private Boolean poll;

    @JsonProperty("changelog")
    private Boolean changelog;

    public String getScm() { return scm; }
    public void setScm(String scm) { this.scm = scm; }

    public Boolean getPoll() { return poll; }
    public void setPoll(Boolean poll) { this.poll = poll; }

    public Boolean getChangelog() { return changelog; }
    public void setChangelog(Boolean changelog) { this.changelog = changelog; }

    /** Full $class-based config map, e.g. {$class: GitSCM, branches: [...], ...}. */
    private Map<String, Object> classConfig;
    public Map<String, Object> getClassConfig() { return classConfig; }
    public void setClassConfig(Map<String, Object> classConfig) { this.classConfig = classConfig; }

    @Override
    public void accept(StepVisitor visitor) {
        visitor.visitCheckout(this);
    }
}
