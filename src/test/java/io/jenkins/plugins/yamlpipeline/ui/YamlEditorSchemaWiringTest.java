package io.jenkins.plugins.yamlpipeline.ui;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Phase 8b-editor smoke test (minimal): the Jelly editor pages must expose the
 * dynamic JSON Schema URL through {@code data-jsonschema-url} and the replay
 * page must surface a clickable schema link in its footer so users can copy it
 * into VS Code's YAML extension or IntelliJ.
 *
 * <p>An earlier attempt to inject autocomplete buttons + an inline {@code <script>}
 * tag broke CodeMirror init on the replay page. The current MVP is a single
 * passive attribute plus a footer link, which is what these tests pin down.
 */
class YamlEditorSchemaWiringTest {

    @Test void jobConfigJelly_advertisesSchemaUrl() throws IOException {
        String source = readResource(
                "io/jenkins/plugins/yamlpipeline/definition/YamlFlowDefinition/config.jelly");
        assertTrue(source.contains("data-jsonschema-url=\"${rootURL}/pipeline-as-yaml-ng/schema\""),
                "config.jelly must expose data-jsonschema-url on the YAML textarea");
    }

    @Test void replayJelly_advertisesSchemaUrlAndLinksToSchema() throws IOException {
        String source = readResource(
                "io/jenkins/plugins/yamlpipeline/definition/YamlReplayAction/index.jelly");
        assertTrue(source.contains("data-jsonschema-url=\"${rootURL}/pipeline-as-yaml-ng/schema\""),
                "replay index.jelly must expose data-jsonschema-url on the YAML textarea");
        assertTrue(source.contains("/pipeline-as-yaml-ng/schema"),
                "replay index.jelly must surface the schema URL to the user");
    }

    private static String readResource(String path) throws IOException {
        InputStream cp = YamlEditorSchemaWiringTest.class.getClassLoader().getResourceAsStream(path);
        assertNotNull(cp, "resource not on classpath: " + path);
        try (InputStream in = cp) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
