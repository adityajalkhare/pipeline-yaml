package io.jenkins.plugins.pipeline_as_yaml_ng.model.matrix;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;
import java.util.Map;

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
    private Map<String, Object> when;

    @JsonProperty("agent")
    private Map<String, Object> agent;

    @JsonProperty("stages")
    private List<Map<String, Object>> stages;

    public List<AxisContainer> getAxes() { return axes; }
    public void setAxes(List<AxisContainer> axes) { this.axes = axes; }

    public List<ExcludeContainer> getExcludes() { return excludes; }
    public void setExcludes(List<ExcludeContainer> excludes) { this.excludes = excludes; }

    public Map<String, Object> getWhen() { return when; }
    public void setWhen(Map<String, Object> when) { this.when = when; }

    public Map<String, Object> getAgent() { return agent; }
    public void setAgent(Map<String, Object> agent) { this.agent = agent; }

    public List<Map<String, Object>> getStages() { return stages; }
    public void setStages(List<Map<String, Object>> stages) { this.stages = stages; }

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
