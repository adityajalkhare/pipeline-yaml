package io.jenkins.plugins.pipeline_as_yaml_ng.ui;

import hudson.Extension;
import org.jenkinsci.plugins.workflow.cps.SnippetizerLink;

/**
 * Adds a "YAML Pipeline Syntax" link alongside the standard "Pipeline Syntax"
 * link in the per-job sidebar Snippetizer page.
 */
@Extension
public class YamlSnippetizerLink extends SnippetizerLink {

    @Override
    public String getUrl() {
        return "yaml-pipeline-syntax";
    }

    @Override
    public String getDisplayName() {
        return "YAML Pipeline Syntax";
    }

    @Override
    public String getIcon() {
        return "symbol-document-text-outline plugin-ionicons-api";
    }
}
