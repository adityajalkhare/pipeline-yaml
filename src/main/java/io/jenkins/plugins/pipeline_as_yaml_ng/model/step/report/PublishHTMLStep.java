package io.jenkins.plugins.pipeline_as_yaml_ng.model.step.report;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.Step;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.StepVisitor;

import java.util.Map;

/**
 * Mirrors the {@code publishHTML(target: [...])} Jenkins step API exactly.
 * The HTML Publisher plugin's Snippet Generator emits a single Groovy map literal
 * for {@code target}, which the Declarative engine binds to a single
 * {@code HtmlPublisherTarget} via {@code @DataBoundConstructor}/{@code @DataBoundSetter}.
 * The YAML shape mirrors that: {@code target} is a map, not a list.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class PublishHTMLStep extends Step {
    @JsonProperty("target") private Map<String, Object> target;

    public Map<String, Object> getTarget() { return target; }
    public void setTarget(Map<String, Object> target) { this.target = target; }

    @Override public void accept(StepVisitor visitor) { visitor.visitPublishHTML(this); }
}
