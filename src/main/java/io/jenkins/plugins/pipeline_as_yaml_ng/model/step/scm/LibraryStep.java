package io.jenkins.plugins.pipeline_as_yaml_ng.model.step.scm;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.Step;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.StepVisitor;

/**
 * {@code library:} step - dynamically loads a shared library at runtime.
 *
 * <pre>
 * - library:
 *     identifier: mylib@main
 *     retriever: modernSCM
 * </pre>
 *
 * Generates:
 * <pre>
 * library identifier: 'mylib@main', retriever: modernSCM(...)
 * </pre>
 *
 * The {@code identifier} field follows the {@code name@version} convention.
 * {@code retriever} is optional (omitted when using the global library config).
 */
public class LibraryStep extends Step {

    @JsonProperty("identifier")
    private String identifier;

    /** Optional: retriever expression emitted verbatim (e.g. {@code modernSCM([$class: 'GitSCMSource', ...])}). */
    @JsonProperty("retriever")
    private String retriever;

    public String getIdentifier() { return identifier; }
    public void setIdentifier(String identifier) { this.identifier = identifier; }

    public String getRetriever() { return retriever; }
    public void setRetriever(String retriever) { this.retriever = retriever; }

    @Override
    public void accept(StepVisitor visitor) {
        visitor.visitLibrary(this);
    }
}
