package io.jenkins.plugins.pipeline_as_yaml_ng.model.step.core;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.Step;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.StepVisitor;

import java.util.List;
import java.util.Map;

@JsonIgnoreProperties(ignoreUnknown = true)
public class CleanWsStep extends Step {
    @JsonProperty("deleteDirs") private Boolean deleteDirs;
    @JsonProperty("notFailBuild") private Boolean notFailBuild;
    @JsonProperty("patterns") private List<Map<String, String>> patterns;

    public Boolean getDeleteDirs() { return deleteDirs; }
    public void setDeleteDirs(Boolean deleteDirs) { this.deleteDirs = deleteDirs; }
    public Boolean getNotFailBuild() { return notFailBuild; }
    public void setNotFailBuild(Boolean notFailBuild) { this.notFailBuild = notFailBuild; }
    public List<Map<String, String>> getPatterns() { return patterns; }
    public void setPatterns(List<Map<String, String>> patterns) { this.patterns = patterns; }

    @Override public void accept(StepVisitor visitor) { visitor.visitCleanWs(this); }
}
