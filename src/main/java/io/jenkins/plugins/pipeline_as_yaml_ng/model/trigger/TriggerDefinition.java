package io.jenkins.plugins.pipeline_as_yaml_ng.model.trigger;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import com.fasterxml.jackson.databind.deser.std.StdDeserializer;

import java.io.IOException;
import java.util.Iterator;
import java.util.Map;

/**
 * A single entry under {@code triggers:}.
 *
 * <pre>
 * triggers:
 *   - cron: "H 4 * * 1-5"
 *   - pollSCM: "H/15 * * * *"
 *   - upstream:
 *       upstreamProjects: "other-job"
 *       threshold: SUCCESS
 * </pre>
 */
@JsonDeserialize(using = TriggerDefinition.Deserializer.class)
public class TriggerDefinition {

    public enum Kind { CRON, POLL_SCM, UPSTREAM, GITHUB_PUSH, PARAMETERIZED_CRON }

    private Kind kind;
    private String spec;           // cron / pollSCM / parameterizedCron expression
    private String upstreamProjects;
    private String threshold;      // upstream threshold

    public Kind getKind() { return kind; }
    public void setKind(Kind kind) { this.kind = kind; }

    public String getSpec() { return spec; }
    public void setSpec(String spec) { this.spec = spec; }

    public String getUpstreamProjects() { return upstreamProjects; }
    public void setUpstreamProjects(String upstreamProjects) { this.upstreamProjects = upstreamProjects; }

    public String getThreshold() { return threshold; }
    public void setThreshold(String threshold) { this.threshold = threshold; }

    // -----------------------------------------------------------------------

    public static class Deserializer extends StdDeserializer<TriggerDefinition> {

        public Deserializer() { super(TriggerDefinition.class); }

        @Override
        public TriggerDefinition deserialize(JsonParser p, DeserializationContext ctx) throws IOException {
            JsonNode node = p.getCodec().readTree(p);
            TriggerDefinition t = new TriggerDefinition();

            if (!node.isObject()) return t;

            Iterator<Map.Entry<String, JsonNode>> fields = node.fields();
            if (!fields.hasNext()) return t;
            Map.Entry<String, JsonNode> entry = fields.next();
            String key = entry.getKey();
            JsonNode val = entry.getValue();

            switch (key.toLowerCase()) {
                case "cron":
                    t.setKind(Kind.CRON);
                    t.setSpec(val.asText());
                    break;
                case "pollscm":
                    t.setKind(Kind.POLL_SCM);
                    t.setSpec(val.asText());
                    break;
                case "parameterizedcron":
                    t.setKind(Kind.PARAMETERIZED_CRON);
                    t.setSpec(val.asText());
                    break;
                case "githubpush":
                    t.setKind(Kind.GITHUB_PUSH);
                    break;
                case "upstream":
                    t.setKind(Kind.UPSTREAM);
                    if (val.isObject()) {
                        if (val.has("upstreamProjects"))
                            t.setUpstreamProjects(val.get("upstreamProjects").asText());
                        if (val.has("threshold"))
                            t.setThreshold(val.get("threshold").asText());
                    } else {
                        t.setUpstreamProjects(val.asText());
                    }
                    break;
                default:
                    t.setKind(Kind.CRON);
                    t.setSpec(val.asText());
                    break;
            }
            return t;
        }
    }
}
