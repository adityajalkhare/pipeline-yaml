package io.jenkins.plugins.pipeline_as_yaml_ng.model.step.file;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.Step;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.StepVisitor;

/**
 * {@code readCSV:} step - reads a CSV file and returns a list of maps.
 *
 * <pre>
 * - readCSV:
 *     file: data.csv
 *     format: DEFAULT
 *     as: ROWS
 * </pre>
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class ReadCsvStep extends Step {
    @JsonProperty("file") private String file;
    @JsonProperty("text") private String text;
    @JsonProperty("format") private String format;
    @JsonProperty("separator") private String separator;

    public String getFile() { return file; }
    public void setFile(String file) { this.file = file; }
    public String getText() { return text; }
    public void setText(String text) { this.text = text; }
    public String getFormat() { return format; }
    public void setFormat(String format) { this.format = format; }
    public String getSeparator() { return separator; }
    public void setSeparator(String separator) { this.separator = separator; }

    @Override public void accept(StepVisitor visitor) { visitor.visitReadCsv(this); }
}
