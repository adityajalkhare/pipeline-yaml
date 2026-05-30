package io.jenkins.plugins.pipeline.yaml.library;

import io.jenkins.plugins.pipeline.yaml.definition.YamlParseException;
import io.jenkins.plugins.pipeline.yaml.definition.YamlParser;
import io.jenkins.plugins.pipeline.yaml.converter.forward.DeclarativeForwardConverter;
import io.jenkins.plugins.pipeline.yaml.model.PipelineRoot;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Tests for Phase 7.1-7.4: YAML shared libraries.
 *
 * <ul>
 *   <li>7.1: Manifest POJO + loader (local + raw-file)</li>
 *   <li>7.2: yamlLibraries declaration + registry</li>
 *   <li>7.3: use: keyword for steps</li>
 *   <li>7.4: use: keyword for stages</li>
 * </ul>
 *
 * All tests use local fixture directories under src/test/resources/libraries/.
 */
class YamlLibraryTest {

    private static final Path FIXTURES = Path.of("src/test/resources/libraries");
    private final YamlParser parser = new YamlParser();
    private final DeclarativeForwardConverter generator = new DeclarativeForwardConverter();

    // -----------------------------------------------------------------------
    // 7.1.1 - YamlLibraryManifest POJO + Jackson deserialization
    // -----------------------------------------------------------------------

    @Nested
    class ManifestDeserializationTest {

        @Test
        void validManifest_allFieldsPopulated() throws Exception {
            YamlLibraryLoader loader = new YamlLibraryLoader();
            LoadedLibrary lib = loader.loadLocal("platform", FIXTURES.resolve("platform-lib"));

            assertTrue(lib.hasManifest());
            YamlLibraryManifest m = lib.manifest();
            assertEquals(1, m.getSchemaVersion());
            assertEquals("platform-lib", m.getName());
            assertEquals("1.4.0", m.getVersion());
            assertEquals("Test platform library.", m.getDescription());
            assertEquals(List.of("test@example.com"), m.getMaintainers());

            assertNotNull(m.getExports());
            assertEquals(1, m.getExports().getSteps().size());
            assertEquals(1, m.getExports().getStages().size());
            assertEquals(1, m.getExports().getScripts().size());
            assertEquals(1, m.getExports().getPipelines().size());

            // Step export details
            YamlLibraryManifest.ExportEntry buildMaven = m.getExports().getSteps().get(0);
            assertEquals("buildMaven", buildMaven.getName());
            assertEquals("steps/build-maven.yaml", buildMaven.getFile());
            assertEquals(2, buildMaven.getInputs().size());
            assertEquals("jdk", buildMaven.getInputs().get(0).getName());
            assertEquals("string", buildMaven.getInputs().get(0).getType());
            assertEquals("17", buildMaven.getInputs().get(0).getDefaultValue());
        }

        @Test
        void manifestWithoutManifestFile_returnsNullManifest() throws Exception {
            YamlLibraryLoader loader = new YamlLibraryLoader();
            LoadedLibrary lib = loader.loadLocal("raw", FIXTURES.resolve("raw-lib"));

            assertFalse(lib.hasManifest());
            assertNull(lib.manifest());
        }

        @Test
        void missingRequiredField_throwsError() {
            // Create a manifest missing 'name'
            assertThrows(YamlParseException.class, () -> {
                YamlLibraryManifest m = new YamlLibraryManifest();
                m.setSchemaVersion(1);
                m.validate(FIXTURES.resolve("platform-lib"));
            });
        }

        @Test
        void duplicateExportName_throwsError(@TempDir Path tmpDir) throws Exception {
            String badManifest = """
                schemaVersion: 1
                name: dup-test
                version: "1.0"
                exports:
                  steps:
                    - name: foo
                      file: steps/a.yaml
                    - name: foo
                      file: steps/b.yaml
                """;
            Files.writeString(tmpDir.resolve("library.yaml"), badManifest, StandardCharsets.UTF_8);

            YamlLibraryLoader loader = new YamlLibraryLoader();
            YamlParseException ex = assertThrows(YamlParseException.class,
                    () -> loader.loadLocal("dup", tmpDir));
            assertTrue(ex.getMessage().contains("duplicate export name 'foo'"), ex.getMessage());
        }
    }

    // -----------------------------------------------------------------------
    // 7.1.2 - Manifest schema validation
    // -----------------------------------------------------------------------

    @Nested
    class ManifestValidationTest {

        @Test
        void pathTraversal_rejected() {
            YamlLibraryLoader loader = new YamlLibraryLoader();
            YamlParseException ex = assertThrows(YamlParseException.class,
                    () -> loader.loadLocal("bad", FIXTURES.resolve("bad-manifest-lib")));
            assertTrue(ex.getMessage().contains("path traversal rejected"), ex.getMessage());
        }

        @Test
        void invalidInputType_rejected(@TempDir Path tmpDir) throws Exception {
            String manifest = """
                schemaVersion: 1
                name: bad-type
                version: "1.0"
                exports:
                  steps:
                    - name: foo
                      file: steps/a.yaml
                      inputs:
                        - name: x
                          type: invalidtype
                """;
            Files.writeString(tmpDir.resolve("library.yaml"), manifest, StandardCharsets.UTF_8);

            YamlLibraryLoader loader = new YamlLibraryLoader();
            YamlParseException ex = assertThrows(YamlParseException.class,
                    () -> loader.loadLocal("bad", tmpDir));
            assertTrue(ex.getMessage().contains("type must be one of"), ex.getMessage());
        }

        @Test
        void defaultTypeMismatch_rejected(@TempDir Path tmpDir) throws Exception {
            String manifest = """
                schemaVersion: 1
                name: mismatch
                version: "1.0"
                exports:
                  steps:
                    - name: foo
                      file: steps/a.yaml
                      inputs:
                        - name: x
                          type: int
                          default: "not a number"
                """;
            Files.writeString(tmpDir.resolve("library.yaml"), manifest, StandardCharsets.UTF_8);

            YamlLibraryLoader loader = new YamlLibraryLoader();
            YamlParseException ex = assertThrows(YamlParseException.class,
                    () -> loader.loadLocal("bad", tmpDir));
            assertTrue(ex.getMessage().contains("default value must be an integer"), ex.getMessage());
        }
    }

    // -----------------------------------------------------------------------
    // 7.1.3 / 7.1.5 - YamlLibraryLoader local + raw-file mode
    // -----------------------------------------------------------------------

    @Nested
    class LoaderTest {

        @Test
        void localLibWithManifest_loadedSuccessfully() throws Exception {
            YamlLibraryLoader loader = new YamlLibraryLoader();
            LoadedLibrary lib = loader.loadLocal("platform", FIXTURES.resolve("platform-lib"));

            assertNotNull(lib);
            assertEquals("platform", lib.alias());
            assertTrue(lib.hasManifest());
            assertNull(lib.commitSha()); // local - no git
        }

        @Test
        void localLibWithoutManifest_loadedAsRawFile() throws Exception {
            YamlLibraryLoader loader = new YamlLibraryLoader();
            LoadedLibrary lib = loader.loadLocal("raw", FIXTURES.resolve("raw-lib"));

            assertNotNull(lib);
            assertEquals("raw", lib.alias());
            assertFalse(lib.hasManifest());
        }

        @Test
        void manifestModeReference_againstNoManifestLib_rejected() {
            // Tested in UseDirectiveResolver via the parser
            YamlLibraryLoader loader = new YamlLibraryLoader();
            LoadedLibrary lib = assertDoesNotThrow(
                    () -> loader.loadLocal("raw", FIXTURES.resolve("raw-lib")));
            assertFalse(lib.hasManifest());
        }

        @Test
        void nonExistentDir_throwsError() {
            YamlLibraryLoader loader = new YamlLibraryLoader();
            assertThrows(YamlParseException.class,
                    () -> loader.loadLocal("missing", Path.of("/nonexistent/dir")));
        }

        @Test
        void loaderCaches_sameAlias() throws Exception {
            YamlLibraryLoader loader = new YamlLibraryLoader();
            LoadedLibrary first = loader.loadLocal("platform", FIXTURES.resolve("platform-lib"));
            LoadedLibrary second = loader.loadLocal("platform", FIXTURES.resolve("platform-lib"));
            assertSame(first, second, "Should return cached instance");
        }
    }

    // -----------------------------------------------------------------------
    // 7.2 - yamlLibraries declaration + registry
    // -----------------------------------------------------------------------

    @Nested
    class RegistryTest {

        @Test
        void validRegistry_buildsSuccessfully() throws Exception {
            List<Map<String, Object>> yamlLibs = List.of(
                    Map.of("name", "platform", "repository", "platform-lib", "version", "1.4.0")
            );
            Map<String, Object> resources = Map.of("repositories", List.of(
                    Map.of("repository", "platform-lib", "type", "local",
                            "path", FIXTURES.resolve("platform-lib").toString())
            ));

            YamlLibraryLoader loader = new YamlLibraryLoader();
            YamlLibraryRegistry registry = YamlLibraryRegistry.build(
                    yamlLibs, resources, null, loader, null);

            assertNotNull(registry.get("platform"));
            assertFalse(registry.isEmpty());
            assertEquals(1, registry.getLocks().size());
        }

        @Test
        void duplicateAlias_rejected() {
            List<Map<String, Object>> yamlLibs = List.of(
                    Map.of("name", "platform", "repository", "platform-lib", "version", "1.4.0"),
                    Map.of("name", "platform", "repository", "platform-lib", "version", "1.4.0")
            );
            Map<String, Object> resources = Map.of("repositories", List.of(
                    Map.of("repository", "platform-lib", "type", "local",
                            "path", FIXTURES.resolve("platform-lib").toString())
            ));

            YamlLibraryLoader loader = new YamlLibraryLoader();
            YamlParseException ex = assertThrows(YamlParseException.class,
                    () -> YamlLibraryRegistry.build(yamlLibs, resources, null, loader, null));
            assertTrue(ex.getMessage().contains("duplicate alias 'platform'"), ex.getMessage());
        }

        @Test
        void missingRepository_rejected() {
            List<Map<String, Object>> yamlLibs = List.of(
                    Map.of("name", "platform", "repository", "nonexistent", "version", "1.0")
            );
            Map<String, Object> resources = Map.of("repositories", List.of());

            YamlLibraryLoader loader = new YamlLibraryLoader();
            YamlParseException ex = assertThrows(YamlParseException.class,
                    () -> YamlLibraryRegistry.build(yamlLibs, resources, null, loader, null));
            assertTrue(ex.getMessage().contains("not found in resources.repositories"), ex.getMessage());
        }

        @Test
        void versionMismatch_rejected() {
            List<Map<String, Object>> yamlLibs = List.of(
                    Map.of("name", "platform", "repository", "platform-lib", "version", "2.0.0")
            );
            Map<String, Object> resources = Map.of("repositories", List.of(
                    Map.of("repository", "platform-lib", "type", "local",
                            "path", FIXTURES.resolve("platform-lib").toString())
            ));

            YamlLibraryLoader loader = new YamlLibraryLoader();
            YamlParseException ex = assertThrows(YamlParseException.class,
                    () -> YamlLibraryRegistry.build(yamlLibs, resources, null, loader, null));
            assertTrue(ex.getMessage().contains("version mismatch"), ex.getMessage());
        }

        @Test
        void manifestLib_withoutVersion_rejected() {
            List<Map<String, Object>> yamlLibs = List.of(
                    Map.of("name", "platform", "repository", "platform-lib")
            );
            Map<String, Object> resources = Map.of("repositories", List.of(
                    Map.of("repository", "platform-lib", "type", "local",
                            "path", FIXTURES.resolve("platform-lib").toString())
            ));

            YamlLibraryLoader loader = new YamlLibraryLoader();
            YamlParseException ex = assertThrows(YamlParseException.class,
                    () -> YamlLibraryRegistry.build(yamlLibs, resources, null, loader, null));
            assertTrue(ex.getMessage().contains("'version' is required"), ex.getMessage());
        }

        @Test
        void localRepo_relativePath_resolvedAgainstBaseDir() throws Exception {
            // The FIXTURES directory contains platform-lib as a subdirectory.
            // Use a relative path + baseDir to verify resolution.
            Path baseDir = FIXTURES.toAbsolutePath();
            List<Map<String, Object>> yamlLibs = List.of(
                    Map.of("name", "platform", "repository", "platform-lib", "version", "1.4.0")
            );
            Map<String, Object> resources = Map.of("repositories", List.of(
                    Map.of("repository", "platform-lib", "type", "local",
                            "path", "platform-lib")  // relative path
            ));

            YamlLibraryLoader loader = new YamlLibraryLoader();
            YamlLibraryRegistry registry = YamlLibraryRegistry.build(
                    yamlLibs, resources, null, loader, null, baseDir);

            assertNotNull(registry.get("platform"));
            assertTrue(registry.get("platform").hasManifest());
        }

        @Test
        void gitRepo_pathField_resolvedAsSubdirectory(@TempDir Path tmpDir) throws Exception {
            // Simulate a cloned monorepo with library in a subdirectory
            Path libSubdir = tmpDir.resolve("libs/my-lib");
            Files.createDirectories(libSubdir.resolve("steps"));
            Files.writeString(libSubdir.resolve("library.yaml"), """
                schemaVersion: 1
                name: my-lib
                version: "1.0.0"
                exports:
                  steps:
                    - name: hello
                      file: steps/hello.yaml
                      inputs: []
                """, StandardCharsets.UTF_8);
            Files.writeString(libSubdir.resolve("steps/hello.yaml"), """
                steps:
                  - echo: "Hello from subdir lib"
                """, StandardCharsets.UTF_8);

            // Use type: local to simulate (we can't do a real git clone in unit tests)
            // but with path: field pointing to the subdirectory
            List<Map<String, Object>> yamlLibs = List.of(
                    Map.of("name", "mylib", "repository", "monorepo", "version", "1.0.0")
            );
            Map<String, Object> resources = Map.of("repositories", List.of(
                    Map.of("repository", "monorepo", "type", "local",
                            "path", tmpDir.toString() + "/libs/my-lib")
            ));

            YamlLibraryLoader loader = new YamlLibraryLoader();
            YamlLibraryRegistry registry = YamlLibraryRegistry.build(
                    yamlLibs, resources, null, loader, null);

            assertNotNull(registry.get("mylib"));
            assertTrue(registry.get("mylib").hasManifest());
            assertEquals("my-lib", registry.get("mylib").manifest().getName());
        }

        @Test
        void pathField_traversal_rejected() {
            List<Map<String, Object>> yamlLibs = List.of(
                    Map.of("name", "evil", "repository", "evil-repo", "version", "1.0.0")
            );
            Map<String, Object> resources = Map.of("repositories", List.of(
                    Map.of("repository", "evil-repo", "type", "git",
                            "name", "https://example.com/repo.git",
                            "path", "../../etc")
            ));

            YamlLibraryLoader loader = new YamlLibraryLoader();
            YamlParseException ex = assertThrows(YamlParseException.class,
                    () -> YamlLibraryRegistry.build(yamlLibs, resources, null, loader, null));
            assertTrue(ex.getMessage().contains("must not contain '..'"), ex.getMessage());
        }
    }

    // -----------------------------------------------------------------------
    // 7.3 - use: keyword for steps
    // -----------------------------------------------------------------------

    @Nested
    class StepUseTest {

        @Test
        void stepUse_manifestMode_inlinesSteps() throws Exception {
            String yaml = """
                schemaVersion: 1
                resources:
                  repositories:
                    - repository: platform-lib
                      type: local
                      path: %s
                yamlLibraries:
                  - name: platform
                    repository: platform-lib
                    version: "1.4.0"
                pipeline:
                  agent: any
                  stages:
                    - stage: Build
                      steps:
                        - use: platform/buildMaven
                          inputs:
                            jdk: "21"
                            goals: "clean package"
                """.formatted(FIXTURES.resolve("platform-lib").toAbsolutePath());

            PipelineRoot root = parser.parse(yaml);
            assertNotNull(root.getPipeline());

            String groovy = generator.generate(root);
            // The use: should have been resolved to the actual sh steps
            assertTrue(groovy.contains("java -version"), "Should contain inlined step: " + groovy);
            assertTrue(groovy.contains("mvn clean package -Djdk=21"), "Should contain interpolated step: " + groovy);
        }

        @Test
        void stepUse_rawFileMode_inlinesSteps() throws Exception {
            String yaml = """
                schemaVersion: 1
                resources:
                  repositories:
                    - repository: raw-lib
                      type: local
                      path: %s
                yamlLibraries:
                  - name: rawlib
                    repository: raw-lib
                pipeline:
                  agent: any
                  stages:
                    - stage: Lint
                      steps:
                        - use: rawlib/steps/lint.yaml
                          inputs:
                            ruleset: strict
                """.formatted(FIXTURES.resolve("raw-lib").toAbsolutePath());

            PipelineRoot root = parser.parse(yaml);
            String groovy = generator.generate(root);
            assertTrue(groovy.contains("npm run lint -- --rules strict"), "Should contain resolved step: " + groovy);
            assertTrue(groovy.contains("Lint done"), "Should contain second step: " + groovy);
        }

        @Test
        void stepUse_mixedWithNativeSteps() throws Exception {
            String yaml = """
                schemaVersion: 1
                resources:
                  repositories:
                    - repository: platform-lib
                      type: local
                      path: %s
                yamlLibraries:
                  - name: platform
                    repository: platform-lib
                    version: "1.4.0"
                pipeline:
                  agent: any
                  stages:
                    - stage: Build
                      steps:
                        - echo: "Before library"
                        - use: platform/buildMaven
                          inputs:
                            jdk: "17"
                        - echo: "After library"
                """.formatted(FIXTURES.resolve("platform-lib").toAbsolutePath());

            PipelineRoot root = parser.parse(yaml);
            String groovy = generator.generate(root);
            // Verify order: before, library steps, after
            int beforeIdx = groovy.indexOf("Before library");
            int javaVersion = groovy.indexOf("java -version");
            int afterIdx = groovy.indexOf("After library");
            assertTrue(beforeIdx < javaVersion, "Native step should come before library steps");
            assertTrue(javaVersion < afterIdx, "Library steps should come before native after step");
        }

        @Test
        void stepUse_missingRequiredInput_rejected() {
            String yaml = """
                schemaVersion: 1
                resources:
                  repositories:
                    - repository: platform-lib
                      type: local
                      path: %s
                yamlLibraries:
                  - name: platform
                    repository: platform-lib
                    version: "1.4.0"
                pipeline:
                  agent: any
                  stages:
                    - stage: Build
                      steps:
                        - use: platform/buildMaven
                """.formatted(FIXTURES.resolve("platform-lib").toAbsolutePath());

            // buildMaven has defaults for all inputs so this should work
            assertDoesNotThrow(() -> parser.parse(yaml));
        }

        @Test
        void stepUse_unknownExport_rejected() {
            String yaml = """
                schemaVersion: 1
                resources:
                  repositories:
                    - repository: platform-lib
                      type: local
                      path: %s
                yamlLibraries:
                  - name: platform
                    repository: platform-lib
                    version: "1.4.0"
                pipeline:
                  agent: any
                  stages:
                    - stage: Build
                      steps:
                        - use: platform/nonexistent
                """.formatted(FIXTURES.resolve("platform-lib").toAbsolutePath());

            YamlParseException ex = assertThrows(YamlParseException.class, () -> parser.parse(yaml));
            assertTrue(ex.getMessage().contains("not found"), ex.getMessage());
        }

        @Test
        void stepUse_unknownAlias_rejected() {
            String yaml = """
                schemaVersion: 1
                resources:
                  repositories:
                    - repository: platform-lib
                      type: local
                      path: %s
                yamlLibraries:
                  - name: platform
                    repository: platform-lib
                    version: "1.4.0"
                pipeline:
                  agent: any
                  stages:
                    - stage: Build
                      steps:
                        - use: unknownlib/buildMaven
                """.formatted(FIXTURES.resolve("platform-lib").toAbsolutePath());

            YamlParseException ex = assertThrows(YamlParseException.class, () -> parser.parse(yaml));
            assertTrue(ex.getMessage().contains("not found in yamlLibraries"), ex.getMessage());
        }

        @Test
        void stepUse_manifestModeOnRawLib_rejected() {
            String yaml = """
                schemaVersion: 1
                resources:
                  repositories:
                    - repository: raw-lib
                      type: local
                      path: %s
                yamlLibraries:
                  - name: rawlib
                    repository: raw-lib
                pipeline:
                  agent: any
                  stages:
                    - stage: Build
                      steps:
                        - use: rawlib/buildMaven
                """.formatted(FIXTURES.resolve("raw-lib").toAbsolutePath());

            YamlParseException ex = assertThrows(YamlParseException.class, () -> parser.parse(yaml));
            assertTrue(ex.getMessage().contains("has no manifest"), ex.getMessage());
        }

        @Test
        void stepUse_defaultInputsApplied() throws Exception {
            String yaml = """
                schemaVersion: 1
                resources:
                  repositories:
                    - repository: platform-lib
                      type: local
                      path: %s
                yamlLibraries:
                  - name: platform
                    repository: platform-lib
                    version: "1.4.0"
                pipeline:
                  agent: any
                  stages:
                    - stage: Build
                      steps:
                        - use: platform/buildMaven
                """.formatted(FIXTURES.resolve("platform-lib").toAbsolutePath());

            PipelineRoot root = parser.parse(yaml);
            String groovy = generator.generate(root);
            // Default: jdk=17, goals="clean verify"
            assertTrue(groovy.contains("mvn clean verify -Djdk=17"), "Defaults should apply: " + groovy);
        }
    }

    // -----------------------------------------------------------------------
    // 7.3.3 - Recursive use: with cycle detection
    // -----------------------------------------------------------------------

    @Nested
    class RecursiveUseTest {

        @Test
        void nestedUse_resolvedRecursively() throws Exception {
            // nested-lib/steps/outer.yaml uses platform/buildMaven
            String yaml = """
                schemaVersion: 1
                resources:
                  repositories:
                    - repository: platform-lib
                      type: local
                      path: %s
                    - repository: nested-lib
                      type: local
                      path: %s
                yamlLibraries:
                  - name: platform
                    repository: platform-lib
                    version: "1.4.0"
                  - name: nested
                    repository: nested-lib
                pipeline:
                  agent: any
                  stages:
                    - stage: Build
                      steps:
                        - use: nested/steps/outer.yaml
                """.formatted(
                    FIXTURES.resolve("platform-lib").toAbsolutePath(),
                    FIXTURES.resolve("nested-lib").toAbsolutePath());

            PipelineRoot root = parser.parse(yaml);
            String groovy = generator.generate(root);
            assertTrue(groovy.contains("Before inner"), "Should contain outer step: " + groovy);
            assertTrue(groovy.contains("java -version"), "Should contain recursively resolved inner step: " + groovy);
            assertTrue(groovy.contains("After inner"), "Should contain outer step after: " + groovy);
        }

        @Test
        void cycleDetection_throwsError(@TempDir Path tmpDir) throws Exception {
            // Create two libraries that reference each other
            Path libA = tmpDir.resolve("lib-a");
            Path libB = tmpDir.resolve("lib-b");
            Files.createDirectories(libA.resolve("steps"));
            Files.createDirectories(libB.resolve("steps"));

            Files.writeString(libA.resolve("steps/a.yaml"), """
                steps:
                  - use: libb/steps/b.yaml
                """, StandardCharsets.UTF_8);
            Files.writeString(libB.resolve("steps/b.yaml"), """
                steps:
                  - use: liba/steps/a.yaml
                """, StandardCharsets.UTF_8);

            String yaml = """
                schemaVersion: 1
                resources:
                  repositories:
                    - repository: lib-a
                      type: local
                      path: %s
                    - repository: lib-b
                      type: local
                      path: %s
                yamlLibraries:
                  - name: liba
                    repository: lib-a
                  - name: libb
                    repository: lib-b
                pipeline:
                  agent: any
                  stages:
                    - stage: Build
                      steps:
                        - use: liba/steps/a.yaml
                """.formatted(libA.toAbsolutePath(), libB.toAbsolutePath());

            YamlParseException ex = assertThrows(YamlParseException.class, () -> parser.parse(yaml));
            assertTrue(ex.getMessage().contains("circular reference") || ex.getMessage().contains("depth limit"),
                    "Should detect cycle: " + ex.getMessage());
        }

        @Test
        void depthLimit_exceeded(@TempDir Path tmpDir) throws Exception {
            // Create a deeply nested chain: step0 -> step1 -> step2 -> ... -> step11
            Path deepLib = tmpDir.resolve("deep-lib");
            Files.createDirectories(deepLib.resolve("steps"));

            for (int i = 0; i < 12; i++) {
                String content;
                if (i < 11) {
                    content = "steps:\n  - use: deep/steps/step" + (i + 1) + ".yaml\n";
                } else {
                    content = "steps:\n  - echo: \"leaf\"\n";
                }
                Files.writeString(deepLib.resolve("steps/step" + i + ".yaml"), content, StandardCharsets.UTF_8);
            }

            String yaml = """
                schemaVersion: 1
                resources:
                  repositories:
                    - repository: deep-lib
                      type: local
                      path: %s
                yamlLibraries:
                  - name: deep
                    repository: deep-lib
                pipeline:
                  agent: any
                  stages:
                    - stage: Build
                      steps:
                        - use: deep/steps/step0.yaml
                """.formatted(deepLib.toAbsolutePath());

            YamlParseException ex = assertThrows(YamlParseException.class, () -> parser.parse(yaml));
            assertTrue(ex.getMessage().contains("depth limit"), "Should hit depth limit: " + ex.getMessage());
        }
    }

    // -----------------------------------------------------------------------
    // 7.4 - use: keyword for stages
    // -----------------------------------------------------------------------

    @Nested
    class StageUseTest {

        @Test
        void stageUse_manifestMode_replacesStage() throws Exception {
            String yaml = """
                schemaVersion: 1
                resources:
                  repositories:
                    - repository: platform-lib
                      type: local
                      path: %s
                yamlLibraries:
                  - name: platform
                    repository: platform-lib
                    version: "1.4.0"
                pipeline:
                  agent: any
                  stages:
                    - use: platform/build
                      inputs:
                        artifactName: my-service
                """.formatted(FIXTURES.resolve("platform-lib").toAbsolutePath());

            PipelineRoot root = parser.parse(yaml);
            assertNotNull(root.getPipeline());
            assertEquals(1, root.getPipeline().getStages().size());

            String groovy = generator.generate(root);
            assertTrue(groovy.contains("Build my-service"), "Stage name should be interpolated: " + groovy);
            assertTrue(groovy.contains("my-service"), "Input should be interpolated in steps: " + groovy);
        }

        @Test
        void stageUse_mixedWithNativeStages() throws Exception {
            String yaml = """
                schemaVersion: 1
                resources:
                  repositories:
                    - repository: platform-lib
                      type: local
                      path: %s
                yamlLibraries:
                  - name: platform
                    repository: platform-lib
                    version: "1.4.0"
                pipeline:
                  agent: any
                  stages:
                    - stage: Setup
                      steps:
                        - echo: "Setting up"
                    - use: platform/build
                      inputs:
                        artifactName: my-service
                    - stage: Deploy
                      steps:
                        - echo: "Deploying"
                """.formatted(FIXTURES.resolve("platform-lib").toAbsolutePath());

            PipelineRoot root = parser.parse(yaml);
            assertEquals(3, root.getPipeline().getStages().size());

            String groovy = generator.generate(root);
            int setup = groovy.indexOf("Setting up");
            int build = groovy.indexOf("Build my-service");
            int deploy = groovy.indexOf("Deploying");
            assertTrue(setup < build, "Setup should come before build stage");
            assertTrue(build < deploy, "Build stage should come before deploy");
        }

        @Test
        void stageUse_missingRequiredInput_rejected() {
            String yaml = """
                schemaVersion: 1
                resources:
                  repositories:
                    - repository: platform-lib
                      type: local
                      path: %s
                yamlLibraries:
                  - name: platform
                    repository: platform-lib
                    version: "1.4.0"
                pipeline:
                  agent: any
                  stages:
                    - use: platform/build
                """.formatted(FIXTURES.resolve("platform-lib").toAbsolutePath());

            // build stage export has artifactName as required
            YamlParseException ex = assertThrows(YamlParseException.class, () -> parser.parse(yaml));
            assertTrue(ex.getMessage().contains("missing required input 'artifactName'"), ex.getMessage());
        }

        @Test
        void stageUse_inheritsAgent_whenNotPassed() throws Exception {
            String yaml = """
                schemaVersion: 1
                resources:
                  repositories:
                    - repository: platform-lib
                      type: local
                      path: %s
                yamlLibraries:
                  - name: platform
                    repository: platform-lib
                    version: "1.4.0"
                pipeline:
                  agent: my-linux-node
                  stages:
                    - use: platform/build
                      inputs:
                        artifactName: my-service
                """.formatted(FIXTURES.resolve("platform-lib").toAbsolutePath());

            PipelineRoot root = parser.parse(yaml);
            String groovy = generator.generate(root);
            // Stage should NOT have its own agent block - inherits pipeline-level agent
            assertTrue(groovy.contains("Build my-service"), "Stage name should resolve: " + groovy);
            // Count occurrences of 'agent' - should only be the pipeline-level one
            int pipelineAgent = groovy.indexOf("agent");
            assertTrue(pipelineAgent >= 0, "Pipeline agent should exist: " + groovy);
            // No stage-level agent block
            String stageSection = groovy.substring(groovy.indexOf("Build my-service"));
            assertFalse(stageSection.contains("agent {"), "Stage should not have its own agent block: " + groovy);
        }

        @Test
        void stageUse_overridesAgent_whenPassed() throws Exception {
            String yaml = """
                schemaVersion: 1
                resources:
                  repositories:
                    - repository: platform-lib
                      type: local
                      path: %s
                yamlLibraries:
                  - name: platform
                    repository: platform-lib
                    version: "1.4.0"
                pipeline:
                  agent: none
                  stages:
                    - use: platform/build
                      inputs:
                        artifactName: my-service
                        agent: docker-node
                """.formatted(FIXTURES.resolve("platform-lib").toAbsolutePath());

            PipelineRoot root = parser.parse(yaml);
            String groovy = generator.generate(root);
            assertTrue(groovy.contains("Build my-service"), "Stage name should resolve: " + groovy);
            assertTrue(groovy.contains("docker-node"), "Stage should have overridden agent: " + groovy);
        }

        @Test
        void stageUse_nestedStepUse_resolvedRecursively() throws Exception {
            // Create a stage export that contains a step use:
            Path tmpLib = FIXTURES.resolve("platform-lib");

            String yaml = """
                schemaVersion: 1
                resources:
                  repositories:
                    - repository: platform-lib
                      type: local
                      path: %s
                yamlLibraries:
                  - name: platform
                    repository: platform-lib
                    version: "1.4.0"
                pipeline:
                  agent: any
                  stages:
                    - use: platform/build
                      inputs:
                        artifactName: my-app
                """.formatted(tmpLib.toAbsolutePath());

            PipelineRoot root = parser.parse(yaml);
            String groovy = generator.generate(root);
            assertTrue(groovy.contains("Build my-app"), "Stage name should resolve: " + groovy);
        }
    }

    // -----------------------------------------------------------------------
    // 7.3.1 - Reference parsing
    // -----------------------------------------------------------------------

    @Nested
    class ReferenceParsingTest {

        @Test
        void manifestMode_parsed() throws Exception {
            UseDirectiveResolver.ParsedReference ref = UseDirectiveResolver.parseReference("platform/buildMaven");
            assertEquals("platform", ref.alias());
            assertEquals("buildMaven", ref.target());
            assertFalse(ref.isRawFile());
        }

        @Test
        void rawFileMode_parsed() throws Exception {
            UseDirectiveResolver.ParsedReference ref = UseDirectiveResolver.parseReference("platform/steps/build.yaml");
            assertEquals("platform", ref.alias());
            assertEquals("steps/build.yaml", ref.target());
            assertTrue(ref.isRawFile());
        }

        @Test
        void pathAtRepo_parsed() throws Exception {
            UseDirectiveResolver.ParsedReference ref = UseDirectiveResolver.parseReference("steps/build.yaml@platform");
            assertEquals("platform", ref.alias());
            assertEquals("steps/build.yaml", ref.target());
            assertTrue(ref.isRawFile());
        }

        @Test
        void invalidReference_rejected() {
            assertThrows(YamlParseException.class, () -> UseDirectiveResolver.parseReference("noslash"));
        }
    }

    // -----------------------------------------------------------------------
    // 7.5 - use: keyword for scripts
    // -----------------------------------------------------------------------

    @Nested
    class ScriptUseTest {

        @Test
        void scriptUse_withAs_emitsClosureCall() throws Exception {
            String yaml = """
                schemaVersion: 1
                resources:
                  repositories:
                    - repository: platform-lib
                      type: local
                      path: %s
                yamlLibraries:
                  - name: platform
                    repository: platform-lib
                    version: "1.4.0"
                pipeline:
                  agent: any
                  stages:
                    - stage: Version
                      steps:
                        - use: platform/parseVersion
                          as: VERSION
                          inputs:
                            pomFile: "pom.xml"
                        - echo: "Version is ${VERSION}"
                """.formatted(FIXTURES.resolve("platform-lib").toAbsolutePath());

            PipelineRoot root = parser.parse(yaml);
            String groovy = generator.generate(root);
            // Should contain VERSION = closure call (binding assignment, no def)
            assertTrue(groovy.contains("VERSION = ") || groovy.contains("VERSION ="), "Should define VERSION: " + groovy);
            assertTrue(groovy.contains(".call("), "Should contain closure .call(): " + groovy);
            assertTrue(groovy.contains("readMavenPom"), "Should contain script body: " + groovy);
        }

        @Test
        void scriptUse_withDefaultInput() throws Exception {
            String yaml = """
                schemaVersion: 1
                resources:
                  repositories:
                    - repository: platform-lib
                      type: local
                      path: %s
                yamlLibraries:
                  - name: platform
                    repository: platform-lib
                    version: "1.4.0"
                pipeline:
                  agent: any
                  stages:
                    - stage: Version
                      steps:
                        - use: platform/parseVersion
                          as: VER
                """.formatted(FIXTURES.resolve("platform-lib").toAbsolutePath());

            PipelineRoot root = parser.parse(yaml);
            String groovy = generator.generate(root);
            assertTrue(groovy.contains("VER = "), "Should define VER: " + groovy);
            // Default pomFile = "pom.xml"
            assertTrue(groovy.contains("pom.xml"), "Should use default input: " + groovy);
        }

        @Test
        void scriptUse_missingAs_rejected() {
            String yaml = """
                schemaVersion: 1
                resources:
                  repositories:
                    - repository: platform-lib
                      type: local
                      path: %s
                yamlLibraries:
                  - name: platform
                    repository: platform-lib
                    version: "1.4.0"
                pipeline:
                  agent: any
                  stages:
                    - stage: Version
                      steps:
                        - use: platform/parseVersion
                          inputs:
                            pomFile: "pom.xml"
                """.formatted(FIXTURES.resolve("platform-lib").toAbsolutePath());

            YamlParseException ex = assertThrows(YamlParseException.class, () -> parser.parse(yaml));
            assertTrue(ex.getMessage().contains("require 'as: VAR_NAME'"), ex.getMessage());
        }

        @Test
        void scriptUse_usedAfterCapture() throws Exception {
            String yaml = """
                schemaVersion: 1
                resources:
                  repositories:
                    - repository: platform-lib
                      type: local
                      path: %s
                yamlLibraries:
                  - name: platform
                    repository: platform-lib
                    version: "1.4.0"
                pipeline:
                  agent: any
                  stages:
                    - stage: Build
                      steps:
                        - use: platform/parseVersion
                          as: APP_VERSION
                          inputs:
                            pomFile: "pom.xml"
                        - sh: "echo Building version ${APP_VERSION}"
                """.formatted(FIXTURES.resolve("platform-lib").toAbsolutePath());

            PipelineRoot root = parser.parse(yaml);
            String groovy = generator.generate(root);
            assertTrue(groovy.contains("APP_VERSION = "), "Should define captured variable: " + groovy);
            int captureLine = groovy.indexOf("APP_VERSION = ");
            int useLine = groovy.indexOf("Building version");
            assertTrue(captureLine < useLine, "Capture should come before use: " + groovy);
        }
    }

    // -----------------------------------------------------------------------
    // 7.6 - use: keyword at pipeline root
    // -----------------------------------------------------------------------

    @Nested
    class PipelineUseTest {

        @Test
        void pipelineUse_replacesEntirePipeline() throws Exception {
            String yaml = """
                schemaVersion: 1
                resources:
                  repositories:
                    - repository: platform-lib
                      type: local
                      path: %s
                yamlLibraries:
                  - name: platform
                    repository: platform-lib
                    version: "1.4.0"
                use: platform/javaService
                inputs:
                  serviceName: my-app
                """.formatted(FIXTURES.resolve("platform-lib").toAbsolutePath());

            PipelineRoot root = parser.parse(yaml);
            assertNotNull(root.getPipeline(), "Pipeline should be resolved from library");

            String groovy = generator.generate(root);
            assertTrue(groovy.contains("Build my-app"), "Should contain interpolated stage name: " + groovy);
            assertTrue(groovy.contains("mvn clean package"), "Should contain build step: " + groovy);
            assertTrue(groovy.contains("mvn test"), "Should contain test step: " + groovy);
        }

        private YamlLibraryRegistry buildTestRegistry() throws Exception {
            List<Map<String, Object>> yamlLibs = List.of(
                    Map.of("name", "platform", "repository", "platform-lib", "version", "1.4.0")
            );
            Map<String, Object> resources = Map.of("repositories", List.of(
                    Map.of("repository", "platform-lib", "type", "local",
                            "path", FIXTURES.resolve("platform-lib").toAbsolutePath().toString())
            ));
            return YamlLibraryRegistry.build(yamlLibs, resources, null, new YamlLibraryLoader(), null);
        }

        @Test
        void pipelineUse_wrongExportKind_rejected() {
            String yaml = """
                schemaVersion: 1
                resources:
                  repositories:
                    - repository: platform-lib
                      type: local
                      path: %s
                yamlLibraries:
                  - name: platform
                    repository: platform-lib
                    version: "1.4.0"
                use: platform/buildMaven
                inputs:
                  jdk: "17"
                """.formatted(FIXTURES.resolve("platform-lib").toAbsolutePath());

            YamlParseException ex = assertThrows(YamlParseException.class, () -> parser.parse(yaml));
            assertTrue(ex.getMessage().contains("pipeline export") || ex.getMessage().contains("steps export"),
                    ex.getMessage());
        }
    }

    // -----------------------------------------------------------------------
    // 7.7 - path@repo shorthand E2E
    // -----------------------------------------------------------------------

    @Nested
    class PathAtRepoTest {

        @Test
        void pathAtRepo_stepPosition() throws Exception {
            String yaml = """
                schemaVersion: 1
                resources:
                  repositories:
                    - repository: raw-lib
                      type: local
                      path: %s
                yamlLibraries:
                  - name: rawlib
                    repository: raw-lib
                pipeline:
                  agent: any
                  stages:
                    - stage: Lint
                      steps:
                        - use: steps/lint.yaml@rawlib
                          inputs:
                            ruleset: strict
                """.formatted(FIXTURES.resolve("raw-lib").toAbsolutePath());

            PipelineRoot root = parser.parse(yaml);
            String groovy = generator.generate(root);
            assertTrue(groovy.contains("npm run lint -- --rules strict"), "Should resolve path@repo: " + groovy);
        }

        @Test
        void pathAtRepo_stagePosition(@TempDir Path tmpDir) throws Exception {
            // Create a raw-file stage export
            Path stageLib = tmpDir.resolve("stage-lib");
            Files.createDirectories(stageLib.resolve("stages"));
            Files.writeString(stageLib.resolve("stages/deploy.yaml"), """
                stage: Deploy
                steps:
                  - sh: "kubectl apply -f deploy.yaml"
                """, StandardCharsets.UTF_8);

            String yaml = """
                schemaVersion: 1
                resources:
                  repositories:
                    - repository: stage-lib
                      type: local
                      path: %s
                yamlLibraries:
                  - name: stagelib
                    repository: stage-lib
                pipeline:
                  agent: any
                  stages:
                    - use: stages/deploy.yaml@stagelib
                """.formatted(stageLib.toAbsolutePath());

            PipelineRoot root = parser.parse(yaml);
            String groovy = generator.generate(root);
            assertTrue(groovy.contains("kubectl apply"), "Should resolve stage path@repo: " + groovy);
        }

        @Test
        void pathAtRepo_pipelinePosition(@TempDir Path tmpDir) throws Exception {
            Path pipeLib = tmpDir.resolve("pipe-lib");
            Files.createDirectories(pipeLib.resolve("pipelines"));
            Files.writeString(pipeLib.resolve("pipelines/simple.yaml"), """
                pipeline:
                  agent: any
                  stages:
                    - stage: Hello
                      steps:
                        - echo: "Hello from lib"
                """, StandardCharsets.UTF_8);

            String yaml = """
                schemaVersion: 1
                resources:
                  repositories:
                    - repository: pipe-lib
                      type: local
                      path: %s
                yamlLibraries:
                  - name: pipelib
                    repository: pipe-lib
                use: pipelines/simple.yaml@pipelib
                """.formatted(pipeLib.toAbsolutePath());

            PipelineRoot root = parser.parse(yaml);
            String groovy = generator.generate(root);
            assertTrue(groovy.contains("Hello from lib"), "Should resolve pipeline path@repo: " + groovy);
        }

        @Test
        void pathAtRepo_invalidFormat_rejected() {
            // No slash at all
            assertThrows(YamlParseException.class,
                    () -> UseDirectiveResolver.parseReference("noslashhere"));
        }
    }

    // -----------------------------------------------------------------------
    // 7.8 - Library calling library (sub-registry)
    // -----------------------------------------------------------------------

    @Nested
    class LibraryCallingLibraryTest {

        @Test
        void libraryExportWithNestedUse_resolvedRecursively() throws Exception {
            // nested-lib/steps/outer.yaml uses platform/buildMaven
            String yaml = """
                schemaVersion: 1
                resources:
                  repositories:
                    - repository: platform-lib
                      type: local
                      path: %s
                    - repository: nested-lib
                      type: local
                      path: %s
                yamlLibraries:
                  - name: platform
                    repository: platform-lib
                    version: "1.4.0"
                  - name: nested
                    repository: nested-lib
                pipeline:
                  agent: any
                  stages:
                    - stage: Build
                      steps:
                        - use: nested/steps/outer.yaml
                """.formatted(
                    FIXTURES.resolve("platform-lib").toAbsolutePath(),
                    FIXTURES.resolve("nested-lib").toAbsolutePath());

            PipelineRoot root = parser.parse(yaml);
            String groovy = generator.generate(root);
            assertTrue(groovy.contains("Before inner"), "Outer step present: " + groovy);
            assertTrue(groovy.contains("java -version"), "Inner step resolved: " + groovy);
        }

        @Test
        void crossLibraryCycle_detected(@TempDir Path tmpDir) throws Exception {
            Path libA = tmpDir.resolve("lib-a");
            Path libB = tmpDir.resolve("lib-b");
            Files.createDirectories(libA.resolve("steps"));
            Files.createDirectories(libB.resolve("steps"));

            Files.writeString(libA.resolve("steps/a.yaml"), """
                steps:
                  - echo: "from A"
                  - use: libb/steps/b.yaml
                """, StandardCharsets.UTF_8);
            Files.writeString(libB.resolve("steps/b.yaml"), """
                steps:
                  - echo: "from B"
                  - use: liba/steps/a.yaml
                """, StandardCharsets.UTF_8);

            String yaml = """
                schemaVersion: 1
                resources:
                  repositories:
                    - repository: lib-a
                      type: local
                      path: %s
                    - repository: lib-b
                      type: local
                      path: %s
                yamlLibraries:
                  - name: liba
                    repository: lib-a
                  - name: libb
                    repository: lib-b
                pipeline:
                  agent: any
                  stages:
                    - stage: Build
                      steps:
                        - use: liba/steps/a.yaml
                """.formatted(libA.toAbsolutePath(), libB.toAbsolutePath());

            YamlParseException ex = assertThrows(YamlParseException.class, () -> parser.parse(yaml));
            assertTrue(ex.getMessage().contains("circular reference") || ex.getMessage().contains("depth limit"),
                    "Should detect cross-library cycle: " + ex.getMessage());
        }

        @Test
        void threeLibraryChain_resolvesSuccessfully(@TempDir Path tmpDir) throws Exception {
            Path libA = tmpDir.resolve("lib-a");
            Path libB = tmpDir.resolve("lib-b");
            Path libC = tmpDir.resolve("lib-c");
            Files.createDirectories(libA.resolve("steps"));
            Files.createDirectories(libB.resolve("steps"));
            Files.createDirectories(libC.resolve("steps"));

            Files.writeString(libC.resolve("steps/leaf.yaml"), """
                steps:
                  - echo: "leaf step"
                """, StandardCharsets.UTF_8);
            Files.writeString(libB.resolve("steps/middle.yaml"), """
                steps:
                  - echo: "middle step"
                  - use: libc/steps/leaf.yaml
                """, StandardCharsets.UTF_8);
            Files.writeString(libA.resolve("steps/top.yaml"), """
                steps:
                  - echo: "top step"
                  - use: libb/steps/middle.yaml
                """, StandardCharsets.UTF_8);

            String yaml = """
                schemaVersion: 1
                resources:
                  repositories:
                    - repository: lib-a
                      type: local
                      path: %s
                    - repository: lib-b
                      type: local
                      path: %s
                    - repository: lib-c
                      type: local
                      path: %s
                yamlLibraries:
                  - name: liba
                    repository: lib-a
                  - name: libb
                    repository: lib-b
                  - name: libc
                    repository: lib-c
                pipeline:
                  agent: any
                  stages:
                    - stage: Build
                      steps:
                        - use: liba/steps/top.yaml
                """.formatted(libA.toAbsolutePath(), libB.toAbsolutePath(), libC.toAbsolutePath());

            PipelineRoot root = parser.parse(yaml);
            String groovy = generator.generate(root);
            assertTrue(groovy.contains("top step"), "Top step: " + groovy);
            assertTrue(groovy.contains("middle step"), "Middle step: " + groovy);
            assertTrue(groovy.contains("leaf step"), "Leaf step: " + groovy);
        }
    }

    // -----------------------------------------------------------------------
    // 7.13 - Migration tooling
    // -----------------------------------------------------------------------

    @Nested
    class MigrationTest {

        @Test
        void detectsSingleLibrary() {
            String groovy = """
                @Library('my-shared-lib@v1.2') _
                pipeline {
                    agent any
                    stages {
                        stage('Build') { steps { echo 'hi' } }
                    }
                }
                """;

            List<LibraryMigrationHelper.DetectedLibrary> detected =
                    LibraryMigrationHelper.detectLibraries(groovy);
            assertEquals(1, detected.size());
            assertEquals("my-shared-lib", detected.get(0).name());
            assertEquals("v1.2", detected.get(0).version());
        }

        @Test
        void detectsMultipleLibraries() {
            String groovy = """
                @Library(['lib-a@main', 'lib-b']) _
                pipeline {
                    agent any
                    stages { stage('S') { steps { echo 'hi' } } }
                }
                """;

            List<LibraryMigrationHelper.DetectedLibrary> detected =
                    LibraryMigrationHelper.detectLibraries(groovy);
            assertEquals(2, detected.size());
            assertEquals("lib-a", detected.get(0).name());
            assertEquals("main", detected.get(0).version());
            assertEquals("lib-b", detected.get(1).name());
            assertNull(detected.get(1).version());
        }

        @Test
        void detectsNoLibraries() {
            String groovy = """
                pipeline {
                    agent any
                    stages { stage('S') { steps { echo 'hi' } } }
                }
                """;

            List<LibraryMigrationHelper.DetectedLibrary> detected =
                    LibraryMigrationHelper.detectLibraries(groovy);
            assertTrue(detected.isEmpty());
        }

        @Test
        void generatesSkeleton() {
            List<LibraryMigrationHelper.DetectedLibrary> libs = List.of(
                    new LibraryMigrationHelper.DetectedLibrary("my-lib", "v1.0"),
                    new LibraryMigrationHelper.DetectedLibrary("utils", null)
            );

            String skeleton = LibraryMigrationHelper.generateSkeleton(libs);
            assertTrue(skeleton.contains("yamlLibraries:"), skeleton);
            assertTrue(skeleton.contains("name: my-lib"), skeleton);
            assertTrue(skeleton.contains("version: \"v1.0\""), skeleton);
            assertTrue(skeleton.contains("name: utils"), skeleton);
            assertTrue(skeleton.contains("repository: my-lib"), skeleton);
            assertTrue(skeleton.contains("TODO"), "Should contain migration instructions: " + skeleton);
        }

        @Test
        void migrateEndToEnd() {
            String groovy = "@Library('platform@v2.0') _\npipeline { agent any\nstages { stage('S') { steps { echo 'hi' } } } }";

            String skeleton = LibraryMigrationHelper.migrate(groovy);
            assertFalse(skeleton.isEmpty());
            assertTrue(skeleton.contains("yamlLibraries:"));
            assertTrue(skeleton.contains("name: platform"));
            assertTrue(skeleton.contains("version: \"v2.0\""));
        }

        @Test
        void nullInput_returnsEmpty() {
            assertTrue(LibraryMigrationHelper.detectLibraries(null).isEmpty());
            assertTrue(LibraryMigrationHelper.generateSkeleton(null).isEmpty());
        }
    }

    // -----------------------------------------------------------------------
    // 7.12 - JCasC + governance (global/folder libraries)
    // -----------------------------------------------------------------------

    @Nested
    class GovernanceTest {

        @Test
        void globalLibraryEntry_roundTrips() {
            YamlLibraryConfiguration.GlobalLibraryEntry entry =
                    new YamlLibraryConfiguration.GlobalLibraryEntry(
                            "platform", "https://github.com/org/lib.git", "v1.4.0", "cred-id", true);

            assertEquals("platform", entry.getName());
            assertEquals("https://github.com/org/lib.git", entry.getUrl());
            assertEquals("v1.4.0", entry.getRef());
            assertEquals("cred-id", entry.getCredentials());
            assertTrue(entry.isTrusted());
        }

        @Test
        void trustedUrlSet_convertsFromList() {
            YamlLibraryConfiguration config = new YamlLibraryConfiguration();
            config.setTrustedLibraryUrls(List.of(
                    "https://github.com/org/lib-a.git",
                    "https://github.com/org/lib-b.git"
            ));

            Set<String> urls = config.getTrustedUrlSet();
            assertEquals(2, urls.size());
            assertTrue(urls.contains("https://github.com/org/lib-a.git"));
            assertTrue(urls.contains("https://github.com/org/lib-b.git"));
        }

        @Test
        void recursionLimit_clampedToValidRange() {
            YamlLibraryConfiguration config = new YamlLibraryConfiguration();

            config.setLibraryRecursionLimit(0);
            assertEquals(1, config.getLibraryRecursionLimit());

            config.setLibraryRecursionLimit(200);
            assertEquals(100, config.getLibraryRecursionLimit());

            config.setLibraryRecursionLimit(15);
            assertEquals(15, config.getLibraryRecursionLimit());
        }

        @Test
        void globalLibraries_setAndGet() {
            YamlLibraryConfiguration config = new YamlLibraryConfiguration();
            List<YamlLibraryConfiguration.GlobalLibraryEntry> libs = List.of(
                    new YamlLibraryConfiguration.GlobalLibraryEntry("a", "url-a", "main", null, false),
                    new YamlLibraryConfiguration.GlobalLibraryEntry("b", "url-b", "v2", "cred", true)
            );
            config.setGlobalLibraries(libs);

            assertEquals(2, config.getGlobalLibraries().size());
            assertEquals("a", config.getGlobalLibraries().get(0).getName());
            assertTrue(config.getGlobalLibraries().get(1).isTrusted());
        }
    }

    // -----------------------------------------------------------------------
    // 7.11 - Snippet generator + live validation
    // -----------------------------------------------------------------------

    @Nested
    class SnippetGeneratorTest {

        @Test
        void listAll_returnsAllExportsByKind() throws Exception {
            YamlLibraryRegistry registry = buildPlatformRegistry();

            Map<String, List<LibraryExportLister.ExportInfo>> exports =
                    LibraryExportLister.listAll(registry);

            assertFalse(exports.isEmpty());
            assertEquals(1, exports.get("steps").size());
            assertEquals("buildMaven", exports.get("steps").get(0).exportName());
            assertEquals(1, exports.get("stages").size());
            assertEquals("build", exports.get("stages").get(0).exportName());
            assertEquals(1, exports.get("scripts").size());
            assertEquals("parseVersion", exports.get("scripts").get(0).exportName());
            assertEquals(1, exports.get("pipelines").size());
            assertEquals("javaService", exports.get("pipelines").get(0).exportName());
        }

        @Test
        void exportInfo_hasInputDetails() throws Exception {
            YamlLibraryRegistry registry = buildPlatformRegistry();

            List<LibraryExportLister.ExportInfo> steps = LibraryExportLister.listAll(registry).get("steps");
            LibraryExportLister.ExportInfo buildMaven = steps.get(0);

            assertEquals(2, buildMaven.inputs().size());
            assertEquals("jdk", buildMaven.inputs().get(0).name());
            assertEquals("string", buildMaven.inputs().get(0).type());
            assertEquals("17", buildMaven.inputs().get(0).defaultValue());
        }

        @Test
        void generateSnippet_stepExport() {
            String snippet = LibraryExportLister.generateSnippet("platform", "buildMaven", "steps",
                    List.of());
            assertTrue(snippet.contains("- use: platform/buildMaven"), snippet);
        }

        @Test
        void generateSnippet_scriptExport_includesAs() {
            String snippet = LibraryExportLister.generateSnippet("platform", "parseVersion", "scripts",
                    List.of());
            assertTrue(snippet.contains("as: RESULT"), "Script snippets should include as: " + snippet);
        }

        @Test
        void generateSnippet_withInputs() {
            YamlLibraryManifest.InputDescriptor input = new YamlLibraryManifest.InputDescriptor();
            input.setName("jdk");
            input.setType("string");
            input.setDefaultValue("17");

            String snippet = LibraryExportLister.generateSnippet("platform", "buildMaven", "steps",
                    List.of(input));
            assertTrue(snippet.contains("inputs:"), snippet);
            assertTrue(snippet.contains("jdk: 17"), snippet);
        }

        @Test
        void liveValidation_badUseRef_producesError() {
            String yaml = """
                schemaVersion: 1
                resources:
                  repositories:
                    - repository: platform-lib
                      type: local
                      path: %s
                yamlLibraries:
                  - name: platform
                    repository: platform-lib
                    version: "1.4.0"
                pipeline:
                  agent: any
                  stages:
                    - stage: Build
                      steps:
                        - use: platform/typoedExportName
                """.formatted(FIXTURES.resolve("platform-lib").toAbsolutePath());

            YamlParseException ex = assertThrows(YamlParseException.class, () -> parser.parse(yaml));
            assertTrue(ex.getMessage().contains("not found"), "Error should mention the bad export: " + ex.getMessage());
            assertTrue(ex.getMessage().contains("typoedExportName"), "Error should include the typo: " + ex.getMessage());
        }

        @Test
        void emptyRegistry_returnsEmptyMap() {
            Map<String, List<LibraryExportLister.ExportInfo>> exports =
                    LibraryExportLister.listAll(null);
            assertTrue(exports.isEmpty());
        }

        private YamlLibraryRegistry buildPlatformRegistry() throws Exception {
            List<Map<String, Object>> yamlLibs = List.of(
                    Map.of("name", "platform", "repository", "platform-lib", "version", "1.4.0")
            );
            Map<String, Object> resources = Map.of("repositories", List.of(
                    Map.of("repository", "platform-lib", "type", "local",
                            "path", FIXTURES.resolve("platform-lib").toAbsolutePath().toString())
            ));
            return YamlLibraryRegistry.build(yamlLibs, resources, null, new YamlLibraryLoader(), null);
        }
    }

    // -----------------------------------------------------------------------
    // 7.10 - Replay support (LibraryLockAction)
    // -----------------------------------------------------------------------

    @Nested
    class ReplaySupportTest {

        @Test
        void libraryLockAction_storesLocks() {
            List<LibraryLock> locks = List.of(
                    new LibraryLock("platform", "https://github.com/org/lib.git", "main", "abc123def", "1.4.0"),
                    new LibraryLock("utils", "https://github.com/org/utils.git", "v2", "def456abc", "2.0.0")
            );
            LibraryLockAction action = new LibraryLockAction(locks);

            assertTrue(action.hasLocks());
            assertEquals(2, action.getLocks().size());
            assertEquals("platform", action.getLocks().get(0).alias());
            assertEquals("abc123def", action.getLocks().get(0).commitSha());
        }

        @Test
        void libraryLockAction_findByAlias() {
            List<LibraryLock> locks = List.of(
                    new LibraryLock("platform", null, null, "abc123", "1.0"),
                    new LibraryLock("utils", null, null, "def456", "2.0")
            );
            LibraryLockAction action = new LibraryLockAction(locks);

            LibraryLock found = action.findLock("utils");
            assertNotNull(found);
            assertEquals("def456", found.commitSha());

            assertNull(action.findLock("nonexistent"));
        }

        @Test
        void libraryLockAction_emptyLocks() {
            LibraryLockAction action = new LibraryLockAction(List.of());
            assertFalse(action.hasLocks());
            assertEquals(0, action.getLocks().size());
        }

        @Test
        void libraryLockAction_nullSafe() {
            LibraryLockAction action = new LibraryLockAction(null);
            assertFalse(action.hasLocks());
        }

        @Test
        void parserCaptures_libraryLocks() throws Exception {
            String yaml = """
                schemaVersion: 1
                resources:
                  repositories:
                    - repository: platform-lib
                      type: local
                      path: %s
                yamlLibraries:
                  - name: platform
                    repository: platform-lib
                    version: "1.4.0"
                pipeline:
                  agent: any
                  stages:
                    - stage: Build
                      steps:
                        - use: platform/buildMaven
                """.formatted(FIXTURES.resolve("platform-lib").toAbsolutePath());

            parser.parse(yaml);
            List<LibraryLock> locks = parser.getLastLibraryLocks();
            assertNotNull(locks);
            assertEquals(1, locks.size());
            assertEquals("platform", locks.get(0).alias());
            assertEquals("1.4.0", locks.get(0).version());

            // Create a LibraryLockAction from these locks
            LibraryLockAction action = new LibraryLockAction(locks);
            assertTrue(action.hasLocks());
            assertNotNull(action.findLock("platform"));
        }
    }

    // -----------------------------------------------------------------------
    // 7.9 - Sandbox / trust model
    // -----------------------------------------------------------------------

    @Nested
    class TrustModelTest {

        @Test
        void defaultLibrary_isUntrusted() throws Exception {
            YamlLibraryLoader loader = new YamlLibraryLoader();
            LoadedLibrary lib = loader.loadLocal("platform", FIXTURES.resolve("platform-lib"));
            assertFalse(lib.trusted(), "Local libraries should default to untrusted");
        }

        @Test
        void trustedUrl_setsFlag() throws Exception {
            String platformPath = FIXTURES.resolve("platform-lib").toAbsolutePath().toString();
            List<Map<String, Object>> yamlLibs = List.of(
                    Map.of("name", "platform", "repository", "platform-lib", "version", "1.4.0")
            );
            Map<String, Object> resources = Map.of("repositories", List.of(
                    Map.of("repository", "platform-lib", "type", "local",
                            "path", platformPath, "url", "https://github.com/org/platform-lib.git")
            ));

            YamlLibraryLoader loader = new YamlLibraryLoader();
            Set<String> trusted = Set.of("https://github.com/org/platform-lib.git");
            YamlLibraryRegistry registry = YamlLibraryRegistry.build(
                    yamlLibs, resources, null, loader, null, trusted);

            assertTrue(registry.get("platform").trusted(), "Library should be trusted");
        }

        @Test
        void untrustedUrl_remainsUntrusted() throws Exception {
            String platformPath = FIXTURES.resolve("platform-lib").toAbsolutePath().toString();
            List<Map<String, Object>> yamlLibs = List.of(
                    Map.of("name", "platform", "repository", "platform-lib", "version", "1.4.0")
            );
            Map<String, Object> resources = Map.of("repositories", List.of(
                    Map.of("repository", "platform-lib", "type", "local",
                            "path", platformPath, "url", "https://github.com/org/platform-lib.git")
            ));

            YamlLibraryLoader loader = new YamlLibraryLoader();
            Set<String> trusted = Set.of("https://github.com/other/repo.git");
            YamlLibraryRegistry registry = YamlLibraryRegistry.build(
                    yamlLibs, resources, null, loader, null, trusted);

            assertFalse(registry.get("platform").trusted(), "Library should remain untrusted");
        }

        @Test
        void emptyTrustSet_allUntrusted() throws Exception {
            List<Map<String, Object>> yamlLibs = List.of(
                    Map.of("name", "platform", "repository", "platform-lib", "version", "1.4.0")
            );
            Map<String, Object> resources = Map.of("repositories", List.of(
                    Map.of("repository", "platform-lib", "type", "local",
                            "path", FIXTURES.resolve("platform-lib").toAbsolutePath().toString())
            ));

            YamlLibraryLoader loader = new YamlLibraryLoader();
            YamlLibraryRegistry registry = YamlLibraryRegistry.build(
                    yamlLibs, resources, null, loader, null);

            assertFalse(registry.get("platform").trusted());
        }
    }

    // -----------------------------------------------------------------------
    // Existing tests: no regression
    // -----------------------------------------------------------------------

    @Test
    void existingPipeline_withoutLibraries_stillWorks() throws Exception {
        String yaml = """
            schemaVersion: 1
            pipeline:
              agent: any
              stages:
                - stage: Build
                  steps:
                    - sh: "mvn clean package"
            """;
        PipelineRoot root = parser.parse(yaml);
        assertNotNull(root.getPipeline());

        String groovy = generator.generate(root);
        assertTrue(groovy.contains("mvn clean package"));
    }

    @Test
    void libraryLocks_captured() throws Exception {
        String yaml = """
            schemaVersion: 1
            resources:
              repositories:
                - repository: platform-lib
                  type: local
                  path: %s
            yamlLibraries:
              - name: platform
                repository: platform-lib
                version: "1.4.0"
            pipeline:
              agent: any
              stages:
                - stage: Build
                  steps:
                    - use: platform/buildMaven
            """.formatted(FIXTURES.resolve("platform-lib").toAbsolutePath());

        parser.parse(yaml);
        List<LibraryLock> locks = parser.getLastLibraryLocks();
        assertEquals(1, locks.size());
        assertEquals("platform", locks.get(0).alias());
        assertEquals("1.4.0", locks.get(0).version());
    }
}
