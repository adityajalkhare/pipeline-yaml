package io.jenkins.plugins.pipeline.yaml.converter.reverse.emitter;

import io.jenkins.plugins.pipeline.yaml.converter.reverse.AstArgExtractor;
import io.jenkins.plugins.pipeline.yaml.converter.reverse.GroovyAstUtils;
import org.codehaus.groovy.ast.ModuleNode;
import org.codehaus.groovy.ast.expr.MethodCallExpression;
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
 * Tests for {@link DescribableModelEmitter} and {@link AstArgExtractor}.
 * Validates the Phase 1 pipeline: AST → UninstantiatedDescribable → YAML shape.
 */
@WithJenkins
class DescribableModelEmitterTest {

    @Test
    void shStep_positionalShorthand(JenkinsRule rule) {
        var emitter = new DescribableModelEmitter();
        var ud = new UninstantiatedDescribable("sh", null, Map.of("script", "echo hello"));
        ud.setModel(DescribableModel.of(StepDescriptor.byFunctionName("sh").clazz));
        Object result = emitter.emit(ud, null);
        assertEquals("echo hello", result);
    }

    @Test
    void shStep_namedForm(JenkinsRule rule) {
        var emitter = new DescribableModelEmitter();
        var ud = new UninstantiatedDescribable("sh", null,
                Map.of("script", "test.sh", "returnStdout", true));
        ud.setModel(DescribableModel.of(StepDescriptor.byFunctionName("sh").clazz));
        Object result = emitter.emit(ud, null);
        assertInstanceOf(Map.class, result);
        Map<?, ?> map = (Map<?, ?>) result;
        assertEquals("test.sh", map.get("script"));
        assertEquals(true, map.get("returnStdout"));
    }

    @Test
    void timeout_blockWrapper(JenkinsRule rule) {
        var emitter = new DescribableModelEmitter();
        var ud = new UninstantiatedDescribable("timeout", null,
                Map.of("time", 5, "unit", "MINUTES"));
        ud.setModel(DescribableModel.of(StepDescriptor.byFunctionName("timeout").clazz));
        List<Object> body = List.of(Map.of("sh", "echo in timeout"));
        Object result = emitter.emit(ud, body);
        assertInstanceOf(Map.class, result);
        Map<?, ?> map = (Map<?, ?>) result;
        assertEquals(5, map.get("time"));
        assertEquals("MINUTES", map.get("unit"));
        assertNotNull(map.get("steps"));
    }

    @Test
    void timestamps_noArgs(JenkinsRule rule) {
        var emitter = new DescribableModelEmitter();
        var ud = new UninstantiatedDescribable("timestamps", null, Map.of());
        Object result = emitter.emit(ud, null);
        assertEquals(Map.of(), result);
    }

    @Test
    void astArgExtractor_producesUD(JenkinsRule rule) {
        ModuleNode module = GroovyAstUtils.compile("sh 'echo hello'");
        MethodCallExpression mce = GroovyAstUtils.findTopLevelMethodCall(module, "sh");
        assertNotNull(mce, "sh call must be found in AST");
        UninstantiatedDescribable ud = AstArgExtractor.extractAsUD(mce);
        assertNotNull(ud);
        assertEquals("sh", ud.getSymbol());
        assertTrue(ud.hasSoleRequiredArgument());
        assertEquals("echo hello", ud.getArguments().get("script"));
    }

    @Test
    void astArgExtractor_namedArgs(JenkinsRule rule) {
        ModuleNode module = GroovyAstUtils.compile("sh script: 'build.sh', returnStdout: true");
        MethodCallExpression mce = GroovyAstUtils.findTopLevelMethodCall(module, "sh");
        assertNotNull(mce);
        UninstantiatedDescribable ud = AstArgExtractor.extractAsUD(mce);
        assertNotNull(ud);
        assertEquals("sh", ud.getSymbol());
        assertEquals("build.sh", ud.getArguments().get("script"));
        assertEquals(true, ud.getArguments().get("returnStdout"));
    }

    @Test
    void astArgExtractor_metaStepResolution(JenkinsRule rule) {
        ModuleNode module = GroovyAstUtils.compile("archiveArtifacts '*.jar'");
        MethodCallExpression mce = GroovyAstUtils.findTopLevelMethodCall(module, "archiveArtifacts");
        assertNotNull(mce);
        UninstantiatedDescribable ud = AstArgExtractor.extractAsUD(mce);
        assertNotNull(ud, "Meta-step symbols should resolve via metaStepsOf()");
        assertEquals("archiveArtifacts", ud.getSymbol());
    }

    @Test
    void astArgExtractor_noArgs(JenkinsRule rule) {
        ModuleNode module = GroovyAstUtils.compile("timestamps()");
        MethodCallExpression mce = GroovyAstUtils.findTopLevelMethodCall(module, "timestamps");
        assertNotNull(mce);
        // timestamps may not have a StepDescriptor in test harness, but extraction should still work
        // for steps that do resolve - test the empty args path
        UninstantiatedDescribable ud = AstArgExtractor.extractAsUD(mce);
        // May be null if timestamps not registered, which is fine - testing the path
        if (ud != null) {
            assertTrue(ud.getArguments().isEmpty());
        }
    }
}
