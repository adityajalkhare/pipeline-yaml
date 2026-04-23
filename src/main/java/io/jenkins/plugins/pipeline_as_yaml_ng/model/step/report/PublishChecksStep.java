package io.jenkins.plugins.pipeline_as_yaml_ng.model.step.report;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.Step;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.StepVisitor;

/**
 * {@code publishChecks:} step - publishes checks (annotations, summaries) to the SCM provider.
 *
 * <pre>
 * - publishChecks:
 *     name: "My Check"
 *     title: "Summary Title"
 *     summary: "Everything passed"
 *     status: COMPLETED
 *     conclusion: SUCCESS
 * </pre>
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class PublishChecksStep extends Step {
    @JsonProperty("name") private String name;
    @JsonProperty("title") private String title;
    @JsonProperty("summary") private String summary;
    @JsonProperty("text") private String text;
    @JsonProperty("status") private String status;
    @JsonProperty("conclusion") private String conclusion;
    @JsonProperty("detailsURL") private String detailsURL;

    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }
    public String getSummary() { return summary; }
    public void setSummary(String summary) { this.summary = summary; }
    public String getText() { return text; }
    public void setText(String text) { this.text = text; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public String getConclusion() { return conclusion; }
    public void setConclusion(String conclusion) { this.conclusion = conclusion; }
    public String getDetailsURL() { return detailsURL; }
    public void setDetailsURL(String detailsURL) { this.detailsURL = detailsURL; }

    @Override public void accept(StepVisitor visitor) { visitor.visitPublishChecks(this); }
}
