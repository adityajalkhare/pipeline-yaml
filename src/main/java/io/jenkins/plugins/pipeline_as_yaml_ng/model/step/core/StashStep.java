package io.jenkins.plugins.pipeline_as_yaml_ng.model.step.core;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.Step;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.StepVisitor;

/**
 * {@code stash:} step.
 *
 * <pre>
 * - stash:
 *     name: build-artifacts
 *     includes: "target/**"
 *     excludes: "target/tmp/**"
 * </pre>
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class StashStep extends Step {

    @JsonProperty("name")
    private String name;

    @JsonProperty("includes")
    private String includes;

    @JsonProperty("excludes")
    private String excludes;

    @JsonProperty("allowEmpty")
    private boolean allowEmpty;

    @JsonProperty("useDefaultExcludes")
    private boolean useDefaultExcludes = true;

    public String getName() { return name; }
    public void setName(String name) { this.name = name; }

    public String getIncludes() { return includes; }
    public void setIncludes(String includes) { this.includes = includes; }

    public String getExcludes() { return excludes; }
    public void setExcludes(String excludes) { this.excludes = excludes; }

    public boolean isAllowEmpty() { return allowEmpty; }
    public void setAllowEmpty(boolean allowEmpty) { this.allowEmpty = allowEmpty; }

    public boolean isUseDefaultExcludes() { return useDefaultExcludes; }
    public void setUseDefaultExcludes(boolean useDefaultExcludes) { this.useDefaultExcludes = useDefaultExcludes; }

    @Override
    public void accept(StepVisitor visitor) {
        visitor.visitStash(this);
    }
}
