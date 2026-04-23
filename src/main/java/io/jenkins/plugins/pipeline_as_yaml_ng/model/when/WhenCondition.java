package io.jenkins.plugins.pipeline_as_yaml_ng.model.when;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

/**
 * Represents the {@code when:} directive on a stage.
 *
 * Supports all 14 built-in Jenkins Declarative Pipeline when conditions.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class WhenCondition {

    // --- Simple string conditions ---
    @JsonProperty("branch")
    private String branch;

    @JsonProperty("tag")
    private String tag;

    @JsonProperty("expression")
    private String expression;

    @JsonProperty("changelog")
    private String changelog;

    @JsonProperty("changeset")
    private String changeset;

    // --- Parameterless boolean conditions ---
    @JsonProperty("buildingTag")
    private Boolean buildingTag;

    @JsonProperty("isRestartedRun")
    private Boolean isRestartedRun;

    // --- Structured conditions ---
    @JsonProperty("environment")
    private EnvironmentWhen environment;

    @JsonProperty("equals")
    private EqualsWhen equals;

    @JsonProperty("triggeredBy")
    private String triggeredBy;

    @JsonProperty("changeRequest")
    private String changeRequest;

    // --- Composite conditions ---
    @JsonProperty("allOf")
    private List<WhenCondition> allOf;

    @JsonProperty("anyOf")
    private List<WhenCondition> anyOf;

    @JsonProperty("not")
    private WhenCondition not;

    // --- Behaviour modifiers ---
    @JsonProperty("beforeAgent")
    private Boolean beforeAgent;

    @JsonProperty("beforeInput")
    private Boolean beforeInput;

    // --- Getters / setters ---

    public String getBranch() { return branch; }
    public void setBranch(String branch) { this.branch = branch; }

    public String getTag() { return tag; }
    public void setTag(String tag) { this.tag = tag; }

    public String getExpression() { return expression; }
    public void setExpression(String expression) { this.expression = expression; }

    public String getChangelog() { return changelog; }
    public void setChangelog(String changelog) { this.changelog = changelog; }

    public String getChangeset() { return changeset; }
    public void setChangeset(String changeset) { this.changeset = changeset; }

    public Boolean getBuildingTag() { return buildingTag; }
    public void setBuildingTag(Boolean buildingTag) { this.buildingTag = buildingTag; }

    public Boolean getIsRestartedRun() { return isRestartedRun; }
    public void setIsRestartedRun(Boolean isRestartedRun) { this.isRestartedRun = isRestartedRun; }

    public EnvironmentWhen getEnvironment() { return environment; }
    public void setEnvironment(EnvironmentWhen environment) { this.environment = environment; }

    public EqualsWhen getEquals() { return equals; }
    public void setEquals(EqualsWhen equals) { this.equals = equals; }

    public String getTriggeredBy() { return triggeredBy; }
    public void setTriggeredBy(String triggeredBy) { this.triggeredBy = triggeredBy; }

    public String getChangeRequest() { return changeRequest; }
    public void setChangeRequest(String changeRequest) { this.changeRequest = changeRequest; }

    public List<WhenCondition> getAllOf() { return allOf; }
    public void setAllOf(List<WhenCondition> allOf) { this.allOf = allOf; }

    public List<WhenCondition> getAnyOf() { return anyOf; }
    public void setAnyOf(List<WhenCondition> anyOf) { this.anyOf = anyOf; }

    public WhenCondition getNot() { return not; }
    public void setNot(WhenCondition not) { this.not = not; }

    public Boolean getBeforeAgent() { return beforeAgent; }
    public void setBeforeAgent(Boolean beforeAgent) { this.beforeAgent = beforeAgent; }

    public Boolean getBeforeInput() { return beforeInput; }
    public void setBeforeInput(Boolean beforeInput) { this.beforeInput = beforeInput; }

    // --- Inner types ---

    public static class EnvironmentWhen {
        @JsonProperty("name")
        private String name;
        @JsonProperty("value")
        private String value;

        public String getName() { return name; }
        public void setName(String name) { this.name = name; }
        public String getValue() { return value; }
        public void setValue(String value) { this.value = value; }
    }

    /**
     * {@code equals:} condition - checks if an actual value equals an expected value.
     * <pre>
     * when:
     *   equals:
     *     actual: "${env.BRANCH_NAME}"
     *     expected: main
     * </pre>
     */
    public static class EqualsWhen {
        @JsonProperty("actual")
        private String actual;
        @JsonProperty("expected")
        private String expected;

        public String getActual() { return actual; }
        public void setActual(String actual) { this.actual = actual; }
        public String getExpected() { return expected; }
        public void setExpected(String expected) { this.expected = expected; }
    }
}

