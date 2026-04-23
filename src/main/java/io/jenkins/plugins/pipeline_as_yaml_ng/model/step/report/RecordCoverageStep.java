package io.jenkins.plugins.pipeline_as_yaml_ng.model.step.report;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.Step;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.StepVisitor;

import java.util.List;
import java.util.Map;

/**
 * {@code recordCoverage:} step - records code coverage results.
 *
 * <pre>
 * - recordCoverage:
 *     tools:
 *       - parser: JACOCO
 *         pattern: "target/jacoco.xml"
 *     qualityGates:
 *       - threshold: 80
 *         metric: LINE
 *         baseline: PROJECT
 *         criticality: UNSTABLE
 * </pre>
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class RecordCoverageStep extends Step {
    @JsonProperty("tools") private List<Map<String, Object>> tools;
    @JsonProperty("qualityGates") private List<Map<String, Object>> qualityGates;
    @JsonProperty("sourceCodeRetention") private String sourceCodeRetention;
    @JsonProperty("sourceDirectories") private List<Map<String, Object>> sourceDirectories;
    @JsonProperty("skipPublishingChecks") private Boolean skipPublishingChecks;
    @JsonProperty("checksName") private String checksName;

    public List<Map<String, Object>> getTools() { return tools; }
    public void setTools(List<Map<String, Object>> tools) { this.tools = tools; }
    public List<Map<String, Object>> getQualityGates() { return qualityGates; }
    public void setQualityGates(List<Map<String, Object>> qualityGates) { this.qualityGates = qualityGates; }
    public String getSourceCodeRetention() { return sourceCodeRetention; }
    public void setSourceCodeRetention(String sourceCodeRetention) { this.sourceCodeRetention = sourceCodeRetention; }
    public List<Map<String, Object>> getSourceDirectories() { return sourceDirectories; }
    public void setSourceDirectories(List<Map<String, Object>> sourceDirectories) { this.sourceDirectories = sourceDirectories; }
    public Boolean getSkipPublishingChecks() { return skipPublishingChecks; }
    public void setSkipPublishingChecks(Boolean skipPublishingChecks) { this.skipPublishingChecks = skipPublishingChecks; }
    public String getChecksName() { return checksName; }
    public void setChecksName(String checksName) { this.checksName = checksName; }

    @Override public void accept(StepVisitor visitor) { visitor.visitRecordCoverage(this); }
}
