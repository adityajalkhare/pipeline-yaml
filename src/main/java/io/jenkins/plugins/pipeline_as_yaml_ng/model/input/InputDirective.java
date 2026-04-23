package io.jenkins.plugins.pipeline_as_yaml_ng.model.input;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.parameter.ParameterDefinition;

import java.util.List;

/**
 * Represents the {@code input:} directive on a stage.
 *
 * <pre>
 * input:
 *   message: "Deploy to production?"
 *   id: DeployToProduction
 *   ok: "Yes, deploy"
 *   submitter: alice,bob
 *   submitterParameter: APPROVER
 *   parameters:
 *     - string:
 *         name: DEPLOY_ENV
 *         defaultValue: staging
 * </pre>
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class InputDirective {

    @JsonProperty("message")
    private String message;

    @JsonProperty("id")
    private String id;

    @JsonProperty("ok")
    private String ok;

    @JsonProperty("submitter")
    private String submitter;

    @JsonProperty("submitterParameter")
    private String submitterParameter;

    @JsonProperty("parameters")
    private List<ParameterDefinition> parameters;

    public String getMessage() { return message; }
    public void setMessage(String message) { this.message = message; }

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }

    public String getOk() { return ok; }
    public void setOk(String ok) { this.ok = ok; }

    public String getSubmitter() { return submitter; }
    public void setSubmitter(String submitter) { this.submitter = submitter; }

    public String getSubmitterParameter() { return submitterParameter; }
    public void setSubmitterParameter(String submitterParameter) { this.submitterParameter = submitterParameter; }

    public List<ParameterDefinition> getParameters() { return parameters; }
    public void setParameters(List<ParameterDefinition> parameters) { this.parameters = parameters; }
}
