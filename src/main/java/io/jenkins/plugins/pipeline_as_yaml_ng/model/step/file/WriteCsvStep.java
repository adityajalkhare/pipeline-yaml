package io.jenkins.plugins.pipeline_as_yaml_ng.model.step.file;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.Step;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.StepVisitor;

/** {@code writeCSV:} step - writes a list of maps/records to a CSV file. */
@JsonIgnoreProperties(ignoreUnknown = true)
public class WriteCsvStep extends Step {
    @JsonProperty("file") private String file;
    @JsonProperty("records") private String records;
    @JsonProperty("format") private String format;

    public String getFile() { return file; }
    public void setFile(String file) { this.file = file; }
    public String getRecords() { return records; }
    public void setRecords(String records) { this.records = records; }
    public String getFormat() { return format; }
    public void setFormat(String format) { this.format = format; }

    @Override public void accept(StepVisitor visitor) { visitor.visitWriteCsv(this); }
}
