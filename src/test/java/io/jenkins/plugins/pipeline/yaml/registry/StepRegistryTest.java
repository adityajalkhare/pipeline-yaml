package io.jenkins.plugins.pipeline.yaml.registry;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Smoke test for the {@link StepRegistry} skeleton (Phase 2 scaffolding).
 *
 * Outside a {@code JenkinsRule}, only the built-in seed entries are guaranteed
 * to be present. The reflective discovery paths (DescribableModel / extension
 * lists) silently no-op when their classes are unavailable.
 */
class StepRegistryTest {

    @Test
    void seededPublishHtmlEntryIsAvailable() {
        StepRegistry.StepDescriptorEntry entry = StepRegistry.instance().get("publishHTML");
        assertNotNull(entry, "publishHTML should be seeded by the built-in registry");
        assertEquals("publishHTML", entry.getFunctionName());
        assertEquals(ArgKind.MAP, entry.getArgKind("target"));
        assertNull(entry.getPositionalArgName());
        assertFalse(entry.takesBlock());
    }

    @Test
    void unknownStepReturnsNull() {
        assertNull(StepRegistry.instance().get("totallyMadeUpStepXyz"));
    }

    @Test
    void unknownArgKindFallsBackToUnknown() {
        StepRegistry.StepDescriptorEntry entry = StepRegistry.instance().get("publishHTML");
        assertEquals(ArgKind.UNKNOWN, entry.getArgKind("nonExistentArg"));
    }

    @Test
    void stepArgsValueTypeRoundTrip() {
        StepArgs args = new StepArgs("publishHTML");
        args.put("target", java.util.Map.of("reportDir", "target/site"));
        assertFalse(args.isEmpty());
        assertEquals("publishHTML", args.name);
        assertTrue(args.named.containsKey("target"));
    }
}
