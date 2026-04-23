package io.jenkins.plugins.pipeline_as_yaml_ng.model.step.report;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.Step;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.StepVisitor;

import java.util.List;
import java.util.Map;

@JsonIgnoreProperties(ignoreUnknown = true)
public class PublishHTMLStep extends Step {
    @JsonProperty("reportDir") private String reportDir;
    @JsonProperty("reportFiles") private String reportFiles;
    @JsonProperty("reportName") private String reportName;
    @JsonProperty("reportTitles") private String reportTitles;
    @JsonProperty("keepAll") private Boolean keepAll;
    @JsonProperty("alwaysLinkToLastBuild") private Boolean alwaysLinkToLastBuild;
    @JsonProperty("allowMissing") private Boolean allowMissing;
    /** Used with the multi-target form: {@code target: [...]} */
    @JsonProperty("target") private List<Map<String, Object>> target;

    public String getReportDir() { return reportDir; }
    public void setReportDir(String reportDir) { this.reportDir = reportDir; }
    public String getReportFiles() { return reportFiles; }
    public void setReportFiles(String reportFiles) { this.reportFiles = reportFiles; }
    public String getReportName() { return reportName; }
    public void setReportName(String reportName) { this.reportName = reportName; }
    public String getReportTitles() { return reportTitles; }
    public void setReportTitles(String reportTitles) { this.reportTitles = reportTitles; }
    public Boolean getKeepAll() { return keepAll; }
    public void setKeepAll(Boolean keepAll) { this.keepAll = keepAll; }
    public Boolean getAlwaysLinkToLastBuild() { return alwaysLinkToLastBuild; }
    public void setAlwaysLinkToLastBuild(Boolean alwaysLinkToLastBuild) { this.alwaysLinkToLastBuild = alwaysLinkToLastBuild; }
    public Boolean getAllowMissing() { return allowMissing; }
    public void setAllowMissing(Boolean allowMissing) { this.allowMissing = allowMissing; }
    public List<Map<String, Object>> getTarget() { return target; }
    public void setTarget(List<Map<String, Object>> target) { this.target = target; }

    @Override public void accept(StepVisitor visitor) { visitor.visitPublishHTML(this); }
}
