package io.jenkins.plugins.pipeline.yaml.converter.reverse.emitter;

import org.jenkinsci.plugins.structs.describable.DescribableModel;
import org.jenkinsci.plugins.structs.describable.UninstantiatedDescribable;
import org.jenkinsci.plugins.workflow.steps.StepDescriptor;
import org.junit.jupiter.api.Test;
import org.jvnet.hudson.test.JenkinsRule;
import org.jvnet.hudson.test.junit.jupiter.WithJenkins;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Tests for {@link EmitterResolver} - Phase 3 glue layer.
 * Validates CDM application, extension list dispatch, and null safety.
 */
@WithJenkins
class EmitterResolverTest {

    @Test
    void emitStep_positionalShorthand(JenkinsRule rule) {
        var ud = new UninstantiatedDescribable("sh", null, Map.of("script", "echo hi"));
        ud.setModel(DescribableModel.of(StepDescriptor.byFunctionName("sh").clazz));
        Object result = EmitterResolver.emitStep(ud, null);
        assertEquals("echo hi", result);
    }

    @Test
    void emitStep_namedArgs(JenkinsRule rule) {
        var ud = new UninstantiatedDescribable("sh", null,
                Map.of("script", "test.sh", "returnStdout", true));
        ud.setModel(DescribableModel.of(StepDescriptor.byFunctionName("sh").clazz));
        Object result = EmitterResolver.emitStep(ud, null);
        assertInstanceOf(Map.class, result);
        @SuppressWarnings("unchecked")
        Map<String, Object> map = (Map<String, Object>) result;
        assertEquals("test.sh", map.get("script"));
        assertEquals(true, map.get("returnStdout"));
    }

    @Test
    void emitStep_blockWrapper(JenkinsRule rule) {
        var ud = new UninstantiatedDescribable("timeout", null, Map.of("time", 5));
        ud.setModel(DescribableModel.of(StepDescriptor.byFunctionName("timeout").clazz));
        List<Object> body = List.of(Map.of("sh", "echo in timeout"));
        Object result = EmitterResolver.emitStep(ud, body);
        assertInstanceOf(Map.class, result);
        @SuppressWarnings("unchecked")
        Map<String, Object> map = (Map<String, Object>) result;
        assertTrue(map.containsKey("steps"));
        assertEquals(5, map.get("time"));
    }

    @Test
    void emitStep_cdmApplied_noThrow(JenkinsRule rule) {
        // sh doesn't implement CDM, so result should be unchanged - validates CDM path is safe
        var ud = new UninstantiatedDescribable("sh", null, Map.of("script", "echo hi"));
        ud.setModel(DescribableModel.of(StepDescriptor.byFunctionName("sh").clazz));
        Object result = EmitterResolver.emitStep(ud, null);
        assertEquals("echo hi", result);
    }

    @Test
    void emitStep_nullSymbol_returnsNull(JenkinsRule rule) {
        // Null symbol should short-circuit safely
        var ud = new UninstantiatedDescribable(null, "some.Class", Map.of("p", "v"));
        Object result = EmitterResolver.emitStep(ud, null);
        assertNull(result);
    }

    @Test
    void emitStep_unknownStepWithNoModel(JenkinsRule rule) {
        // Unknown step with no model - DescribableModelEmitter handles generically
        var ud = new UninstantiatedDescribable("someUnknownPluginStep", null, Map.of("param1", "val1"));
        // No model set - hasSoleRequiredArgument() will be false, falls to named-map form
        Object result = EmitterResolver.emitStep(ud, null);
        assertNotNull(result, "Default emitter should handle steps without a model");
        assertInstanceOf(Map.class, result);
    }

    @Test
    void emitStep_emptyArgsNoBody(JenkinsRule rule) {
        var ud = new UninstantiatedDescribable("timestamps", null, Map.of());
        ud.setModel(DescribableModel.of(StepDescriptor.byFunctionName("timestamps").clazz));
        Object result = EmitterResolver.emitStep(ud, null);
        assertNotNull(result);
        assertEquals(Map.of(), result);
    }
}
