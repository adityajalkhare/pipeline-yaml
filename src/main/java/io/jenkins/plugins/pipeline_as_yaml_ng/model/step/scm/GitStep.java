package io.jenkins.plugins.pipeline_as_yaml_ng.model.step.scm;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.Step;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.StepVisitor;

@JsonIgnoreProperties(ignoreUnknown = true)
public class GitStep extends Step {
    @JsonProperty("url") private String url;
    @JsonProperty("branch") private String branch;
    @JsonProperty("credentialsId") private String credentialsId;
    @JsonProperty("changelog") private Boolean changelog;
    @JsonProperty("poll") private Boolean poll;
    @JsonProperty("depth") private Integer depth;

    public String getUrl() { return url; }
    public void setUrl(String url) { this.url = url; }
    public String getBranch() { return branch; }
    public void setBranch(String branch) { this.branch = branch; }
    public String getCredentialsId() { return credentialsId; }
    public void setCredentialsId(String credentialsId) { this.credentialsId = credentialsId; }
    public Boolean getChangelog() { return changelog; }
    public void setChangelog(Boolean changelog) { this.changelog = changelog; }
    public Boolean getPoll() { return poll; }
    public void setPoll(Boolean poll) { this.poll = poll; }
    public Integer getDepth() { return depth; }
    public void setDepth(Integer depth) { this.depth = depth; }

    @Override public void accept(StepVisitor visitor) { visitor.visitGit(this); }
}
