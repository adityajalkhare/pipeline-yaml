package io.jenkins.plugins.pipeline.yaml.model.option;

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
 * A single entry under {@code options:}.
 *
 * Simple boolean flags (e.g. {@code skipDefaultCheckout: true}) are read as
 * {@code kind=SKIP_DEFAULT_CHECKOUT} with no extra fields. Structured options
 * like {@code timeout} carry additional properties.
 *
 * <pre>
 * options:
 *   - timeout:
 *       time: 1
 *       unit: HOURS
 *   - disableConcurrentBuilds: true
 *   - buildDiscarder:
 *       numToKeep: 10
 * </pre>
 */
@JsonDeserialize(using = PipelineOption.Deserializer.class)
public class PipelineOption {

    public enum Kind {
        TIMEOUT, RETRY, TIMESTAMPS, SKIP_DEFAULT_CHECKOUT,
        SKIP_STAGES_AFTER_UNSTABLE, PRESERVE_STASHES,
        DISABLE_CONCURRENT_BUILDS, ANSI_COLOR, BUILD_DISCARDER,
        CHECKOUT_TO_SUBDIRECTORY, QUIET_PERIOD, RATE_LIMIT,
        NEW_CONTAINER_PER_STAGE, DISABLE_RESUME, THROTTLE_CONCURRENT_BUILDS,
        PARALLELS_ALWAYS_FAIL_FAST, RETRY_NO_FAIL_FAST, UNKNOWN
    }

    private Kind kind;

    // timeout
    private Integer time;
    private String unit;

    // retry
    private Integer count;

    // buildDiscarder
    private Integer numToKeep;
    private Integer daysToKeep;
    private Integer artifactNumToKeep;
    private Integer artifactDaysToKeep;

    // ansiColor
    private String colorMapName;

    // checkoutToSubdirectory
    private String subdirectory;

    // quietPeriod
    private Integer quietPeriod;

    // preserveStashes
    private Integer buildCount;

    public Kind getKind() { return kind; }
    public void setKind(Kind kind) { this.kind = kind; }

    public Integer getTime() { return time; }
    public void setTime(Integer time) { this.time = time; }

    public String getUnit() { return unit; }
    public void setUnit(String unit) { this.unit = unit; }

    public Integer getCount() { return count; }
    public void setCount(Integer count) { this.count = count; }

    public Integer getNumToKeep() { return numToKeep; }
    public void setNumToKeep(Integer numToKeep) { this.numToKeep = numToKeep; }

    public Integer getDaysToKeep() { return daysToKeep; }
    public void setDaysToKeep(Integer daysToKeep) { this.daysToKeep = daysToKeep; }

    public Integer getArtifactNumToKeep() { return artifactNumToKeep; }
    public void setArtifactNumToKeep(Integer artifactNumToKeep) { this.artifactNumToKeep = artifactNumToKeep; }

    public Integer getArtifactDaysToKeep() { return artifactDaysToKeep; }
    public void setArtifactDaysToKeep(Integer artifactDaysToKeep) { this.artifactDaysToKeep = artifactDaysToKeep; }

    public String getColorMapName() { return colorMapName; }
    public void setColorMapName(String colorMapName) { this.colorMapName = colorMapName; }

    public String getSubdirectory() { return subdirectory; }
    public void setSubdirectory(String subdirectory) { this.subdirectory = subdirectory; }

    public Integer getQuietPeriod() { return quietPeriod; }
    public void setQuietPeriod(Integer quietPeriod) { this.quietPeriod = quietPeriod; }

    public Integer getBuildCount() { return buildCount; }
    public void setBuildCount(Integer buildCount) { this.buildCount = buildCount; }

    /** For {@link Kind#UNKNOWN}: original Groovy step name (e.g. {@code lock}). */
    private String unknownType;
    /** For {@link Kind#UNKNOWN}: raw inner property tree preserved verbatim for round-trip. */
    private Map<String, Object> unknownProps;

    public String getUnknownType() { return unknownType; }
    public void setUnknownType(String unknownType) { this.unknownType = unknownType; }

    public Map<String, Object> getUnknownProps() { return unknownProps; }
    public void setUnknownProps(Map<String, Object> unknownProps) { this.unknownProps = unknownProps; }

    // -----------------------------------------------------------------------

    public static class Deserializer extends StdDeserializer<PipelineOption> {

        public Deserializer() { super(PipelineOption.class); }

        @Override
        public PipelineOption deserialize(JsonParser p, DeserializationContext ctx) throws IOException {
            JsonNode node = p.getCodec().readTree(p);
            PipelineOption opt = new PipelineOption();

            if (node.isTextual()) {
                // e.g. "timestamps" or "skipDefaultCheckout"
                applyKindByName(opt, node.asText(), null);
                return opt;
            }

            if (!node.isObject()) {
                return opt;
            }

            Iterator<Map.Entry<String, JsonNode>> fields = node.fields();
            if (!fields.hasNext()) return opt;
            Map.Entry<String, JsonNode> entry = fields.next();
            applyKindByName(opt, entry.getKey(), entry.getValue());
            return opt;
        }

        private void applyKindByName(PipelineOption opt, String key, JsonNode val) {
            switch (key.toLowerCase()) {
                case "timeout":
                    opt.setKind(Kind.TIMEOUT);
                    if (val != null && val.isObject()) {
                        if (val.has("time")) opt.setTime(val.get("time").asInt());
                        if (val.has("unit")) opt.setUnit(val.get("unit").asText());
                    }
                    break;
                case "retry":
                    opt.setKind(Kind.RETRY);
                    if (val != null) {
                        if (val.isInt()) opt.setCount(val.asInt());
                        else if (val.isObject() && val.has("count")) opt.setCount(val.get("count").asInt());
                    }
                    break;
                case "timestamps":
                    opt.setKind(Kind.TIMESTAMPS);
                    break;
                case "skipdefaultcheckout":
                    opt.setKind(Kind.SKIP_DEFAULT_CHECKOUT);
                    break;
                case "skipstagesafterunstable":
                    opt.setKind(Kind.SKIP_STAGES_AFTER_UNSTABLE);
                    break;
                case "preservestashes":
                    opt.setKind(Kind.PRESERVE_STASHES);
                    if (val != null && val.isObject() && val.has("buildCount"))
                        opt.setBuildCount(val.get("buildCount").asInt());
                    break;
                case "disableconcurrentbuilds":
                    opt.setKind(Kind.DISABLE_CONCURRENT_BUILDS);
                    break;
                case "ansicolor":
                    opt.setKind(Kind.ANSI_COLOR);
                    if (val != null) {
                        if (val.isTextual()) opt.setColorMapName(val.asText());
                        else if (val.isObject() && val.has("colorMapName"))
                            opt.setColorMapName(val.get("colorMapName").asText());
                    }
                    break;
                case "builddiscarder":
                    opt.setKind(Kind.BUILD_DISCARDER);
                    if (val != null && val.isObject()) {
                        // Unwrap optional logRotator: wrapper
                        JsonNode lr = val.has("logRotator") ? val.get("logRotator") : val;
                        if (lr != null && lr.isObject()) {
                            // Accept both numToKeep and numToKeepStr forms
                            if (lr.has("numToKeep")) opt.setNumToKeep(lr.get("numToKeep").asInt());
                            else if (lr.has("numToKeepStr")) opt.setNumToKeep(Integer.parseInt(lr.get("numToKeepStr").asText()));
                            if (lr.has("daysToKeep")) opt.setDaysToKeep(lr.get("daysToKeep").asInt());
                            else if (lr.has("daysToKeepStr")) opt.setDaysToKeep(Integer.parseInt(lr.get("daysToKeepStr").asText()));
                            if (lr.has("artifactNumToKeep"))
                                opt.setArtifactNumToKeep(lr.get("artifactNumToKeep").asInt());
                            else if (lr.has("artifactNumToKeepStr"))
                                opt.setArtifactNumToKeep(Integer.parseInt(lr.get("artifactNumToKeepStr").asText()));
                            if (lr.has("artifactDaysToKeep"))
                                opt.setArtifactDaysToKeep(lr.get("artifactDaysToKeep").asInt());
                            else if (lr.has("artifactDaysToKeepStr"))
                                opt.setArtifactDaysToKeep(Integer.parseInt(lr.get("artifactDaysToKeepStr").asText()));
                        }
                    }
                    break;
                case "checkouttosubdirectory":
                    opt.setKind(Kind.CHECKOUT_TO_SUBDIRECTORY);
                    if (val != null && val.isTextual()) opt.setSubdirectory(val.asText());
                    else if (val != null && val.isObject() && val.has("subdirectory"))
                        opt.setSubdirectory(val.get("subdirectory").asText());
                    break;
                case "quietperiod":
                    opt.setKind(Kind.QUIET_PERIOD);
                    if (val != null) opt.setQuietPeriod(val.asInt());
                    break;
                case "newcontainerperstagestage":
                case "newcontainerperstage":
                    opt.setKind(Kind.NEW_CONTAINER_PER_STAGE);
                    break;
                case "disableresume":
                    opt.setKind(Kind.DISABLE_RESUME);
                    break;
                case "parallelsalwaysfailfast":
                    opt.setKind(Kind.PARALLELS_ALWAYS_FAIL_FAST);
                    break;
                default:
                    // Per pitfall #92: typed extension-point deserializers MUST have an UNKNOWN
                    // passthrough so plugin-contributed option types (lock, disableRestartFromStage,
                    // rateLimitBuilds(...), ...) round-trip without code changes. The previous
                    // default silently mis-classified ANY unknown option as QUIET_PERIOD — pure
                    // data corruption with no error signal.
                    opt.setKind(Kind.UNKNOWN);
                    opt.setUnknownType(key);
                    if (val != null && val.isObject()) {
                        Map<String, Object> props = new LinkedHashMap<>();
                        val.fields().forEachRemaining(
                                e -> props.put(e.getKey(), jsonNodeToObject(e.getValue())));
                        opt.setUnknownProps(props);
                    } else if (val != null && !val.isNull()) {
                        Map<String, Object> props = new LinkedHashMap<>();
                        props.put("value", jsonNodeToObject(val));
                        opt.setUnknownProps(props);
                    }
                    break;
            }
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
