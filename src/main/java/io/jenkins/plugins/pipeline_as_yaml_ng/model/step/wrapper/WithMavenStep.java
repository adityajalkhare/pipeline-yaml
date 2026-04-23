package io.jenkins.plugins.pipeline_as_yaml_ng.model.step.wrapper;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.Step;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.StepDeserializer;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.StepVisitor;

import java.util.List;

/**
 * {@code withMaven:} step - runs steps with Maven configured via the Maven Integration plugin.
 *
 * <pre>
 * - withMaven:
 *     maven: maven-3.9
 *     jdk: jdk-21
 *     mavenSettingsConfig: my-settings
 *     options:
 *       - artifactsPublisher: { disabled: true }
 *     steps:
 *       - sh: mvn clean package
 * </pre>
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class WithMavenStep extends Step {
    @JsonProperty("maven") private String maven;
    @JsonProperty("jdk") private String jdk;
    @JsonProperty("mavenSettingsConfig") private String mavenSettingsConfig;
    @JsonProperty("globalMavenSettingsConfig") private String globalMavenSettingsConfig;
    @JsonProperty("publisherStrategy") private String publisherStrategy;
    @JsonProperty("mavenLocalRepo") private String mavenLocalRepo;
    @JsonProperty("options") private List<java.util.Map<String, Object>> options;
    @JsonProperty("steps")
    @JsonDeserialize(contentUsing = StepDeserializer.class)
    private List<Step> steps;

    public String getMaven() { return maven; }
    public void setMaven(String maven) { this.maven = maven; }
    public String getJdk() { return jdk; }
    public void setJdk(String jdk) { this.jdk = jdk; }
    public String getMavenSettingsConfig() { return mavenSettingsConfig; }
    public void setMavenSettingsConfig(String mavenSettingsConfig) { this.mavenSettingsConfig = mavenSettingsConfig; }
    public String getGlobalMavenSettingsConfig() { return globalMavenSettingsConfig; }
    public void setGlobalMavenSettingsConfig(String globalMavenSettingsConfig) { this.globalMavenSettingsConfig = globalMavenSettingsConfig; }
    public String getPublisherStrategy() { return publisherStrategy; }
    public void setPublisherStrategy(String publisherStrategy) { this.publisherStrategy = publisherStrategy; }
    public String getMavenLocalRepo() { return mavenLocalRepo; }
    public void setMavenLocalRepo(String mavenLocalRepo) { this.mavenLocalRepo = mavenLocalRepo; }
    public List<java.util.Map<String, Object>> getOptions() { return options; }
    public void setOptions(List<java.util.Map<String, Object>> options) { this.options = options; }
    public List<Step> getSteps() { return steps; }
    public void setSteps(List<Step> steps) { this.steps = steps; }

    @Override public void accept(StepVisitor visitor) { visitor.visitWithMaven(this); }
}
