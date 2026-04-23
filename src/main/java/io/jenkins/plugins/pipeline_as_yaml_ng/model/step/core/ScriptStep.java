package io.jenkins.plugins.pipeline_as_yaml_ng.model.step.core;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.Step;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.StepVisitor;

/**
 * {@code script:} step - pass-through for arbitrary Groovy.
 *
 * The body is passed verbatim to the generated Groovy {@code script { ... }} block.
 * No parsing or validation of the body content is performed.
 *
 * <pre>
 * - script: |
 *     def regions = ['us-east-1', 'eu-west-1']
 *     for (r in regions) {
 *       sh "./deploy.sh ${r}"
 *     }
 * </pre>
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class ScriptStep extends Step {

    @JsonProperty("body")
    private String body;

    public String getBody() { return body; }
    public void setBody(String body) { this.body = body; }

    @Override
    public void accept(StepVisitor visitor) {
        visitor.visitScript(this);
    }
}
