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
    private boolean fingerprint;

    @JsonProperty("allowEmptyArchive")
    private boolean allowEmptyArchive;

    @JsonProperty("onlyIfSuccessful")
    private boolean onlyIfSuccessful;

    @JsonProperty("caseSensitive")
    private boolean caseSensitive = true;

    public String getArtifacts() { return artifacts; }
    public void setArtifacts(String artifacts) { this.artifacts = artifacts; }

    public String getExcludes() { return excludes; }
    public void setExcludes(String excludes) { this.excludes = excludes; }

    public boolean isFingerprint() { return fingerprint; }
    public void setFingerprint(boolean fingerprint) { this.fingerprint = fingerprint; }

    public boolean isAllowEmptyArchive() { return allowEmptyArchive; }
    public void setAllowEmptyArchive(boolean allowEmptyArchive) { this.allowEmptyArchive = allowEmptyArchive; }

    public boolean isOnlyIfSuccessful() { return onlyIfSuccessful; }
    public void setOnlyIfSuccessful(boolean onlyIfSuccessful) { this.onlyIfSuccessful = onlyIfSuccessful; }

    public boolean isCaseSensitive() { return caseSensitive; }
    public void setCaseSensitive(boolean caseSensitive) { this.caseSensitive = caseSensitive; }

    @Override
    public void accept(StepVisitor visitor) {
        visitor.visitArchiveArtifacts(this);
    }
}
