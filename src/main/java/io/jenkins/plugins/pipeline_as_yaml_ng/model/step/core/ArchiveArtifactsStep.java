package io.jenkins.plugins.pipeline_as_yaml_ng.model.step.core;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.Step;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.StepVisitor;

/**
 * {@code archiveArtifacts:} step.
 *
 * <pre>
 * - archiveArtifacts:
 *     artifacts: "target/*.jar"
 *     fingerprint: true
 *     allowEmptyArchive: true
 * </pre>
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class ArchiveArtifactsStep extends Step {

    @JsonProperty("artifacts")
    private String artifacts;

    @JsonProperty("excludes")
    private String excludes;

    @JsonProperty("fingerprint")
    private Boolean fingerprint;

    @JsonProperty("allowEmptyArchive")
    private Boolean allowEmptyArchive;

    @JsonProperty("onlyIfSuccessful")
    private Boolean onlyIfSuccessful;

    @JsonProperty("caseSensitive")
    private Boolean caseSensitive;

    public String getArtifacts() { return artifacts; }
    public void setArtifacts(String artifacts) { this.artifacts = artifacts; }

    public String getExcludes() { return excludes; }
    public void setExcludes(String excludes) { this.excludes = excludes; }

    public Boolean getFingerprint() { return fingerprint; }
    public void setFingerprint(Boolean fingerprint) { this.fingerprint = fingerprint; }

    public Boolean getAllowEmptyArchive() { return allowEmptyArchive; }
    public void setAllowEmptyArchive(Boolean allowEmptyArchive) { this.allowEmptyArchive = allowEmptyArchive; }

    public Boolean getOnlyIfSuccessful() { return onlyIfSuccessful; }
    public void setOnlyIfSuccessful(Boolean onlyIfSuccessful) { this.onlyIfSuccessful = onlyIfSuccessful; }

    public Boolean getCaseSensitive() { return caseSensitive; }
    public void setCaseSensitive(Boolean caseSensitive) { this.caseSensitive = caseSensitive; }

    @Override
    public void accept(StepVisitor visitor) {
        visitor.visitArchiveArtifacts(this);
    }
}
