package io.jenkins.plugins.pipeline_as_yaml_ng.ui;

import hudson.Extension;
import hudson.model.Action;
import hudson.model.RootAction;
import java.util.Collection;
import java.util.Collections;
import jenkins.model.TransientActionFactory;
import org.jenkinsci.plugins.workflow.job.WorkflowJob;

/**
 * Provides a "YAML Pipeline Syntax" page at /yaml-pipeline-syntax
 * alongside the standard Groovy Pipeline Syntax / Snippet Generator.
 *
 * Also contributed per-job via {@link PerJobFactory} so that
 * /job/NAME/yaml-pipeline-syntax resolves (required by {@link YamlSnippetizerLink}).
 */
@Extension
public class YamlSnippetizerAction implements RootAction {

    @Override
    public String getIconFileName() {
        // Accessible by URL but not shown in the top-level Jenkins sidebar.
        // The per-job sidebar link is provided by YamlSnippetizerLink.
        return null;
    }

    @Override
    public String getDisplayName() {
        return "YAML Pipeline Syntax";
    }

    @Override
    public String getUrlName() {
        return "yaml-pipeline-syntax";
    }

    @Extension
    public static class PerJobFactory extends TransientActionFactory<WorkflowJob> {

        @Override
        public Class<WorkflowJob> type() {
            return WorkflowJob.class;
        }

        @Override
        public Collection<? extends Action> createFor(WorkflowJob target) {
            return Collections.singleton(new YamlSnippetizerAction());
        }
    }
}
