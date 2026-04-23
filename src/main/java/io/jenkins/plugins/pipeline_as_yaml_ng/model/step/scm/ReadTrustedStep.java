package io.jenkins.plugins.pipeline_as_yaml_ng.model.step.scm;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.Step;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.StepVisitor;

/**
 * {@code readTrusted:} step - reads a file from the SCM checkout with trust verification.
 *
 * <pre>
 * - readTrusted:
 *     path: Jenkinsfile
 *     encoding: UTF-8
 *     as: PIPELINE_TEXT
 * </pre>
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class ReadTrustedStep extends Step {
    @JsonProperty("path") private String path;
    @JsonProperty("encoding") private String encoding;

    public String getPath() { return path; }
    public void setPath(String path) { this.path = path; }
    public String getEncoding() { return encoding; }
    public void setEncoding(String encoding) { this.encoding = encoding; }

    @Override public void accept(StepVisitor visitor) { visitor.visitReadTrusted(this); }
}
