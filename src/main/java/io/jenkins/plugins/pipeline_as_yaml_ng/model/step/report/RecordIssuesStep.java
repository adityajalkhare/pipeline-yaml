package io.jenkins.plugins.pipeline_as_yaml_ng.model.step.report;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.Step;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.StepVisitor;

import java.util.List;

/**
 * Invokes the Warnings NG plugin {@code recordIssues} step.
 *
 * <pre>
 * - recordIssues:
 *     tools:
 *       - checkStyle:
 *           pattern: "**\/checkstyle-result.xml"
 *     qualityGates:
 *       - threshold: 10
 *         type: TOTAL
 *         unstable: true
 * </pre>
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class RecordIssuesStep extends Step {
    @JsonProperty("tools") private List<java.util.Map<String, Object>> tools;
    @JsonProperty("qualityGates") private List<java.util.Map<String, Object>> qualityGates;
    @JsonProperty("sourceCodeEncoding") private String sourceCodeEncoding;
    @JsonProperty("aggregatingResults") private Boolean aggregatingResults;
    @JsonProperty("enabledForFailure") private Boolean enabledForFailure;
    @JsonProperty("ignoreQualityGate") private Boolean ignoreQualityGate;
    @JsonProperty("ignoreFailedBuilds") private Boolean ignoreFailedBuilds;

    public List<java.util.Map<String, Object>> getTools() { return tools; }
    public void setTools(List<java.util.Map<String, Object>> tools) { this.tools = tools; }
    public List<java.util.Map<String, Object>> getQualityGates() { return qualityGates; }
    public void setQualityGates(List<java.util.Map<String, Object>> qualityGates) { this.qualityGates = qualityGates; }
    public String getSourceCodeEncoding() { return sourceCodeEncoding; }
    public void setSourceCodeEncoding(String sourceCodeEncoding) { this.sourceCodeEncoding = sourceCodeEncoding; }
    public Boolean getAggregatingResults() { return aggregatingResults; }
    public void setAggregatingResults(Boolean aggregatingResults) { this.aggregatingResults = aggregatingResults; }
    public Boolean getEnabledForFailure() { return enabledForFailure; }
    public void setEnabledForFailure(Boolean enabledForFailure) { this.enabledForFailure = enabledForFailure; }
    public Boolean getIgnoreQualityGate() { return ignoreQualityGate; }
    public void setIgnoreQualityGate(Boolean ignoreQualityGate) { this.ignoreQualityGate = ignoreQualityGate; }
    public Boolean getIgnoreFailedBuilds() { return ignoreFailedBuilds; }
    public void setIgnoreFailedBuilds(Boolean ignoreFailedBuilds) { this.ignoreFailedBuilds = ignoreFailedBuilds; }

    @Override public void accept(StepVisitor visitor) { visitor.visitRecordIssues(this); }
}
