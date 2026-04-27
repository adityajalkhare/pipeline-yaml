package io.jenkins.plugins.pipeline.yaml.model.trigger;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import com.fasterxml.jackson.databind.deser.std.StdDeserializer;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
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

    public enum Kind { CRON, POLL_SCM, UPSTREAM, GITHUB_PUSH, PARAMETERIZED_CRON, UNKNOWN }

    private Kind kind;
    private String spec;           // cron / pollSCM / parameterizedCron expression
    private String upstreamProjects;
    private String threshold;      // upstream threshold
    /** For {@link Kind#UNKNOWN}: original Groovy step name (e.g. {@code gitlabPush}). */
    private String unknownType;
    /** For {@link Kind#UNKNOWN}: raw inner property tree preserved verbatim for round-trip. */
    private Map<String, Object> unknownProps;

    public Kind getKind() { return kind; }
    public void setKind(Kind kind) { this.kind = kind; }

    public String getSpec() { return spec; }
    public void setSpec(String spec) { this.spec = spec; }

    public String getUpstreamProjects() { return upstreamProjects; }
    public void setUpstreamProjects(String upstreamProjects) { this.upstreamProjects = upstreamProjects; }

    public String getThreshold() { return threshold; }
    public void setThreshold(String threshold) { this.threshold = threshold; }

    public String getUnknownType() { return unknownType; }
    public void setUnknownType(String unknownType) { this.unknownType = unknownType; }

    public Map<String, Object> getUnknownProps() { return unknownProps; }
    public void setUnknownProps(Map<String, Object> unknownProps) { this.unknownProps = unknownProps; }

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
                    // Per pitfall #92: typed extension-point deserializers MUST have an UNKNOWN
                    // passthrough so plugin-contributed trigger types (gitlabPush, bitbucketPush,
                    // genericTrigger, ...) round-trip without code changes. The previous default
                    // silently mis-classified ANY unknown key as CRON — pure data corruption.
                    t.setKind(Kind.UNKNOWN);
                    t.setUnknownType(key);
                    if (val.isObject()) {
                        Map<String, Object> props = new LinkedHashMap<>();
                        val.fields().forEachRemaining(
                                e -> props.put(e.getKey(), jsonNodeToObject(e.getValue())));
                        t.setUnknownProps(props);
                    } else {
                        // Scalar form: capture as a single-entry map under conventional `value` key.
                        Map<String, Object> props = new LinkedHashMap<>();
                        props.put("value", jsonNodeToObject(val));
                        t.setUnknownProps(props);
                    }
                    break;
            }
            return t;
        }

        private static Object jsonNodeToObject(JsonNode n) {
            if (n == null || n.isNull()) return null;
            if (n.isTextual()) return n.asText();
            if (n.isBoolean()) return n.asBoolean();
            if (n.isInt() || n.isLong()) return n.asLong();
            if (n.isFloatingPointNumber()) return n.asDouble();
            if (n.isArray()) {
                List<Object> list = new ArrayList<>();
                n.forEach(c -> list.add(jsonNodeToObject(c)));
                return list;
            }
            if (n.isObject()) {
                Map<String, Object> map = new LinkedHashMap<>();
                n.fields().forEachRemaining(e -> map.put(e.getKey(), jsonNodeToObject(e.getValue())));
                return map;
            }
            return n.asText();
        }
    }
}
