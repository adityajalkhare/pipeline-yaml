package io.jenkins.plugins.pipeline.yaml.converter.reverse.emitter;

import hudson.ExtensionList;
import org.junit.jupiter.api.Test;
import org.jvnet.hudson.test.JenkinsRule;
import org.jvnet.hudson.test.junit.jupiter.WithJenkins;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Verifies the {@link StepYamlEmitter} extension point SPI contract.
 * The default implementation (DescribableModelEmitter) is added in Phase 1;
 * here we just verify the SPI mechanism loads without error.
 */
@WithJenkins
class StepYamlEmitterTest {

    @Test
    void extensionPointIsLoadable(JenkinsRule rule) {
        // Should not throw - the SPI should be recognized by Jenkins even with 0 implementations
        ExtensionList<StepYamlEmitter> emitters = ExtensionList.lookup(StepYamlEmitter.class);
        assertNotNull(emitters, "ExtensionList lookup must not return null");
    }

    @Test
    void defaultPriorityIsZero() {
        // Anonymous subclass to test default priority
        StepYamlEmitter emitter = new StepYamlEmitter() {
            @Override
            public Object emit(org.jenkinsci.plugins.structs.describable.UninstantiatedDescribable ud,
                               java.util.List<Object> bodySteps) {
                return null;
            }
        };
        assertEquals(0, emitter.priority(), "Default priority should be 0");
    }
}
