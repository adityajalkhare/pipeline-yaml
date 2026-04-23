package io.jenkins.plugins.pipeline_as_yaml_ng.model.step.build;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.Step;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.step.StepVisitor;

import java.util.List;
import java.util.Map;

@JsonIgnoreProperties(ignoreUnknown = true)
public class BuildStep extends Step {
    @JsonProperty("job") private String job;
    @JsonProperty("parameters") private List<Map<String, Object>> parameters;
    @JsonProperty("wait") private Boolean wait;
    @JsonProperty("propagate") private Boolean propagate;
    @JsonProperty("quietPeriod") private Integer quietPeriod;

    public String getJob() { return job; }
    public void setJob(String job) { this.job = job; }
    public List<Map<String, Object>> getParameters() { return parameters; }
    public void setParameters(List<Map<String, Object>> parameters) { this.parameters = parameters; }
    public Boolean getWait() { return wait; }
    public void setWait(Boolean wait) { this.wait = wait; }
    public Boolean getPropagate() { return propagate; }
    public void setPropagate(Boolean propagate) { this.propagate = propagate; }
    public Integer getQuietPeriod() { return quietPeriod; }
    public void setQuietPeriod(Integer quietPeriod) { this.quietPeriod = quietPeriod; }

    @Override public void accept(StepVisitor visitor) { visitor.visitBuild(this); }
}
