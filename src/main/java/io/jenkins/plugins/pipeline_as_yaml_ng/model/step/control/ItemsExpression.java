package io.jenkins.plugins.pipeline_as_yaml_ng.model.step.control;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import com.fasterxml.jackson.databind.deser.std.StdDeserializer;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

/**
 * Represents the {@code items:} field of an {@code each:} block.
 *
 * Supports four forms - pick whichever is clearest for your use case:
 *
 * <pre>
 * # 1. Static YAML list - no quoting needed
 * items: [api, ui, worker]
 *
 * # 2. Jenkins parameter - tokenizes on comma by default
 * items:
 *   param: SRVC
 *   tokenize: ","
 *
 * # 3. Environment variable - tokenizes on colon by default
 * items:
 *   env: MODULES
 *   tokenize: ":
 *
 * # 4. Explicit Groovy expression - escape hatch for anything else
 * items:
 *   expr: "readFile('services.txt').trim().split('\\n')"
 *
 * # 5. Plain string (backward-compatible) - verbatim Groovy expression
 * items: "params.SRVC.split(',')"
 * </pre>
 *
 * All forms produce a valid Groovy expression used as the receiver of {@code .each {}}.
 */
@JsonDeserialize(using = ItemsExpression.Deserializer.class)
public final class ItemsExpression {

    private final String raw;          // plain string or expr: value
    private final List<String> list;   // static YAML list
    private final String param;        // param: NAME
    private final String env;          // env: NAME
    private final String tokenize;      // optional tokenize delimiter

    private ItemsExpression(String raw, List<String> list, String param, String env, String tokenize) {
        this.raw      = raw;
        this.list     = list;
        this.param    = param;
        this.env      = env;
        this.tokenize = tokenize;
    }

    public static ItemsExpression ofRaw(String expr) {
        return new ItemsExpression(expr, null, null, null, null);
    }

    public static ItemsExpression ofList(List<String> list) {
        return new ItemsExpression(null, list, null, null, null);
    }

    public static ItemsExpression ofParam(String name, String tokenize) {
        return new ItemsExpression(null, null, name, null, tokenize);
    }

    public static ItemsExpression ofEnv(String name, String tokenize) {
        return new ItemsExpression(null, null, null, name, tokenize);
    }

    /**
     * Returns the Groovy expression for this items value, suitable for use as the
     * receiver of {@code .each { as -> }}.
     */
    public String toGroovy() {
        if (raw != null) return raw;

        if (list != null) {
            String elements = list.stream()
                .map(s -> s.contains("${") ? "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\""
                                           : "'" + s.replace("\\", "\\\\").replace("'", "\\'") + "'")
                .collect(Collectors.joining(", "));
            return "[" + elements + "]";
        }

        if (param != null) {
            String base = "params." + param;
            return tokenize != null ? base + ".tokenize('" + escapeSingleQuote(tokenize) + "')" : base;
        }

        if (env != null) {
            String base = "env." + env;
            return tokenize != null ? base + ".tokenize('" + escapeSingleQuote(tokenize) + "')" : base;
        }

        return "[]";
    }

    private static String escapeSingleQuote(String s) {
        return s.replace("\\", "\\\\").replace("'", "\\'");
    }

    // -----------------------------------------------------------------------
    // Jackson deserializer
    // -----------------------------------------------------------------------

    public static class Deserializer extends StdDeserializer<ItemsExpression> {
        public Deserializer() { super(ItemsExpression.class); }

        @Override
        public ItemsExpression deserialize(JsonParser p, DeserializationContext ctx) throws IOException {
            JsonNode node = p.getCodec().readTree(p);

            // Plain string - verbatim Groovy expression (backward-compatible)
            if (node.isTextual()) {
                return ItemsExpression.ofRaw(node.asText());
            }

            // YAML list: items: [api, ui, worker]
            if (node.isArray()) {
                List<String> list = new ArrayList<>();
                for (JsonNode el : node) list.add(el.asText());
                return ItemsExpression.ofList(list);
            }

            // Structured object
            if (node.isObject()) {
                String tokenize = node.has("tokenize") ? node.get("tokenize").asText() : null;

                // expr: <groovy> - explicit escape hatch
                if (node.has("expr")) {
                    return ItemsExpression.ofRaw(node.get("expr").asText());
                }

                // param: NAME - references params.NAME
                if (node.has("param")) {
                    return ItemsExpression.ofParam(node.get("param").asText(), tokenize);
                }

                // env: NAME - references env.NAME
                if (node.has("env")) {
                    return ItemsExpression.ofEnv(node.get("env").asText(), tokenize);
                }
            }

            return ItemsExpression.ofRaw("[]");
        }
    }
}
