package io.jenkins.plugins.pipeline_as_yaml_ng.definition;

import hudson.model.InvisibleAction;

/**
 * Transient, invisible action that carries edited YAML content through the
 * build queue into {@link YamlFlowDefinition#create}.
 *
 * <p>When a user replays a YAML build, {@link YamlReplayAction#doRun}
 * attaches this action to the scheduled build. {@code YamlFlowDefinition}
 * checks for it and uses its YAML instead of the job-configured source.</p>
 */
public class YamlReplayCarrier extends InvisibleAction {

    private final String yaml;

    public YamlReplayCarrier(String yaml) {
        this.yaml = yaml;
    }

    public String getYaml() {
        return yaml;
    }
}
