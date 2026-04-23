package io.jenkins.plugins.pipeline_as_yaml_ng.model.step.wrapper;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.Step;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.StepDeserializer;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.StepVisitor;

import java.util.List;

/**
 * {@code ansiColor:} step - wraps steps with ANSI color output interpretation.
 *
 * <pre>
 * - ansiColor:
 *     colorMapName: xterm
 *     steps:
 *       - sh: ./colorful-script.sh
 * </pre>
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class AnsiColorStep extends Step {
    @JsonProperty("colorMapName") private String colorMapName;
    @JsonProperty("steps")
    @JsonDeserialize(contentUsing = StepDeserializer.class)
    private List<Step> steps;

    public String getColorMapName() { return colorMapName; }
    public void setColorMapName(String colorMapName) { this.colorMapName = colorMapName; }
    public List<Step> getSteps() { return steps; }
    public void setSteps(List<Step> steps) { this.steps = steps; }

    @Override public void accept(StepVisitor visitor) { visitor.visitAnsiColor(this); }
}
