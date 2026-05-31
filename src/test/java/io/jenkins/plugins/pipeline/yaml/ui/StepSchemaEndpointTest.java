package io.jenkins.plugins.pipeline.yaml.ui;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.jvnet.hudson.test.JenkinsRule;
import org.jvnet.hudson.test.junit.jupiter.WithJenkins;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Tests for {@link YamlToolsAction#doSteps()} - verifies the step schema endpoint
 * returns correct step metadata using Jenkins runtime reflection.
 */
@WithJenkins
class StepSchemaEndpointTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    @Test
    void stepsEndpointIsAccessible(JenkinsRule rule) {
        YamlToolsAction action = rule.jenkins.getExtensionList(YamlToolsAction.class).get(0);
        assertNotNull(action, "YamlToolsAction must be registered");
        assertNotNull(action.doSteps(), "doSteps() must return non-null response");
    }

    @Test
    void buildStepSchema_containsShStep(JenkinsRule rule) {
        Map<String, Object> schema = YamlToolsAction.buildStepSchema();
        assertFalse(schema.isEmpty(), "Schema must contain at least some steps");
        assertTrue(schema.containsKey("sh"), "Schema must contain 'sh' step");
    }

    @Test
    void shStep_hasExpectedMetadata(JenkinsRule rule) throws Exception {
        Map<String, Object> schema = YamlToolsAction.buildStepSchema();
        String json = MAPPER.writeValueAsString(schema);
        JsonNode root = MAPPER.readTree(json);

        assertTrue(root.has("sh"), "sh step should be in schema");
        JsonNode sh = root.get("sh");

        // sh does not take an implicit block argument
        assertFalse(sh.get("takesBlock").asBoolean(),
                "sh step should not take block");

        // sh must have 'script' parameter of type String
        assertTrue(sh.has("parameters"), "sh must have parameters");
        JsonNode params = sh.get("parameters");
        assertTrue(params.has("script"), "sh must have 'script' parameter");
        assertEquals("String", params.get("script").get("type").asText());
        assertTrue(params.get("script").get("required").asBoolean(),
                "script param should be required");
    }

    @Test
    void echoStep_hasMessage(JenkinsRule rule) throws Exception {
        Map<String, Object> schema = YamlToolsAction.buildStepSchema();
        String json = MAPPER.writeValueAsString(schema);
        JsonNode root = MAPPER.readTree(json);

        assertTrue(root.has("echo"), "echo step should be in schema");
        JsonNode echo = root.get("echo");
        assertTrue(echo.has("parameters"));
        assertTrue(echo.get("parameters").has("message"),
                "echo must have 'message' parameter");
    }

    @Test
    void timeoutStep_takesBlock(JenkinsRule rule) throws Exception {
        Map<String, Object> schema = YamlToolsAction.buildStepSchema();
        String json = MAPPER.writeValueAsString(schema);
        JsonNode root = MAPPER.readTree(json);

        assertTrue(root.has("timeout"), "timeout step should be in schema");
        JsonNode timeout = root.get("timeout");
        assertTrue(timeout.get("takesBlock").asBoolean(),
                "timeout step should take a block");
    }
}
