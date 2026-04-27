package io.jenkins.plugins.pipeline.yaml.converter;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.jenkins.plugins.pipeline.yaml.definition.YamlParser;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/**
 * Regression tests for the C4-corpus reverse-failure clusters identified by
 * {@code AstParserRatioTest}. Each test reproduces a representative real-world
 * Groovy input, runs it through the AST forward parser, and asserts that the
 * resulting YAML round-trips through {@link YamlParser} without throwing.
 *
 * <p><b>Cluster 6 (14 corpus files):</b> {@code Cannot coerce empty String to
 * EnvironmentWhen}. Triggered by stage-level
 * {@code when { anyOf { environment name: 'X', value: 'Y' } }}. Indentation
 * arithmetic in {@code convertWhenLine} placed nested keys at sibling depth
 * to {@code environment:}, producing
 * {@code - {environment: null, name: X, value: Y}} instead of the expected
 * {@code - environment: {name: X, value: Y}}.
 */
class AstClusterFixesTest {

    @AfterEach
    void clearParserFlag() {
        System.clearProperty(GroovyToYamlConverter.FORWARD_PARSER_PROP);
    }

    @Test
    void cluster6_anyOfEnvironment_roundTripsThroughModel() {
        // Verbatim shape from a representative real-world Jenkinsfile (anonymised).
        String groovy = """
                pipeline {
                  agent any
                  stages {
                    stage('Test') {
                      when {
                        anyOf {
                          environment name: 'ENABLE_DEPLOY_TO_TEST_ENV', value: 'true'
                          environment name: 'ENABLE_E2E_TEST', value: 'true'
                        }
                      }
                      steps {
                        echo 'gated'
                      }
                    }
                  }
                }
                """;

        System.setProperty(GroovyToYamlConverter.FORWARD_PARSER_PROP, "ast");
        String yaml = GroovyToYamlConverter.convert(groovy);
        String full = yaml.contains("schemaVersion:") ? yaml : "schemaVersion: 1\n" + yaml;

        // Must not throw - regression check for cluster 6.
        assertDoesNotThrow(() -> new YamlParser().parse(full),
                "Cluster 6: AST-emitted YAML must round-trip through model.\n--- yaml ---\n" + full);

        // And the generated YAML must contain the structurally correct nesting,
        // not the broken sibling-keys form.
        assertTrue(
                yaml.contains("- environment:"),
                "Expected `- environment:` list-item, got:\n" + yaml);
    }

    @Test
    void cluster6_topLevelEnvironment_stillWorks() {
        // Ensure the asList=false (top-level when, not under anyOf/allOf) path
        // is unaffected by the asList=true fix.
        String groovy = """
                pipeline {
                  agent any
                  stages {
                    stage('Test') {
                      when {
                        environment name: 'BRANCH', value: 'main'
                      }
                      steps {
                        echo 'gated'
                      }
                    }
                  }
                }
                """;

        System.setProperty(GroovyToYamlConverter.FORWARD_PARSER_PROP, "ast");
        String yaml = GroovyToYamlConverter.convert(groovy);
        String full = yaml.contains("schemaVersion:") ? yaml : "schemaVersion: 1\n" + yaml;
        assertDoesNotThrow(() -> new YamlParser().parse(full),
                "Top-level when.environment must round-trip:\n--- yaml ---\n" + full);
    }

    @Test
    void cluster6_equalsInsideAnyOf_alsoRoundTrips() {
        // The same indentation bug affects `equals actual: X, expected: Y`
        // when nested under anyOf/allOf. Same fix should cover it.
        String groovy = """
                pipeline {
                  agent any
                  stages {
                    stage('Test') {
                      when {
                        anyOf {
                          equals actual: env.BRANCH, expected: 'main'
                          equals actual: env.BRANCH, expected: 'develop'
                        }
                      }
                      steps {
                        echo 'gated'
                      }
                    }
                  }
                }
                """;

        System.setProperty(GroovyToYamlConverter.FORWARD_PARSER_PROP, "ast");
        String yaml = GroovyToYamlConverter.convert(groovy);
        String full = yaml.contains("schemaVersion:") ? yaml : "schemaVersion: 1\n" + yaml;
        assertDoesNotThrow(() -> new YamlParser().parse(full),
                "Cluster 6 (equals variant) must round-trip:\n--- yaml ---\n" + full);
    }

    @Test
    void stageHeader_withSpaceBeforeParen_extractsName() {
        // Real-world Groovy permits whitespace between `stage` and `(`, and
        // between `(` and the quoted name. PAT_STAGE_HEADER previously required
        // tight `stage('Name')` form; with the AST parser surfacing the verbatim
        // header, `stage ("Name")` and `stage( "Name" )` fell through to the
        // bare-header fallback and emitted YAML like
        //     - stage: "stage (\"Name\")"
        // (a literal call expression as the stage name). Verified against a
        // representative real-world Jenkinsfile: 9 input
        // stages produced 6 YAML stages with 2 of them mis-named.
        String groovy = """
                pipeline {
                  agent any
                  stages {
                    stage ("TEST environment stages with Lock") {
                      steps { echo 'a' }
                    }
                    stage( 'tight' ) {
                      steps { echo 'b' }
                    }
                    stage   (   "very loose"   )   {
                      steps { echo 'c' }
                    }
                  }
                }
                """;
        System.setProperty(GroovyToYamlConverter.FORWARD_PARSER_PROP, "ast");
        String yaml = GroovyToYamlConverter.convert(groovy);
        assertTrue(yaml.contains("- stage: TEST environment stages with Lock"),
                "Expected `- stage: TEST environment stages with Lock`, got:\n" + yaml);
        assertTrue(yaml.contains("- stage: tight"),
                "Expected `- stage: tight`, got:\n" + yaml);
        assertTrue(yaml.contains("- stage: very loose"),
                "Expected `- stage: very loose`, got:\n" + yaml);
    }

    /**
     * <b>Cluster 3 (5 corpus files):</b> {@code A step must be a YAML map with
     * exactly one key. Got: "dir(\"path\"){deleteDir()}"}. Triggered when the
     * user writes the entire {@code dir() { body }} call on one line with no
     * spaces around the braces. AST correctly walks it as MCE+closure but the
     * downstream emitter receives a Block with header
     * {@code dir("environments/${params.env}/.terraform")} — the YAML stage
     * step path then fails because... (TBD: this test surfaces the exact mode).
     */
    @Test
    void cluster3_inlineDirStep_roundTripsThroughModel() {
        String groovy = """
                pipeline {
                  agent any
                  stages {
                    stage('Cleanup') {
                      steps {
                        dir("environments/${'$'}{params.env}/.terraform"){deleteDir()}
                        dir("environments/${'$'}{params.env}/k8s_client_certificate"){deleteDir()}
                      }
                    }
                  }
                }
                """;
        System.setProperty(GroovyToYamlConverter.FORWARD_PARSER_PROP, "ast");
        String yaml = GroovyToYamlConverter.convert(groovy);
        String full = yaml.contains("schemaVersion:") ? yaml : "schemaVersion: 1\n" + yaml;
        // Diagnostic: print and assert no sentinel + no literal call as step.
        System.out.println("[cluster3 diagnostic YAML]\n" + yaml);
        assertTrue(!yaml.contains("__conversion_failed__"),
                "Conversion produced sentinel:\n" + yaml);
        assertDoesNotThrow(() -> new YamlParser().parse(full),
                "Round-trip threw on YAML:\n" + full);
    }

    /**
     * <b>GAP-AST-MULTI-STMT-PER-LINE (verified fixed by the cluster-3
     * column-slice fix):</b> Groovy permits multiple statements on one line via
     * {@code ;}. AST produces three {@code ExpressionStatement} nodes that all
     * report the same {@code lineNumber}. Before the column-slice fix in
     * {@code extractStatementSource}, each statement captured the FULL line,
     * producing three identical leaf children of
     * {@code "echo 'a'; echo 'b'; echo 'c'"} instead of three separate steps.
     * Column slicing via {@code getColumnNumber()} / {@code getLastColumnNumber()}
     * disambiguates them at no extra cost.
     */
    @Test
    void multiStmtPerLine_decomposesIntoSeparateSteps() {
        String groovy = """
                pipeline {
                  agent any
                  stages {
                    stage('S') {
                      steps { echo 'a'; echo 'b'; echo 'c' }
                    }
                  }
                }
                """;
        System.setProperty(GroovyToYamlConverter.FORWARD_PARSER_PROP, "ast");
        String yaml = GroovyToYamlConverter.convert(groovy);
        assertTrue(yaml.contains("- echo: a"), "Expected `- echo: a`, got:\n" + yaml);
        assertTrue(yaml.contains("- echo: b"), "Expected `- echo: b`, got:\n" + yaml);
        assertTrue(yaml.contains("- echo: c"), "Expected `- echo: c`, got:\n" + yaml);
    }

    /**
     * <b>Cluster 1 (GAP-AST-NODE-AGENT-STRING-FORM, 2 corpus files):</b>
     * Stage-level {@code agent { node 'some-build-agent' }} (real-world
     * Jenkinsfile) round-tripped through {@code convertAgentBlock} as
     * {@code agent: { node: 'some-build-agent' }} — a flat scalar
     * under the {@code node:} key. The model expected
     * {@code node: { label: ... }} and threw
     * {@code Cannot construct NodeAgent from String value}. Fix: tolerance
     * branch in {@link io.jenkins.plugins.pipeline.yaml.model.agent.AgentDeserializer}
     * — when {@code node:} is textual, wrap as {@code NodeAgent} with that
     * value as the label. Mirrors the existing top-level
     * {@code agent: my-label} bare-string tolerance.
     */
    @Test
    void cluster1_nodeAgentStringForm_roundTripsThroughModel() {
        String groovy = """
                pipeline {
                  agent any
                  stages {
                    stage('Test') {
                      agent {
                        node 'some-build-agent'
                      }
                      steps {
                        echo 'gated'
                      }
                    }
                  }
                }
                """;
        System.setProperty(GroovyToYamlConverter.FORWARD_PARSER_PROP, "ast");
        String yaml = GroovyToYamlConverter.convert(groovy);
        String full = yaml.contains("schemaVersion:") ? yaml : "schemaVersion: 1\n" + yaml;
        assertDoesNotThrow(() -> new YamlParser().parse(full),
                "Cluster 1: round-trip threw on YAML:\n" + full);
        assertTrue(yaml.contains("node: some-build-agent")
                        || yaml.contains("label: some-build-agent"),
                "Expected node/label in YAML, got:\n" + yaml);
    }

    /**
     * <b>Cluster 2 (GAP-AST-WHEN-ANYOF-STRING, 2 corpus files):</b>
     * Nested {@code allOf { expression {...}; expression {...}; anyOf {
     * expression {...}; expression {...} } }} (real-world Jenkinsfile).
     * The nested {@code anyOf}
     * inside {@code allOf} silently dropped its {@code expression} Block
     * children, producing an empty {@code - anyOf:} that the model rejected
     * with {@code Cannot deserialize ArrayList<WhenCondition> from String value}.
     * The reverse-converter loop only handled String children inside nested
     * allOf/anyOf, but the AST surfaces {@code expression { ... }} as a Block.
     */
    @Test
    void cluster2_nestedAllOfAnyOfExpression_roundTripsThroughModel() {
        String groovy = """
                pipeline {
                  agent any
                  stages {
                    stage('Test') {
                      when {
                        allOf {
                          expression { anyServiceBuilt == true }
                          expression { env.IS_PR_BUILD != 'true' }
                          anyOf {
                            expression { env.skipDeploy != 'true' }
                            expression { env.branch_clean_name in ['dev', 'master'] }
                          }
                        }
                      }
                      steps { echo 'go' }
                    }
                  }
                }
                """;
        System.setProperty(GroovyToYamlConverter.FORWARD_PARSER_PROP, "ast");
        String yaml = GroovyToYamlConverter.convert(groovy);
        String full = yaml.contains("schemaVersion:") ? yaml : "schemaVersion: 1\n" + yaml;
        System.out.println("[cluster2 nested diagnostic YAML]\n" + yaml);
        assertDoesNotThrow(() -> new YamlParser().parse(full),
                "Cluster 2 nested: round-trip threw on YAML:\n" + full);
        // Body of the nested anyOf must not be empty.
        assertTrue(yaml.contains("env.skipDeploy"),
                "Nested anyOf children dropped, got:\n" + yaml);
        assertTrue(yaml.contains("env.branch_clean_name"),
                "Nested anyOf children dropped, got:\n" + yaml);
    }

    /**
     * <b>Cluster 4 (4 corpus files):</b> triple-double-quoted Groovy string parameter values
     * (e.g. {@code sectionHeaderStyle: """multiline css"""}). {@code stripQuotes} only handled
     * triple-SINGLE quotes, so triple-double-quoted strings had only ONE outer quote stripped,
     * leaving literal {@code ""} at the boundaries. After {@code yamlQuote} escaping, the YAML
     * scalar started/ended with literal {@code \"\"} and snakeyaml could not round-trip it back.
     * Generic fix: extend {@code stripQuotes} to recognise {@code """..."""} the same way as
     * {@code '''...'''}.
     */
    @Test
    void cluster4_tripleDoubleQuotedValue_stripsAllThreeQuotes() {
        String groovy = """
                pipeline {
                  agent any
                  parameters {
                    string(name: 'STYLE', defaultValue: \"\"\"
                            background-color: #ffffff;
                            text-align: left;
                    \"\"\")
                  }
                  stages { stage('s') { steps { echo 'x' } } }
                }
                """;
        System.setProperty(GroovyToYamlConverter.FORWARD_PARSER_PROP, "ast");
        String yaml = GroovyToYamlConverter.convert(groovy);
        String full = yaml.contains("schemaVersion:") ? yaml : "schemaVersion: 1\n" + yaml;
        System.out.println("[cluster4 diagnostic YAML]\n" + yaml);
        // The defaultValue scalar must NOT contain the leading literal "" left over from a
        // half-stripped """ delimiter.
        assertTrue(!yaml.contains("\"\\\"\\\""),
                "Triple-double-quote delimiter not fully stripped, got:\n" + yaml);
        assertDoesNotThrow(() -> new YamlParser().parse(full),
                "Cluster 4: round-trip threw on YAML:\n" + full);
    }

    /**
     * <b>Cluster 5 (2+ corpus files):</b> {@code ParameterDefinition.Deserializer} only
     * recognised string/booleanParam/choice/text/password and threw {@code IOException}
     * for unknown plugin parameter types like {@code separator},
     * {@code cascadeChoiceParameter}, {@code choiceParameter}. Generic fix: capture the
     * unknown type name + raw inner property map under {@code Kind.UNKNOWN} and have the
     * reverse converter regenerate {@code <type>(props...)} from the captured map.
     * No per-type branches added — any unknown plugin parameter rounds through.
     */
    @Test
    void cluster5_unknownParameterType_roundsThroughAsRawProps() {
        String groovy = """
                pipeline {
                  agent any
                  parameters {
                    separator(name: 'SEP1', sectionHeader: 'Common params')
                  }
                  stages { stage('s') { steps { echo 'x' } } }
                }
                """;
        System.setProperty(GroovyToYamlConverter.FORWARD_PARSER_PROP, "ast");
        String yaml = GroovyToYamlConverter.convert(groovy);
        String full = yaml.contains("schemaVersion:") ? yaml : "schemaVersion: 1\n" + yaml;
        System.out.println("[cluster5 diagnostic YAML]\n" + yaml);
        assertDoesNotThrow(() -> new YamlParser().parse(full),
                "Cluster 5: unknown parameter type threw on YAML:\n" + full);
    }

    /**
     * <b>Cluster 7 (1 file) + Cluster 8 (1 file):</b> empty-string step argument
     * ({@code echo ""}) and no-space triple-quote heredoc ({@code sh'''text'''}). Both root-cause
     * to {@code PAT_SIMPLE_STEP}'s {@code \\s+} (required whitespace) and {@code (.+?)} (non-empty
     * arg) and to the heredoc matcher requiring a newline. Fixed generically: relax to
     * {@code \\s*} / {@code (.*?)} and drop the newline precondition on the heredoc matcher.
     */
    @Test
    void cluster7_emptyEchoArg_emitsAsStep() {
        String groovy = """
                pipeline {
                  agent any
                  stages { stage('s') { steps { echo "" } } }
                }
                """;
        System.setProperty(GroovyToYamlConverter.FORWARD_PARSER_PROP, "ast");
        String yaml = GroovyToYamlConverter.convert(groovy);
        String full = yaml.contains("schemaVersion:") ? yaml : "schemaVersion: 1\n" + yaml;
        System.out.println("[cluster7 diagnostic YAML]\n" + yaml);
        assertTrue(yaml.contains("- echo:"),
                "Empty-arg echo not decomposed, got:\n" + yaml);
        assertDoesNotThrow(() -> new YamlParser().parse(full),
                "Cluster 7: round-trip threw on YAML:\n" + full);
    }

    @Test
    void cluster8_noSpaceTripleQuoteShStep_emitsHeredoc() {
        String groovy = "pipeline {\n  agent any\n  stages { stage('s') { steps { sh'''sudo docker prune -f''' } } }\n}\n";
        System.setProperty(GroovyToYamlConverter.FORWARD_PARSER_PROP, "ast");
        String yaml = GroovyToYamlConverter.convert(groovy);
        String full = yaml.contains("schemaVersion:") ? yaml : "schemaVersion: 1\n" + yaml;
        System.out.println("[cluster8 diagnostic YAML]\n" + yaml);
        assertTrue(yaml.contains("- sh:") && yaml.contains("sudo docker prune -f"),
                "No-space triple-quote sh not decomposed, got:\n" + yaml);
        assertTrue(!yaml.contains("'''"),
                "Triple-quote delimiters leaked into YAML, got:\n" + yaml);
        assertDoesNotThrow(() -> new YamlParser().parse(full),
                "Cluster 8: round-trip threw on YAML:\n" + full);
    }

    /**
     * <b>Pitfall #91 preemptive:</b> {@code hasUnclosedTripleQuote} historically only counted
     * {@code '''} triples. A triple-double-quoted multi-line string ({@code """...} on one
     * line, closing on a later line) would be mis-counted as "balanced" and the line-joining
     * loop would stop early, slicing the multi-line string mid-content. Fix: track per-flavour
     * parity (`'''` and {@code """} independently) and treat either-flavour-odd as unclosed.
     */
    @Test
    void pitfall91_tripleDoubleQuoteOpenerKeepsLineJoining() {
        // Inline assertions on the helper directly — generic regression on the parity logic.
        assertTrue(GroovyToYamlConverter.hasUnclosedTripleQuote("yaml = \"\"\"line1"),
                "triple-double-quote opener should be detected as unclosed");
        assertTrue(!GroovyToYamlConverter.hasUnclosedTripleQuote("yaml = \"\"\"closed\"\"\""),
                "balanced triple-double-quotes should be closed");
        assertTrue(GroovyToYamlConverter.hasUnclosedTripleQuote("yaml = '''line1"),
                "triple-single-quote opener should still be detected (no regression)");
        assertTrue(!GroovyToYamlConverter.hasUnclosedTripleQuote("a = '''x''' + \"\"\"y\"\"\""),
                "both flavours balanced should be closed");
    }

    /**
     * <b>Pitfall #92 preemptive:</b> {@code TriggerDefinition.Deserializer} previously
     * silently mis-classified ANY unknown trigger key as {@code CRON}, corrupting the YAML's
     * meaning on round-trip. Fix: added {@code Kind.UNKNOWN} with {@code unknownType} +
     * {@code unknownProps} raw passthrough so plugin-contributed trigger types
     * ({@code gitlabPush}, {@code bitbucketPush}, {@code genericTrigger}) round-trip
     * verbatim. Generic — no per-type branches added.
     */
    @Test
    void pitfall92_unknownTriggerType_roundsThroughAsRawProps() {
        String groovy = """
                pipeline {
                  agent any
                  triggers {
                    gitlabPush(triggerOnPush: true, branchFilterType: 'All')
                  }
                  stages { stage('s') { steps { echo 'x' } } }
                }
                """;
        System.setProperty(GroovyToYamlConverter.FORWARD_PARSER_PROP, "ast");
        String yaml = GroovyToYamlConverter.convert(groovy);
        String full = yaml.contains("schemaVersion:") ? yaml : "schemaVersion: 1\n" + yaml;
        System.out.println("[pitfall92 diagnostic YAML]\n" + yaml);
        assertDoesNotThrow(() -> {
            io.jenkins.plugins.pipeline.yaml.model.PipelineRoot root = new YamlParser().parse(full);
            String rt = new io.jenkins.plugins.pipeline.yaml.converter.YamlToGroovyConverter().generate(root);
            System.out.println("[pitfall92 round-trip Groovy]\n" + rt);
            // Type name must survive round-trip (NOT silently turn into `cron(...)`).
            assertTrue(rt.contains("gitlabPush"),
                    "Unknown trigger type lost on round-trip, got:\n" + rt);
            assertTrue(rt.contains("triggerOnPush"),
                    "Unknown trigger props lost on round-trip, got:\n" + rt);
        });
    }

    @Test
    void pitfall92b_unknownOptionType_roundsThroughAsRawProps() {
        // Plugin-contributed option (lock from lockable-resources). Previously default branch
        // SILENTLY misclassified this as quietPeriod (data corruption!). Now must survive.
        String groovy = """
                pipeline {
                  agent any
                  options {
                    lock(resource: 'shared-db', inversePrecedence: true)
                  }
                  stages { stage('s') { steps { echo 'x' } } }
                }
                """;
        System.setProperty(GroovyToYamlConverter.FORWARD_PARSER_PROP, "ast");
        String yaml = GroovyToYamlConverter.convert(groovy);
        String full = yaml.contains("schemaVersion:") ? yaml : "schemaVersion: 1\n" + yaml;
        System.out.println("[pitfall92b diagnostic YAML]\n" + yaml);
        assertDoesNotThrow(() -> {
            io.jenkins.plugins.pipeline.yaml.model.PipelineRoot root = new YamlParser().parse(full);
            String rt = new YamlToGroovyConverter().generate(root);
            System.out.println("[pitfall92b round-trip Groovy]\n" + rt);
            assertTrue(rt.contains("lock"),
                    "Unknown option type lost on round-trip, got:\n" + rt);
            assertTrue(rt.contains("shared-db"),
                    "Unknown option props lost on round-trip, got:\n" + rt);
            assertTrue(!rt.contains("quietPeriod"),
                    "Unknown option silently coerced to quietPeriod (data corruption!):\n" + rt);
        });
    }

    @Test
    void pitfall92c_unknownAgentType_roundsThroughAsRawProps() {
        // Plugin-contributed agent type (ec2). Previously AgentDeserializer threw IOException;
        // now must capture as Type.UNKNOWN with raw props and round-trip verbatim.
        String groovy = """
                pipeline {
                  agent {
                    ec2 {
                      label 'aws'
                      cloud 'us-east'
                    }
                  }
                  stages { stage('s') { steps { echo 'x' } } }
                }
                """;
        System.setProperty(GroovyToYamlConverter.FORWARD_PARSER_PROP, "ast");
        String yaml = GroovyToYamlConverter.convert(groovy);
        String full = yaml.contains("schemaVersion:") ? yaml : "schemaVersion: 1\n" + yaml;
        System.out.println("[pitfall92c diagnostic YAML]\n" + yaml);
        assertDoesNotThrow(() -> {
            io.jenkins.plugins.pipeline.yaml.model.PipelineRoot root = new YamlParser().parse(full);
            String rt = new YamlToGroovyConverter().generate(root);
            System.out.println("[pitfall92c round-trip Groovy]\n" + rt);
            assertTrue(rt.contains("ec2"),
                    "Unknown agent type lost on round-trip, got:\n" + rt);
            assertTrue(rt.contains("aws") || rt.contains("us-east"),
                    "Unknown agent props lost on round-trip, got:\n" + rt);
        });
    }

    @Test
    void cluster9_tabsInShHeredocBody_emitTabFreeBlockScalar() {
        // GAP-AST-HEREDOC-TABS (5 corpus files): real Jenkinsfiles routinely have mixed
        // tab+space indentation inside `sh '''...'''` heredoc bodies. Emitting raw tabs into
        // a YAML `|` block scalar produces snakeyaml-invalid YAML (tabs forbidden in
        // indentation -> ScannerError "found character '\t' that cannot start any token").
        // Generic fix: every `|` block scalar emit site routes through `yamlBlockScalarLine`
        // which converts tabs to 4 spaces. Lossy in raw whitespace only, matches the symmetric
        // input-side `YamlParser.convertLeadingTabs` tolerance (Rule 5).
        String groovy = "pipeline {\n"
                + "  agent any\n"
                + "  stages {\n"
                + "    stage('s') {\n"
                + "      steps {\n"
                + "        sh '''\n"
                + "          ls\n"
                + "\t\t\tgit add .\n"
                + "          git commit -m \"x\"\n"
                + "        '''\n"
                + "      }\n"
                + "    }\n"
                + "  }\n"
                + "}\n";
        System.setProperty(GroovyToYamlConverter.FORWARD_PARSER_PROP, "ast");
        String yaml = GroovyToYamlConverter.convert(groovy);
        System.out.println("[cluster9 diagnostic YAML]\n" + yaml);
        assertTrue(!yaml.contains("\t"),
                "Emitted YAML must not contain raw tab characters; got:\n" + yaml);
        assertDoesNotThrow(() -> {
            String full = yaml.contains("schemaVersion:") ? yaml : "schemaVersion: 1\n" + yaml;
            io.jenkins.plugins.pipeline.yaml.model.PipelineRoot root = new YamlParser().parse(full);
            assertNotNull(root, "Tab-bearing heredoc YAML must round-trip through YamlParser");
            // Reverse direction: YAML -> Groovy. Heredoc body must survive (no `\t` escapes).
            String rt = new YamlToGroovyConverter().generate(root);
            System.out.println("[cluster9 round-trip Groovy]\n" + rt);
            assertTrue(rt.contains("git add"), "Heredoc body must survive YAML->Groovy: " + rt);
            assertTrue(!rt.contains("\t"), "Round-trip Groovy must not contain raw tabs: " + rt);
        });
    }

    @Test
    void cluster10_baredwordNamedArgsStep_decomposesIntoNamedArgs() {
        // GAP-AST-NAMED-ARG-BAREWORD / pitfall #95: bareword Groovy step calls with named
        // args (`git branch: 'master', url: '...'`, `archiveArtifacts artifacts: '**/*.jar',
        // fingerprint: true`) previously fell through to the literal-text fallback, emitting
        // raw Groovy text as a YAML scalar. Generic shape fix: a regex matcher on
        // `<word> <key>:<val>...` decomposes ANY such call (no per-step branch).
        String groovy = "pipeline {\n"
                + "  agent any\n"
                + "  stages {\n"
                + "    stage('s') {\n"
                + "      steps {\n"
                + "        git branch: 'master', url: 'https://example.com/repo.git'\n"
                + "        archiveArtifacts artifacts: '**/*.jar', fingerprint: true\n"
                + "      }\n"
                + "    }\n"
                + "  }\n"
                + "}\n";
        System.setProperty(GroovyToYamlConverter.FORWARD_PARSER_PROP, "ast");
        String yaml = GroovyToYamlConverter.convert(groovy);
        System.out.println("[cluster10 diagnostic YAML]\n" + yaml);
        assertTrue(yaml.contains("- git:") && yaml.contains("branch:") && yaml.contains("url:"),
                "Bareword git step must decompose into named args; got:\n" + yaml);
        assertTrue(yaml.contains("- archiveArtifacts:") && yaml.contains("artifacts:") && yaml.contains("fingerprint:"),
                "Bareword archiveArtifacts must decompose into named args; got:\n" + yaml);
        assertTrue(!yaml.contains("__conversion_failed__"),
                "Bareword named-args steps must not trigger the sentinel; got:\n" + yaml);
        assertDoesNotThrow(() -> {
            String full = yaml.contains("schemaVersion:") ? yaml : "schemaVersion: 1\n" + yaml;
            io.jenkins.plugins.pipeline.yaml.model.PipelineRoot root = new YamlParser().parse(full);
            assertNotNull(root, "Bareword named-args YAML must round-trip through YamlParser");
            // Reverse direction: YAML -> Groovy. Named-arg values must survive.
            String rt = new YamlToGroovyConverter().generate(root);
            System.out.println("[cluster10 round-trip Groovy]\n" + rt);
            assertTrue(rt.contains("git") && rt.contains("master") && rt.contains("example.com"),
                    "Bareword git named-args must survive YAML->Groovy: " + rt);
            assertTrue(rt.contains("archiveArtifacts") && rt.contains("*.jar"),
                    "Bareword archiveArtifacts named-args must survive YAML->Groovy: " + rt);
        });
    }

    @Test
    void cluster11_crlfInput_normalisesAtConverterEntry() {
        // GAP-AST-CRLF-LINE-ENDINGS / pitfall #97: source files with `\r\n` line endings
        // previously left trailing `\r` on every line after splitting on `\n`, defeating
        // every `$`-anchored regex (heredoc step, etc.) and propagating raw `\r` chars
        // into emitted YAML scalars (snakeyaml refuses with "while parsing a block mapping").
        // Fix: one-line CRLF normalisation at the very top of `convert()`.
        String groovy = "pipeline {\r\n"
                + "  agent any\r\n"
                + "  stages {\r\n"
                + "    stage('s') {\r\n"
                + "      steps {\r\n"
                + "        sh '''\r\n"
                + "          echo hello\r\n"
                + "          echo world\r\n"
                + "        '''\r\n"
                + "      }\r\n"
                + "    }\r\n"
                + "  }\r\n"
                + "}\r\n";
        System.setProperty(GroovyToYamlConverter.FORWARD_PARSER_PROP, "ast");
        String yaml = GroovyToYamlConverter.convert(groovy);
        System.out.println("[cluster11 diagnostic YAML]\n" + yaml);
        assertTrue(!yaml.contains("\r"),
                "Emitted YAML must not contain any raw \\r characters; got bytes:\n"
                        + yaml.replace("\r", "<CR>"));
        assertTrue(!yaml.contains("__conversion_failed__"),
                "CRLF input must not trigger the sentinel; got:\n" + yaml);
        assertDoesNotThrow(() -> {
            String full = yaml.contains("schemaVersion:") ? yaml : "schemaVersion: 1\n" + yaml;
            io.jenkins.plugins.pipeline.yaml.model.PipelineRoot root = new YamlParser().parse(full);
            assertNotNull(root, "CRLF-input YAML must round-trip through YamlParser");
            // Reverse direction: YAML -> Groovy. Output must use LF only (no \r).
            String rt = new YamlToGroovyConverter().generate(root);
            System.out.println("[cluster11 round-trip Groovy]\n" + rt);
            assertTrue(!rt.contains("\r"), "Round-trip Groovy must not contain \\r: " + rt);
            assertTrue(rt.contains("echo hello") && rt.contains("echo world"),
                    "Heredoc body must survive YAML->Groovy: " + rt);
        });
    }

    @Test
    void cluster12_heredocStripsAllLeadingWhitespace_uniformBlockBaseline() {
        // GAP-AST-HEREDOC-DEDENT / pitfall #98: YAML `|` block scalars set the block
        // baseline from the FIRST non-empty body line, so dedent-by-min is insufficient
        // when the first line is not the shallowest. Always-strip per line guarantees a
        // uniform 0-leading-spaces baseline; tab-expand FIRST so leading tabs and spaces
        // are stripped uniformly (4-spaces-per-tab per pitfall #93).
        String groovy = "pipeline {\n"
                + "  agent any\n"
                + "  stages {\n"
                + "    stage('s') {\n"
                + "      steps {\n"
                + "        sh '''\n"
                + "                  rm -rf foo\n"
                + "                          deeply nested line\n"
                + "      shallow line\n"
                + "                  echo done\n"
                + "        '''\n"
                + "      }\n"
                + "    }\n"
                + "  }\n"
                + "}\n";
        System.setProperty(GroovyToYamlConverter.FORWARD_PARSER_PROP, "ast");
        String yaml = GroovyToYamlConverter.convert(groovy);
        System.out.println("[cluster12 diagnostic YAML]\n" + yaml);
        assertTrue(!yaml.contains("__conversion_failed__"),
                "Mixed-indent heredoc must not trigger the sentinel; got:\n" + yaml);
        // Every body line must start with the SAME indent (block baseline).
        // We can't easily extract just the body lines here, so rely on YamlParser
        // round-trip to enforce that the block scalar parses cleanly.
        assertDoesNotThrow(() -> {
            String full = yaml.contains("schemaVersion:") ? yaml : "schemaVersion: 1\n" + yaml;
            io.jenkins.plugins.pipeline.yaml.model.PipelineRoot root = new YamlParser().parse(full);
            assertNotNull(root, "Mixed-indent heredoc YAML must round-trip through YamlParser");
            // Reverse direction: YAML -> Groovy. All body lines must survive.
            String rt = new YamlToGroovyConverter().generate(root);
            System.out.println("[cluster12 round-trip Groovy]\n" + rt);
            assertTrue(rt.contains("rm -rf foo") && rt.contains("deeply nested line")
                            && rt.contains("shallow line") && rt.contains("echo done"),
                    "All heredoc body lines must survive YAML->Groovy (was strip-leading lossy?): " + rt);
        });
    }

    @Test
    void cluster13_tripleQuoteCloseLineExtension_capturesFullStatement() {
        // GAP-AST-TRIPLE-QUOTE-CLOSE-LINE / pitfall #96: Groovy 2.4.21 AST sometimes
        // reports `getLastLineNumber()` for a triple-quoted MCE as the line containing
        // the LAST CONTENT character, not the closing delimiter. `extractStatementSource`
        // extends the captured span via `hasUnclosedTripleQuote` until quotes balance
        // (mirrors the legacy line-parser's continuation behaviour).
        String groovy = "pipeline {\n"
                + "  agent any\n"
                + "  stages {\n"
                + "    stage('s') {\n"
                + "      steps {\n"
                + "        sh '''\n"
                + "          line one\n"
                + "          line two\n"
                + "        '''\n"
                + "      }\n"
                + "    }\n"
                + "  }\n"
                + "}\n";
        System.setProperty(GroovyToYamlConverter.FORWARD_PARSER_PROP, "ast");
        String yaml = GroovyToYamlConverter.convert(groovy);
        System.out.println("[cluster13 diagnostic YAML]\n" + yaml);
        // Heredoc must be emitted as a `|` block scalar (not as a literal-text fallback
        // with raw `'''` markers in the YAML scalar).
        assertTrue(yaml.contains("- sh: |"),
                "Triple-quoted sh must emit as `- sh: |` block scalar; got:\n" + yaml);
        assertTrue(!yaml.contains("'''"),
                "Emitted YAML must not contain raw `'''` markers (heredoc was captured properly); got:\n" + yaml);
        assertTrue(!yaml.contains("__conversion_failed__"),
                "Triple-quoted heredoc must not trigger the sentinel; got:\n" + yaml);
        assertDoesNotThrow(() -> {
            String full = yaml.contains("schemaVersion:") ? yaml : "schemaVersion: 1\n" + yaml;
            io.jenkins.plugins.pipeline.yaml.model.PipelineRoot root = new YamlParser().parse(full);
            assertNotNull(root, "Triple-quote-close-line YAML must round-trip through YamlParser");
            // Reverse direction: YAML -> Groovy. Heredoc lines must survive.
            String rt = new YamlToGroovyConverter().generate(root);
            System.out.println("[cluster13 round-trip Groovy]\n" + rt);
            assertTrue(rt.contains("line one") && rt.contains("line two"),
                    "Heredoc body must survive YAML->Groovy: " + rt);
        });
    }

    @Test
    void cluster14_multilineFieldValueAsBlockScalar_preservesGroovyExpression() {
        // GAP-AST-MULTILINE-FIELD-VALUE / pitfall #99: declarative fields like
        // `inheritFrom`, `label`, `defaultContainer` accept a String per the docs but the
        // Declarative DSL evaluates the Groovy RHS at pipeline-load time. Real Jenkinsfiles
        // use ternaries / GStrings / Elvis / method calls as the RHS. Generic fix in
        // `convertBlockFields`: any `<word> <value>` pair where the value didn't match the
        // simple-quoted or simple-literal regexes is emitted as `key: |` block scalar
        // (with the always-strip-leading rule from pitfall #98). Embedded `:` chars in the
        // expression body no longer break the YAML parse.
        String groovy = "pipeline {\n"
                + "  agent {\n"
                + "    kubernetes {\n"
                + "      inheritFrom params.os == 'linux' ? 'linux-pod' :\n"
                + "                  params.os == 'mac' ? 'mac-pod' :\n"
                + "                  ''\n"
                + "    }\n"
                + "  }\n"
                + "  stages {\n"
                + "    stage('s') { steps { echo 'x' } }\n"
                + "  }\n"
                + "}\n";
        System.setProperty(GroovyToYamlConverter.FORWARD_PARSER_PROP, "ast");
        String yaml = GroovyToYamlConverter.convert(groovy);
        System.out.println("[cluster14 diagnostic YAML]\n" + yaml);
        assertTrue(!yaml.contains("__conversion_failed__"),
                "Multi-line ternary RHS must not trigger the sentinel; got:\n" + yaml);
        assertTrue(yaml.contains("inheritFrom: |"),
                "Multi-line `inheritFrom` value must emit as `|` block scalar; got:\n" + yaml);
        assertDoesNotThrow(() -> {
            String full = yaml.contains("schemaVersion:") ? yaml : "schemaVersion: 1\n" + yaml;
            io.jenkins.plugins.pipeline.yaml.model.PipelineRoot root = new YamlParser().parse(full);
            assertNotNull(root, "Multi-line-field-value YAML must round-trip through YamlParser");
            // GAP-AST-EXPRESSION-REVERSE-EMIT (April 26 2026): the YAML->Groovy emitter must
            // detect the value as a Groovy expression (multi-line / contains operators) and
            // emit it RAW, not wrapped in single quotes. A literal single-quoted ternary would
            // be passed to inheritFrom as the literal string "params.os == 'linux' ? ...",
            // which is semantically wrong (no pod template by that name exists at runtime).
            String rt = new YamlToGroovyConverter().generate(root);
            System.out.println("[cluster14 round-trip Groovy]\n" + rt);
            assertTrue(rt.contains("inheritFrom params.os =="),
                    "Multi-line ternary must emit raw (NOT single-quoted) on YAML->Groovy:\n" + rt);
            assertTrue(!rt.contains("inheritFrom 'params.os"),
                    "Ternary expression must NOT be wrapped in single quotes (data corruption):\n" + rt);
            // Body of ternary must survive verbatim across both line continuations.
            assertTrue(rt.contains("'linux-pod'") && rt.contains("'mac-pod'"),
                    "Inner ternary branches must survive round-trip:\n" + rt);
        });
    }
}
