package io.jenkins.plugins.pipeline_as_yaml_ng.model.step.file;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.Step;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.StepVisitor;

/**
 * {@code unzip:} step - extracts a zip archive (optionally into a directory, or reads it as a map).
 *
 * <pre>
 * - unzip:
 *     zipFile: archive.zip
 *     dir: extracted/
 * </pre>
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class UnzipStep extends Step {
    @JsonProperty("zipFile") private String zipFile;
    @JsonProperty("dir") private String dir;
    @JsonProperty("glob") private String glob;
    @JsonProperty("read") private Boolean read;
    @JsonProperty("quiet") private Boolean quiet;
    @JsonProperty("charset") private String charset;

    public String getZipFile() { return zipFile; }
    public void setZipFile(String zipFile) { this.zipFile = zipFile; }
    public String getDir() { return dir; }
    public void setDir(String dir) { this.dir = dir; }
    public String getGlob() { return glob; }
    public void setGlob(String glob) { this.glob = glob; }
    public Boolean getRead() { return read; }
    public void setRead(Boolean read) { this.read = read; }
    public Boolean getQuiet() { return quiet; }
    public void setQuiet(Boolean quiet) { this.quiet = quiet; }
    public String getCharset() { return charset; }
    public void setCharset(String charset) { this.charset = charset; }

    @Override public void accept(StepVisitor visitor) { visitor.visitUnzip(this); }
}
