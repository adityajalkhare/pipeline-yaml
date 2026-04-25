package io.jenkins.plugins.pipeline_as_yaml_ng.model.step.file;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.Step;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.StepVisitor;

/**
 * {@code zip:} step - creates a zip archive.
 *
 * <pre>
 * - zip:
 *     zipFile: target/build.zip
 *     glob: "target/**"
 *     archive: true
 * </pre>
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class ZipStep extends Step {
    @JsonProperty("zipFile") private String zipFile;
    @JsonProperty("glob") private String glob;
    @JsonProperty("archive") private Boolean archive;
    @JsonProperty("dir") private String dir;
    @JsonProperty("overwrite") private Boolean overwrite;

    public String getZipFile() { return zipFile; }
    public void setZipFile(String zipFile) { this.zipFile = zipFile; }
    public String getGlob() { return glob; }
    public void setGlob(String glob) { this.glob = glob; }
    public Boolean getArchive() { return archive; }
    public void setArchive(Boolean archive) { this.archive = archive; }
    public String getDir() { return dir; }
    public void setDir(String dir) { this.dir = dir; }
    public Boolean getOverwrite() { return overwrite; }
    public void setOverwrite(Boolean overwrite) { this.overwrite = overwrite; }

    @Override public void accept(StepVisitor visitor) { visitor.visitZip(this); }
}
