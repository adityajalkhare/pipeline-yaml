package io.jenkins.plugins.pipeline.yaml;
import io.jenkins.plugins.pipeline.yaml.definition.YamlParser;
import io.jenkins.plugins.pipeline.yaml.converter.forward.YamlToGroovyConverter;
import io.jenkins.plugins.pipeline.yaml.converter.reverse.GroovyToYamlConverter;
import io.jenkins.plugins.pipeline.yaml.model.PipelineRoot;
import org.junit.jupiter.api.Test;
import java.nio.file.Files;
import java.nio.file.Path;
import static org.junit.jupiter.api.Assertions.*;
class RoundTripTest {
    @Test void allBlocksRoundTrip() throws Exception {
        String yaml = Files.readString(Path.of("src/test/resources/pipelines/all-blocks.yaml"));
        PipelineRoot root = new YamlParser().parse(yaml);
        String groovy = new YamlToGroovyConverter().generate(root);
        Files.writeString(Path.of("/tmp/rt-generated.groovy"), groovy);
        String rtYaml = GroovyToYamlConverter.convert(groovy);
        Files.writeString(Path.of("/tmp/rt-output.yaml"), rtYaml);
        assertNotNull(rtYaml);
        assertTrue(rtYaml.contains("publishHTML"));
        assertTrue(rtYaml.contains("target:"));
    }
}
