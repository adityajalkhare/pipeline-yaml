package io.jenkins.plugins.pipeline_as_yaml_ng.model.step.core;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.Step;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.StepVisitor;

/**
 * {@code junit:} step.
 *
 * <pre>
 * - junit:
 *     testResults: "surefire-reports/*.xml"
 *     allowEmptyResults: true
 *     checksName: "Unit Tests"
 * </pre>
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class JunitStep extends Step {

    @JsonProperty("testResults")
    private String testResults;

    @JsonProperty("allowEmptyResults")
    private Boolean allowEmptyResults;

    @JsonProperty("checksName")
    private String checksName;

    @JsonProperty("keepLongStdio")
    private Boolean keepLongStdio;

    @JsonProperty("skipPublishingChecks")
    private Boolean skipPublishingChecks;

    public String getTestResults() { return testResults; }
    public void setTestResults(String testResults) { this.testResults = testResults; }

    public Boolean getAllowEmptyResults() { return allowEmptyResults; }
    public void setAllowEmptyResults(Boolean allowEmptyResults) { this.allowEmptyResults = allowEmptyResults; }

    public String getChecksName() { return checksName; }
    public void setChecksName(String checksName) { this.checksName = checksName; }

    public Boolean getKeepLongStdio() { return keepLongStdio; }
    public void setKeepLongStdio(Boolean keepLongStdio) { this.keepLongStdio = keepLongStdio; }

    public Boolean getSkipPublishingChecks() { return skipPublishingChecks; }
    public void setSkipPublishingChecks(Boolean skipPublishingChecks) { this.skipPublishingChecks = skipPublishingChecks; }

    @Override
    public void accept(StepVisitor visitor) {
        visitor.visitJunit(this);
    }
}
