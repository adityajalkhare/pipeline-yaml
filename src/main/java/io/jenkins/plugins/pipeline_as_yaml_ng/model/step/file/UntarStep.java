package io.jenkins.plugins.pipeline_as_yaml_ng.model.step.file;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.Step;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.StepVisitor;

/** {@code untar:} step - extracts a tar archive. */
@JsonIgnoreProperties(ignoreUnknown = true)
public class UntarStep extends Step {
    @JsonProperty("file") private String file;
    @JsonProperty("dir") private String dir;
    @JsonProperty("glob") private String glob;
    @JsonProperty("read") private Boolean read;
    @JsonProperty("quiet") private Boolean quiet;

    public String getFile() { return file; }
    public void setFile(String file) { this.file = file; }
    public String getDir() { return dir; }
    public void setDir(String dir) { this.dir = dir; }
    public String getGlob() { return glob; }
    public void setGlob(String glob) { this.glob = glob; }
    public Boolean getRead() { return read; }
    public void setRead(Boolean read) { this.read = read; }
    public Boolean getQuiet() { return quiet; }
    public void setQuiet(Boolean quiet) { this.quiet = quiet; }

    @Override public void accept(StepVisitor visitor) { visitor.visitUntar(this); }
}
