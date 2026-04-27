package io.jenkins.plugins.yamlpipeline.manual;

import org.jenkinsci.plugins.pipeline.modeldefinition.ast.ModelASTPipelineDef;
import org.jenkinsci.plugins.pipeline.modeldefinition.parser.Converter;
import org.junit.jupiter.api.Test;
import org.jvnet.hudson.test.JenkinsRule;
import org.jvnet.hudson.test.junit.jupiter.WithJenkins;

/**
 * Phase 2.0 Phase B scaffold: dump the JSON shape produced by
 * {@code ModelASTPipelineDef.toJSON()} for representative pipeline shapes.
 *
 * <p>Used purely as a one-shot reference when implementing
 * {@code JsonToModelMapper}; the printed JSON guides which keys to walk.
 * Skipped unless {@code -DdumpJsonShape=true} is set so it does not run in CI.
 */
@WithJenkins
class ConverterJsonShapeTest {

    @Test
    void dumpJsonShapes(JenkinsRule rule) {
        if (!"true".equals(System.getProperty("dumpJsonShape"))) {
            System.out.println("[json-shape] skipped (set -DdumpJsonShape=true to enable)");
            return;
        }

        dump("trivial", """
                pipeline {
                  agent any
                  stages {
                    stage('Build') {
                      steps {
                        echo 'hello'
                      }
                    }
                  }
                }
                """);

        dump("agent-label-and-two-steps", """
                pipeline {
                  agent { label 'linux' }
                  stages {
                    stage('Build') {
                      steps {
                        sh 'mvn -B clean package'
                        echo "Built ${env.BUILD_TAG}"
                      }
                    }
                  }
                }
                """);

        dump("when-and-post", """
                pipeline {
                  agent any
                  stages {
                    stage('Deploy') {
                      when { branch 'main' }
                      steps {
                        sh 'deploy.sh'
                      }
                      post {
                        success { echo 'ok' }
                        failure { echo 'fail' }
                      }
                    }
                  }
                }
                """);

        dump("environment-and-tools", """
                pipeline {
                  agent any
                  environment {
                    FOO = 'bar'
                    BAR = "${FOO}_x"
                  }
                  tools { maven 'M3' }
                  stages {
                    stage('X') { steps { echo 'x' } }
                  }
                }
                """);
    }

    private static void dump(String label, String groovy) {
        System.out.println("\n========== " + label + " ==========");
        try {
            ModelASTPipelineDef def = Converter.scriptToPipelineDef(groovy);
            if (def == null) {
                System.out.println("(null result)");
                return;
            }
            def.removeSourceLocation();
            System.out.println(def.toJSON().toString(2));
        } catch (Throwable t) {
            System.out.println("EXCEPTION: " + t);
        }
    }
}
