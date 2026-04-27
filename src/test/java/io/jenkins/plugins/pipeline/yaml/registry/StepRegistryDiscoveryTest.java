package io.jenkins.plugins.pipeline.yaml.registry;

import org.junit.jupiter.api.Test;
import org.jvnet.hudson.test.JenkinsRule;
import org.jvnet.hudson.test.junit.jupiter.WithJenkins;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Validates that {@link StepRegistry} actually discovers pipeline steps from
 * the running Jenkins instance via {@code DescribableModel} reflection.
 *
 * Outside a {@code JenkinsRule} the registry only exposes the seeded built-ins,
 * so this is the first place the auto-discovery path is exercised end-to-end.
 */
@WithJenkins
class StepRegistryDiscoveryTest {

    @Test
    void discoversCoreStepsFromLiveJenkins(JenkinsRule rule) {
        // Force a fresh discovery against the running Jenkins instance.
        StepRegistry registry = StepRegistry.instance();
        registry.refresh();

        // workflow-basic-steps contributes echo, sh, archiveArtifacts, etc.
        // Pick a few stable, ubiquitous steps and verify each was discovered
        // with at least its primary parameter exposed via DescribableModel.
        StepRegistry.StepDescriptorEntry echo = registry.get("echo");
        assertNotNull(echo, "echo step should be discovered from workflow-basic-steps");
        assertTrue(echo.getParameters().containsKey("message"),
                "echo's `message` parameter should be discovered via DescribableModel");

        // readFile is from workflow-basic-steps and has a single required positional arg `file`.
        StepRegistry.StepDescriptorEntry readFile = registry.get("readFile");
        assertNotNull(readFile, "readFile step should be discovered");
        assertTrue(readFile.getParameters().containsKey("file"),
                "readFile's `file` parameter should be discovered");

        // catchError takes an implicit block argument; verify takesBlock is detected.
        StepRegistry.StepDescriptorEntry catchError = registry.get("catchError");
        assertNotNull(catchError, "catchError step should be discovered");
        assertTrue(catchError.takesBlock(), "catchError should be detected as taking a block");
    }
}
