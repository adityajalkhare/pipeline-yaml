package io.jenkins.plugins.pipeline_as_yaml_ng.model.step.wrapper;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.Step;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.StepDeserializer;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.StepVisitor;

import java.util.List;

/**
 * {@code configFileProvider:} step - provides managed config files to nested steps.
 *
 * <pre>
 * - configFileProvider:
 *     managedFiles:
 *       - fileId: maven-settings
 *         targetLocation: settings.xml
 *         variable: MAVEN_SETTINGS
 *     steps:
 *       - sh: mvn -s $MAVEN_SETTINGS clean package
 * </pre>
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class ConfigFileProviderStep extends Step {
    @JsonProperty("managedFiles") private List<ConfigFile> managedFiles;
    @JsonProperty("steps")
    @JsonDeserialize(contentUsing = StepDeserializer.class)
    private List<Step> steps;

    public List<ConfigFile> getManagedFiles() { return managedFiles; }
    public void setManagedFiles(List<ConfigFile> managedFiles) { this.managedFiles = managedFiles; }
    public List<Step> getSteps() { return steps; }
    public void setSteps(List<Step> steps) { this.steps = steps; }

    @Override public void accept(StepVisitor visitor) { visitor.visitConfigFileProvider(this); }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class ConfigFile {
        @JsonProperty("fileId") private String fileId;
        @JsonProperty("targetLocation") private String targetLocation;
        @JsonProperty("variable") private String variable;
        @JsonProperty("replaceTokens") private Boolean replaceTokens;

        public String getFileId() { return fileId; }
        public void setFileId(String fileId) { this.fileId = fileId; }
        public String getTargetLocation() { return targetLocation; }
        public void setTargetLocation(String targetLocation) { this.targetLocation = targetLocation; }
        public String getVariable() { return variable; }
        public void setVariable(String variable) { this.variable = variable; }
        public Boolean getReplaceTokens() { return replaceTokens; }
        public void setReplaceTokens(Boolean replaceTokens) { this.replaceTokens = replaceTokens; }
    }
}
