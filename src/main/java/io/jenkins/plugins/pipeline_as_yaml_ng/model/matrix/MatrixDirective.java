package io.jenkins.plugins.pipeline_as_yaml_ng.model.matrix;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.Stage;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.agent.Agent;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.when.WhenCondition;

import java.util.List;

/**
 * Represents the {@code matrix:} directive inside a stage.
 *
 * <pre>
 * matrix:
 *   axes:
 *     - axis:
 *         name: PLATFORM
 *         values: [linux, mac, windows]
 *     - axis:
 *         name: BROWSER
 *         values: [chrome, firefox]
 *   excludes:
 *     - exclude:
 *         - axis:
 *             name: PLATFORM
 *             values: [windows]
 *         - axis:
 *             name: BROWSER
 *             values: [firefox]
 * </pre>
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class MatrixDirective {

    @JsonProperty("axes")
    private List<AxisContainer> axes;

    @JsonProperty("excludes")
    private List<ExcludeContainer> excludes;

    @JsonProperty("when")
    private WhenCondition when;

    @JsonProperty("agent")
    private Agent agent;

    @JsonProperty("stages")
    private List<Stage> stages;

    public List<AxisContainer> getAxes() { return axes; }
    public void setAxes(List<AxisContainer> axes) { this.axes = axes; }

    public List<ExcludeContainer> getExcludes() { return excludes; }
    public void setExcludes(List<ExcludeContainer> excludes) { this.excludes = excludes; }

    public WhenCondition getWhen() { return when; }
    public void setWhen(WhenCondition when) { this.when = when; }

    public Agent getAgent() { return agent; }
    public void setAgent(Agent agent) { this.agent = agent; }

    public List<Stage> getStages() { return stages; }
    public void setStages(List<Stage> stages) { this.stages = stages; }

    // -----------------------------------------------------------------------

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class AxisContainer {
        @JsonProperty("axis")
        private Axis axis;

        public Axis getAxis() { return axis; }
        public void setAxis(Axis axis) { this.axis = axis; }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class Axis {
        @JsonProperty("name")
        private String name;

        @JsonProperty("values")
        private List<String> values;

        public String getName() { return name; }
        public void setName(String name) { this.name = name; }

        public List<String> getValues() { return values; }
        public void setValues(List<String> values) { this.values = values; }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class ExcludeContainer {
        @JsonProperty("exclude")
        private List<AxisContainer> exclude;

        public List<AxisContainer> getExclude() { return exclude; }
        public void setExclude(List<AxisContainer> exclude) { this.exclude = exclude; }
    }
}
