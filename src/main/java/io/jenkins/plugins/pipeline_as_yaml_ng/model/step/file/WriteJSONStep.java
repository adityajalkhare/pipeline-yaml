package io.jenkins.plugins.pipeline_as_yaml_ng.model.step.file;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.Step;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.StepVisitor;

@JsonIgnoreProperties(ignoreUnknown = true)
public class WriteJSONStep extends Step {
    @JsonProperty("file") private String file;
    @JsonProperty("json") private String json;
    @JsonProperty("pretty") private Integer pretty;

    public String getFile() { return file; }
    public void setFile(String file) { this.file = file; }
    public String getJson() { return json; }
    public void setJson(String json) { this.json = json; }
    public Integer getPretty() { return pretty; }
    public void setPretty(Integer pretty) { this.pretty = pretty; }

    @Override public void accept(StepVisitor visitor) { visitor.visitWriteJSON(this); }
}
