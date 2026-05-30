package io.jenkins.plugins.pipeline.yaml;

import io.jenkins.plugins.pipeline.yaml.converter.reverse.ScriptedGroovyToYamlConverter;
import io.jenkins.plugins.pipeline.yaml.converter.forward.ScriptedToGroovyConverter;
import io.jenkins.plugins.pipeline.yaml.definition.YamlParser;
import io.jenkins.plugins.pipeline.yaml.model.PipelineRoot;
import org.junit.Test;

public class TestOutput {
    @Test
    public void printYaml() throws Exception {
        String groovy = "// Executor -- funds test wallets below USD balance threshold.\n"
            + "// Parameters are set by the DSL seed job.\n"
            + "// This file only contains execution logic.\n"
            + "\n"
            + "@Library('jenkins_shared_library@master')_\n"
            + "\n"
            + "node('master') {\n"
            + "    timeout(time: 1, unit: 'HOURS') {\n"
            + "        stage('Stash Workspace') {\n"
            + "            checkout scm\n"
            + "            stash includes: '**/*', name: 'workspace'\n"
            + "        }\n"
            + "\n"
            + "        def agentLabel = params.agent\n"
            + "        def isMac = agentLabel.contains('mac')\n"
            + "        def buildDir = isMac ? '/tmp/build' : 'C:/build'\n"
            + "\n"
            + "        stage('Run Tests') {\n"
            + "            node(agentLabel) {\n"
            + "                dir(buildDir) {\n"
            + "                    unstash 'workspace'\n"
            + "                    sh 'mvn test'\n"
            + "                }\n"
            + "            }\n"
            + "        }\n"
            + "\n"
            + "        stage('Cleanup') {\n"
            + "            cleanWs()\n"
            + "        }\n"
            + "    }\n"
            + "}\n";
        String yaml = ScriptedGroovyToYamlConverter.parse(groovy);
        System.out.println("=== YAML OUTPUT ===");
        System.out.println(yaml);
        System.out.println("=== END YAML ===");

        // Now test forward: YAML -> Groovy
        YamlParser parser = new YamlParser();
        PipelineRoot root = parser.parse(yaml);
        ScriptedToGroovyConverter gen = new ScriptedToGroovyConverter();
        String regenerated = gen.generate(root);
        System.out.println("=== GROOVY OUTPUT ===");
        System.out.println(regenerated);
        System.out.println("=== END GROOVY ===");
    }
}
