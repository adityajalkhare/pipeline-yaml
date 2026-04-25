package io.jenkins.plugins.pipeline_as_yaml_ng;
import io.jenkins.plugins.pipeline_as_yaml_ng.definition.YamlParser;
import io.jenkins.plugins.pipeline_as_yaml_ng.generator.GroovyGenerator;
import io.jenkins.plugins.pipeline_as_yaml_ng.generator.GroovyToYamlConverter;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.PipelineRoot;
import org.junit.jupiter.api.Test;
import java.nio.file.Files;
import java.nio.file.Path;
import static org.junit.jupiter.api.Assertions.*;
class RoundTripTest {
    @Test void allBlocksRoundTrip() throws Exception {
        String yaml = Files.readString(Path.of("src/test/resources/pipelines/all-blocks.yaml"));
        PipelineRoot root = new YamlParser().parse(yaml);
        String groovy = new GroovyGenerator().generate(root);
        Files.writeString(Path.of("/tmp/rt-generated.groovy"), groovy);
        String rtYaml = GroovyToYamlConverter.convert(groovy);
        Files.writeString(Path.of("/tmp/rt-output.yaml"), rtYaml);
        assertNotNull(rtYaml);
        assertTrue(rtYaml.contains("publishHTML"));
        assertTrue(rtYaml.contains("target:"));
    }
}
