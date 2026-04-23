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
    @JsonProperty("archive") private boolean archive;
    @JsonProperty("compress") private boolean compress;
    @JsonProperty("overwrite") private boolean overwrite;
    @JsonProperty("excludes") private String excludes;

    public String getFile() { return file; }
    public void setFile(String file) { this.file = file; }
    public String getGlob() { return glob; }
    public void setGlob(String glob) { this.glob = glob; }
    public String getDir() { return dir; }
    public void setDir(String dir) { this.dir = dir; }
    public boolean isArchive() { return archive; }
    public void setArchive(boolean archive) { this.archive = archive; }
    public boolean isCompress() { return compress; }
    public void setCompress(boolean compress) { this.compress = compress; }
    public boolean isOverwrite() { return overwrite; }
    public void setOverwrite(boolean overwrite) { this.overwrite = overwrite; }
    public String getExcludes() { return excludes; }
    public void setExcludes(String excludes) { this.excludes = excludes; }

    @Override public void accept(StepVisitor visitor) { visitor.visitTar(this); }
}
