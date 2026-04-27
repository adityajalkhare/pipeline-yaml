package io.jenkins.plugins.pipeline.yaml.converter;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.stream.Stream;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Phase 2 step 2.0 commit C2: parity contract.
 *
 * <p>For each curated multi-line declarative fixture, asserts that converting
 * via the legacy line-and-indent parser produces byte-identical YAML to the new
 * AST-based parser. The IR shapes are similar but not always character-identical
 * (e.g. different leaf-line trimming) - the contract that actually matters is
 * the downstream YAML output, since that's what users see.
 *
 * <p>Curated subset (~10 fixtures) runs on standard {@code mvn test}. Full
 * 246-file corpus parity is C4's gate, run via {@code -DmanualRoundTrip=true}.
 *
 * <p><b>Adding a fixture:</b> append to {@link #fixtures()}. Keep each fixture
 * minimal - one structural feature per case (agent, stages, environment, etc.)
 * - so a parity failure points at the specific AST walker bug.
 */
class AstParserParityTest {

    private String previousValue;

    @BeforeEach
    void rememberProperty() {
        previousValue = System.getProperty(GroovyToYamlConverter.FORWARD_PARSER_PROP);
    }

    @AfterEach
    void restoreProperty() {
        if (previousValue == null) {
            System.clearProperty(GroovyToYamlConverter.FORWARD_PARSER_PROP);
        } else {
            System.setProperty(GroovyToYamlConverter.FORWARD_PARSER_PROP, previousValue);
        }
    }

    private String convertWith(String parser, String groovy) {
        System.setProperty(GroovyToYamlConverter.FORWARD_PARSER_PROP, parser);
        try {
            return GroovyToYamlConverter.convert(groovy);
        } finally {
            // restore in @AfterEach
        }
    }

    @ParameterizedTest(name = "[{index}] {0}")
    @MethodSource("fixtures")
    void astParityWithLegacy(String name, String groovy) {
        String legacy = convertWith("legacy", groovy);
        String ast = convertWith("ast", groovy);
        assertEquals(legacy, ast,
                "Parser parity broken for fixture '" + name + "'.\n"
                        + "--- LEGACY ---\n" + legacy
                        + "--- AST ---\n" + ast);
    }

    static Stream<Arguments> fixtures() {
        return Stream.of(
                Arguments.of("minimal-agent-any", """
                        pipeline {
                          agent any
                          stages {
                            stage('A') {
                              steps {
                                echo 'hello'
                              }
                            }
                          }
                        }
                        """),
                Arguments.of("two-sequential-stages", """
                        pipeline {
                          agent any
                          stages {
                            stage('Build') {
                              steps {
                                sh 'make'
                              }
                            }
                            stage('Test') {
                              steps {
                                sh 'make test'
                              }
                            }
                          }
                        }
                        """),
                Arguments.of("environment-block", """
                        pipeline {
                          agent any
                          environment {
                            FOO = 'bar'
                            BAZ = 'qux'
                          }
                          stages {
                            stage('A') {
                              steps {
                                echo 'x'
                              }
                            }
                          }
                        }
                        """),
                Arguments.of("multiple-steps-in-stage", """
                        pipeline {
                          agent any
                          stages {
                            stage('Build') {
                              steps {
                                echo 'one'
                                echo 'two'
                                sh 'make'
                              }
                            }
                          }
                        }
                        """),
                Arguments.of("post-section", """
                        pipeline {
                          agent any
                          stages {
                            stage('A') {
                              steps {
                                echo 'x'
                              }
                            }
                          }
                          post {
                            always {
                              echo 'done'
                            }
                          }
                        }
                        """),
                Arguments.of("agent-label", """
                        pipeline {
                          agent {
                            label 'linux'
                          }
                          stages {
                            stage('A') {
                              steps {
                                echo 'x'
                              }
                            }
                          }
                        }
                        """),
                Arguments.of("options-block", """
                        pipeline {
                          agent any
                          options {
                            timeout(time: 10, unit: 'MINUTES')
                          }
                          stages {
                            stage('A') {
                              steps {
                                echo 'x'
                              }
                            }
                          }
                        }
                        """),
                Arguments.of("when-condition", """
                        pipeline {
                          agent any
                          stages {
                            stage('Deploy') {
                              when {
                                branch 'main'
                              }
                              steps {
                                echo 'deploying'
                              }
                            }
                          }
                        }
                        """)
                // C3.5 NOTE: heredoc parity (`sh '''...'''`, podTemplate yaml) is
                // tracked under GAP-AST-LEAF-INDENT-LOSS. The C3.5 fix preserves
                // continuation-line content (vs. trimming each line), so semantic
                // information is no longer lost. However, byte-identical parity
                // with the legacy parser's heredoc output requires aligning the
                // downstream YAML `|` block-scalar indent calculation, which
                // is downstream of the parser. NOT included in the curated parity
                // gate yet; will be revisited as part of the C4 corpus run.
        );
    }
}
