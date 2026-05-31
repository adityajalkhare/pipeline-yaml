package io.jenkins.plugins.pipeline.yaml.ui;

import edu.umd.cs.findbugs.annotations.NonNull;
import hudson.Extension;
import hudson.model.Action;
import hudson.model.RootAction;
import io.jenkins.plugins.pipeline.yaml.definition.YamlParseException;
import io.jenkins.plugins.pipeline.yaml.definition.YamlParser;
import io.jenkins.plugins.pipeline.yaml.converter.forward.DeclarativeForwardConverter;
import io.jenkins.plugins.pipeline.yaml.converter.forward.ScriptedForwardConverter;
import io.jenkins.plugins.pipeline.yaml.converter.reverse.DeclarativeReverseConverter;
import io.jenkins.plugins.pipeline.yaml.converter.reverse.DeclarativeYamlEmitter;
import io.jenkins.plugins.pipeline.yaml.model.PipelineRoot;
import io.jenkins.plugins.pipeline.yaml.validation.ValidationIssue;
import io.jenkins.plugins.pipeline.yaml.validation.YamlValidator;
import jenkins.model.Jenkins;
import org.jenkinsci.plugins.structs.describable.DescribableModel;
import org.jenkinsci.plugins.structs.describable.DescribableParameter;
import org.jenkinsci.plugins.workflow.steps.StepDescriptor;
import org.kohsuke.stapler.HttpResponse;
import org.kohsuke.stapler.HttpResponses;
import org.kohsuke.stapler.Stapler;
import org.kohsuke.stapler.StaplerRequest2;
import org.kohsuke.stapler.StaplerResponse2;
import org.kohsuke.stapler.interceptor.RequirePOST;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.ServletException;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** YAML tools endpoint (generate, validate, convert, schema) at {@code /pipeline-yaml/}. */
@Extension
public class YamlToolsAction implements RootAction {

    @Override public String getIconFileName() { return null; }
    @Override public String getDisplayName() { return "YAML Pipeline Tools"; }
    @Override public String getUrlName() { return "pipeline-yaml"; }

    @RequirePOST
    public HttpResponse doGenerate() {
        Jenkins.get().checkPermission(Jenkins.READ);

        String yaml = Stapler.getCurrentRequest2().getParameter("yaml");
        if (yaml == null || yaml.isBlank()) return jsonError(400, "yaml parameter is required");

        try {
            YamlParser parser = new YamlParser();
            PipelineRoot root = parser.parse(yaml);
            String groovy = root.getScripted() != null
                    ? new ScriptedForwardConverter().generate(root)
                    : new DeclarativeForwardConverter().generate(root);
            return HttpResponses.plainText(groovy);
        } catch (YamlParseException e) {
            return jsonError(400, e.getMessage());
        }
    }

    @RequirePOST
    public HttpResponse doValidate() {
        Jenkins.get().checkPermission(Jenkins.READ);

        String yaml = Stapler.getCurrentRequest2().getParameter("yaml");
        YamlValidator validator = new YamlValidator();
        List<ValidationIssue> issues = validator.validate(yaml != null ? yaml : "");

        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < issues.size(); i++) {
            if (i > 0) sb.append(",");
            ValidationIssue issue = issues.get(i);
            sb.append("{\"severity\":").append(jsonString(issue.getSeverity().name()))
              .append(",\"line\":").append(issue.getLine())
              .append(",\"path\":").append(jsonString(issue.getPath()))
              .append(",\"message\":").append(jsonString(issue.getMessage()))
              .append("}");
        }
        sb.append("]");
        return jsonResponse(200, sb.toString());
    }

    public HttpResponse doSchema() {
        Jenkins.get().checkPermission(Jenkins.READ);

        String result;
        try {
            io.jenkins.plugins.pipeline.yaml.registry.StepRegistry registry =
                    io.jenkins.plugins.pipeline.yaml.registry.StepRegistry.instance();
            registry.refreshIfStale();
            result = JsonSchemaGenerator.generate(registry);
        } catch (Exception e) {
            // Harness or early-init: fall back to static schema
            result = JsonSchemaGenerator.generate();
        }
        final String schema = result;

        String etag = "\"" + Integer.toHexString(schema.hashCode()) + "-" + schema.length() + "\"";

        return new HttpResponse() {
            @Override public void generateResponse(StaplerRequest2 req2, StaplerResponse2 rsp, Object node) throws IOException, ServletException {
                String ifNoneMatch = req2.getHeader("If-None-Match");
                if (etag.equals(ifNoneMatch)) {
                    rsp.setStatus(304);
                    rsp.setHeader("ETag", etag);
                    rsp.setHeader("Cache-Control", "no-cache");
                    return;
                }
                rsp.setStatus(200);
                // application/schema+json is the IANA-registered media type for JSON Schema
                // documents; VS Code's YAML extension and IntelliJ both recognize it without
                // content sniffing. Charset suffix is required for browsers to render inline.
                rsp.setContentType("application/schema+json;charset=UTF-8");
                rsp.setHeader("ETag", etag);
                rsp.setHeader("Cache-Control", "no-cache");
                rsp.getWriter().write(schema);
            }
        };
    }

    /**
     * Forces a full registry refresh and returns 200 OK. Useful after manually
     * installing a plugin via the Plugin Manager when the auto stale-detection
     * fingerprint hasn't tripped yet (e.g. plugin replaced same-version, or
     * configured via JCasC without a controller restart). Requires ADMINISTER
     * because refresh() walks every Descriptor on the controller.
     */
    @RequirePOST
    public HttpResponse doRefreshSchema() {
        Jenkins.get().checkPermission(Jenkins.ADMINISTER);
        io.jenkins.plugins.pipeline.yaml.registry.StepRegistry.instance().refresh();
        return HttpResponses.plainText("ok");
    }

    @RequirePOST
    public HttpResponse doGroovyToYaml() {
        Jenkins.get().checkPermission(Jenkins.READ);
        String groovy = Stapler.getCurrentRequest2().getParameter("groovy");
        if (groovy == null || groovy.isBlank()) return jsonError(400, "groovy parameter is required");
        String engine = Stapler.getCurrentRequest2().getParameter("engine");
        try {
            String yaml = "ast".equals(engine)
                    ? DeclarativeYamlEmitter.convertGroovyToYaml(groovy)
                    : DeclarativeReverseConverter.convert(groovy);
            return HttpResponses.plainText(yaml);
        } catch (Exception e) {
            return jsonError(400, e.getMessage());
        }
    }

    /**
     * Serves a JSON document describing every registered pipeline step's parameters,
     * types, and whether it accepts a block argument. Used by the reverse converter
     * and editor tooling.
     *
     * Endpoint: GET /pipeline-yaml/steps
     */
    public HttpResponse doSteps() {
        Jenkins.get().checkPermission(Jenkins.READ);

        Map<String, Object> schema = buildStepSchema();
        final String json;
        try {
            json = STEPS_MAPPER.writerWithDefaultPrettyPrinter().writeValueAsString(schema);
        } catch (Exception e) {
            throw new RuntimeException("Failed to serialize step schema", e);
        }

        String etag = "\"steps-" + Integer.toHexString(json.hashCode()) + "-" + json.length() + "\"";

        return new HttpResponse() {
            @Override
            public void generateResponse(StaplerRequest2 req, StaplerResponse2 rsp, Object node)
                    throws IOException, ServletException {
                String ifNoneMatch = req.getHeader("If-None-Match");
                if (etag.equals(ifNoneMatch)) {
                    rsp.setStatus(304);
                    rsp.setHeader("ETag", etag);
                    rsp.setHeader("Cache-Control", "no-cache");
                    return;
                }
                rsp.setStatus(200);
                rsp.setContentType("application/json;charset=UTF-8");
                rsp.setHeader("ETag", etag);
                rsp.setHeader("Cache-Control", "no-cache");
                rsp.getWriter().write(json);
            }
        };
    }

    /**
     * Builds a map of all registered pipeline steps with parameter metadata.
     * Can be called programmatically by the reverse converter.
     */
    public static Map<String, Object> buildStepSchema() {
        Map<String, Object> schema = new LinkedHashMap<>();
        for (StepDescriptor sd : StepDescriptor.all()) {
            String functionName = sd.getFunctionName();
            if (functionName == null || functionName.isEmpty()) continue;
            try {
                DescribableModel<?> model = DescribableModel.of(sd.clazz);
                Map<String, Object> params = new LinkedHashMap<>();
                for (DescribableParameter p : model.getParameters()) {
                    Map<String, Object> paramInfo = new LinkedHashMap<>();
                    paramInfo.put("type", p.getErasedType().getSimpleName());
                    paramInfo.put("required", p.isRequired());
                    paramInfo.put("deprecated", p.isDeprecated());
                    params.put(p.getName(), paramInfo);
                }
                Map<String, Object> stepInfo = new LinkedHashMap<>();
                stepInfo.put("takesBlock", sd.takesImplicitBlockArgument());
                stepInfo.put("displayName", sd.getDisplayName());
                stepInfo.put("parameters", params);
                schema.put(functionName, stepInfo);
            } catch (Exception ignored) {
                // Some steps don't have a clean DescribableModel - skip them
            }
        }
        return schema;
    }

    private static final ObjectMapper STEPS_MAPPER = new ObjectMapper();

    private static HttpResponse jsonResponse(int status, String json) {
        return new HttpResponse() {
            @Override public void generateResponse(StaplerRequest2 req2, StaplerResponse2 rsp, Object node) throws IOException, ServletException {
                rsp.setStatus(status);
                rsp.setContentType("application/json;charset=UTF-8");
                rsp.getWriter().write(json);
            }
        };
    }

    private static HttpResponse jsonError(int status, String message) {
        return jsonResponse(status, "{\"error\":" + jsonString(message) + "}");
    }

    private static String jsonString(String s) {
        if (s == null) return "null";
        return "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"")
                .replace("\n", "\\n").replace("\r", "\\r").replace("\t", "\\t") + "\"";
    }
}
