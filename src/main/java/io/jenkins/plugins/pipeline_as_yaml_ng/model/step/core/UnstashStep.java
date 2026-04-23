package io.jenkins.plugins.pipeline_as_yaml_ng.model.step.core;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.Step;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.StepVisitor;

/**
 * {@code unstash:} step.
 *
 * <pre>
 * - unstash: build-artifacts
 * # or
 * - unstash:
 *     name: build-artifacts
 * </pre>
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class UnstashStep extends Step {

    @JsonProperty("name")
    private String name;

    public String getName() { return name; }
    public void setName(String name) { this.name = name; }

    @Override
    public void accept(StepVisitor visitor) {
        visitor.visitUnstash(this);
    }
}
