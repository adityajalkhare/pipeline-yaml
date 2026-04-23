package io.jenkins.plugins.pipeline_as_yaml_ng.model.step.file;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.Step;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.StepVisitor;

/**
 * {@code findFiles:} step - finds files matching a glob pattern.
 *
 * <pre>
 * - findFiles:
 *     glob: "**&#47;*.xml"
 *     excludes: "target/**"
 *     as: XML_FILES
 * </pre>
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class FindFilesStep extends Step {
    @JsonProperty("glob") private String glob;
    @JsonProperty("excludes") private String excludes;

    public String getGlob() { return glob; }
    public void setGlob(String glob) { this.glob = glob; }
    public String getExcludes() { return excludes; }
    public void setExcludes(String excludes) { this.excludes = excludes; }

    @Override public void accept(StepVisitor visitor) { visitor.visitFindFiles(this); }
}
