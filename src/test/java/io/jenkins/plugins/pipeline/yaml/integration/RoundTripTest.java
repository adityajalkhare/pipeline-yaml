package io.jenkins.plugins.pipeline.yaml.integration;
import io.jenkins.plugins.pipeline.yaml.definition.YamlParser;
import io.jenkins.plugins.pipeline.yaml.converter.forward.DeclarativeForwardConverter;
import io.jenkins.plugins.pipeline.yaml.converter.reverse.DeclarativeReverseConverter;
import io.jenkins.plugins.pipeline.yaml.model.PipelineRoot;
import org.junit.jupiter.api.Test;
import java.nio.file.Files;
import java.nio.file.Path;
import static org.junit.jupiter.api.Assertions.*;
class RoundTripTest {
    @Test void allBlocksRoundTrip() throws Exception {
        String yaml = Files.readString(Path.of("src/test/resources/pipelines/all-blocks.yaml"));
        PipelineRoot root = new YamlParser().parse(yaml);
        String groovy = new DeclarativeForwardConverter().generate(root);
        Files.writeString(Path.of("/tmp/rt-generated.groovy"), groovy);
        String rtYaml = DeclarativeReverseConverter.convert(groovy);
        Files.writeString(Path.of("/tmp/rt-output.yaml"), rtYaml);
        assertNotNull(rtYaml);
        assertTrue(rtYaml.contains("publishHTML"));
        assertTrue(rtYaml.contains("target:"));
    }
}
