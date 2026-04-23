package io.jenkins.plugins.pipeline_as_yaml_ng.model.step.file;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.Step;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.StepVisitor;

@JsonIgnoreProperties(ignoreUnknown = true)
public class WriteYamlStep extends Step {
    @JsonProperty("file") private String file;
    @JsonProperty("data") private Object data;
    @JsonProperty("charset") private String charset;
    @JsonProperty("overwrite") private Boolean overwrite;

    public String getFile() { return file; }
    public void setFile(String file) { this.file = file; }
    public Object getData() { return data; }
    public void setData(Object data) { this.data = data; }
    public String getCharset() { return charset; }
    public void setCharset(String charset) { this.charset = charset; }
    public Boolean getOverwrite() { return overwrite; }
    public void setOverwrite(Boolean overwrite) { this.overwrite = overwrite; }

    @Override public void accept(StepVisitor visitor) { visitor.visitWriteYaml(this); }
}
