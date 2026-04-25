package io.jenkins.plugins.pipeline_as_yaml_ng.model.step.file;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.Step;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.StepVisitor;

/** {@code tar:} step - creates a tar archive. */
@JsonIgnoreProperties(ignoreUnknown = true)
public class TarStep extends Step {
    @JsonProperty("file") private String file;
    @JsonProperty("glob") private String glob;
    @JsonProperty("dir") private String dir;
    @JsonProperty("archive") private Boolean archive;
    @JsonProperty("compress") private Boolean compress;
    @JsonProperty("overwrite") private Boolean overwrite;
    @JsonProperty("excludes") private String excludes;

    public String getFile() { return file; }
    public void setFile(String file) { this.file = file; }
    public String getGlob() { return glob; }
    public void setGlob(String glob) { this.glob = glob; }
    public String getDir() { return dir; }
    public void setDir(String dir) { this.dir = dir; }
    public Boolean getArchive() { return archive; }
    public void setArchive(Boolean archive) { this.archive = archive; }
    public Boolean getCompress() { return compress; }
    public void setCompress(Boolean compress) { this.compress = compress; }
    public Boolean getOverwrite() { return overwrite; }
    public void setOverwrite(Boolean overwrite) { this.overwrite = overwrite; }
    public String getExcludes() { return excludes; }
    public void setExcludes(String excludes) { this.excludes = excludes; }

    @Override public void accept(StepVisitor visitor) { visitor.visitTar(this); }
}
