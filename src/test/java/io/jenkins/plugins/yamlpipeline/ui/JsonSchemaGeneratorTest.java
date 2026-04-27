package io.jenkins.plugins.yamlpipeline.ui;

import io.jenkins.plugins.yamlpipeline.registry.StepRegistry;
import org.junit.jupiter.api.Test;
import org.jvnet.hudson.test.JenkinsRule;
import org.jvnet.hudson.test.junit.jupiter.WithJenkins;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Phase 8b: tests for {@link JsonSchemaGenerator} covering both the static (offline,
 * SchemaStore-friendly) flavour and the registry-driven flavour served at
 * {@code GET /pipeline-as-yaml-ng/schema}.
 *
 * <p>The contract:
 * <ul>
 *   <li>Static schema must remain valid JSON, contain the required top-level keys,
 *       and use the permissive steps shape (so generic / unknown plugin steps don't
 *       trigger spurious IDE errors against the SchemaStore copy).</li>
 *   <li>Registry-driven schema must contain at least one {@code "oneOf"} step branch
 *       per discovered step name (echo, sh, stage, etc. from workflow-basic-steps and
 *       the bundled test plugins).</li>
 * </ul>
 */
class JsonSchemaGeneratorTest {

    /** Static schema (no registry): permissive steps, SchemaStore shape. */
    @Test void static_schema_isValid_andPermissiveOnSteps() {
        String schema = JsonSchemaGenerator.generate();
        assertNotNull(schema);
        assertTrue(schema.contains("\"$schema\""), "must declare a $schema URI");
        assertTrue(schema.contains("\"schemaVersion\""), "must include schemaVersion key");
        assertTrue(schema.contains("\"definitions\""), "must include definitions block");
        // Permissive steps shape: no oneOf for individual steps when registry is absent.
        // Use the steps definition: it should contain "additionalProperties": true.
        int stepsIdx = schema.indexOf("\"steps\":");
        assertTrue(stepsIdx > 0, "steps definition must exist");
        String stepsBlock = schema.substring(stepsIdx, Math.min(stepsIdx + 400, schema.length()));
        assertTrue(stepsBlock.contains("additionalProperties"),
                "static steps shape must be permissive, got: " + stepsBlock);
    }

    /** Null registry: same as static. */
    @Test void nullRegistry_fallsBackToStatic() {
        String stat = JsonSchemaGenerator.generate();
        String fromNull = JsonSchemaGenerator.generate((StepRegistry) null);
        assertTrue(stat.equals(fromNull),
                "null registry must produce identical static schema");
    }

    @WithJenkins
    @Test void registryDriven_schema_includesDiscoveredSteps(JenkinsRule rule) {
        StepRegistry registry = StepRegistry.instance();
        registry.refresh();
        String schema = JsonSchemaGenerator.generate(registry);
        assertNotNull(schema);
        // Registry-driven schema replaces the permissive items with a oneOf of branches.
        int stepsIdx = schema.indexOf("\"steps\":");
        assertTrue(stepsIdx > 0);
        // workflow-basic-steps contributes echo, sh, archiveArtifacts, ... so the schema
        // must contain at least these step names as oneOf entries.
        assertTrue(schema.contains("\"echo\""), "registry schema must list echo step");
        assertTrue(schema.contains("\"sh\""),   "registry schema must list sh step");
        // Phase 5.4 plugins: at least one MetaStep-adapted step name should also appear.
        // We don't assert all names because plugin presence depends on the test profile.
        boolean hasAnyMetaStep = schema.contains("\"cleanWs\"")
                || schema.contains("\"ansiColor\"")
                || schema.contains("\"timestamps\"")
                || schema.contains("\"junit\"");
        assertTrue(hasAnyMetaStep,
                "registry schema must include at least one MetaStep-adapted step name "
                + "(cleanWs / ansiColor / timestamps / junit)");
        // Sanity: the schema must still be syntactically valid JSON-ish (oneOf used).
        assertTrue(schema.contains("\"oneOf\""), "registry-driven schema must use oneOf for steps");
    }
}
