package io.jenkins.plugins.pipeline_as_yaml_ng.model.step.util;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.Step;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.StepVisitor;

@JsonIgnoreProperties(ignoreUnknown = true)
public class FingerprintStep extends Step {
    @JsonProperty("filesToFingerprint") private String filesToFingerprint;
    @JsonProperty("excludes") private String excludes;

    public String getFilesToFingerprint() { return filesToFingerprint; }
    public void setFilesToFingerprint(String filesToFingerprint) { this.filesToFingerprint = filesToFingerprint; }
    public String getExcludes() { return excludes; }
    public void setExcludes(String excludes) { this.excludes = excludes; }

    @Override public void accept(StepVisitor visitor) { visitor.visitFingerprint(this); }
}
