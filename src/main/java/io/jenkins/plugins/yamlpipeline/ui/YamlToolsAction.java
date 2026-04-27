package io.jenkins.plugins.yamlpipeline.ui;

import edu.umd.cs.findbugs.annotations.NonNull;
import hudson.Extension;
import hudson.model.Action;
import hudson.model.RootAction;
import io.jenkins.plugins.yamlpipeline.definition.YamlParseException;
import io.jenkins.plugins.yamlpipeline.definition.YamlParser;
import io.jenkins.plugins.yamlpipeline.converter.YamlToGroovyConverter;
import io.jenkins.plugins.yamlpipeline.converter.GroovyToYamlConverter;
import io.jenkins.plugins.yamlpipeline.model.PipelineRoot;
import io.jenkins.plugins.yamlpipeline.validation.ValidationIssue;
import io.jenkins.plugins.yamlpipeline.validation.YamlValidator;
import jenkins.model.Jenkins;
import org.kohsuke.stapler.HttpResponse;
import org.kohsuke.stapler.HttpResponses;
import org.kohsuke.stapler.Stapler;
import org.kohsuke.stapler.StaplerRequest2;
import org.kohsuke.stapler.StaplerResponse2;
import org.kohsuke.stapler.interceptor.RequirePOST;

import jakarta.servlet.ServletException;
import java.io.IOException;
import java.util.List;

/** YAML tools endpoint (generate, validate, convert, schema) at {@code /pipeline-as-yaml-ng/}. */
@Extension
public class YamlToolsAction implements RootAction {

    @Override public String getIconFileName() { return null; }
    @Override public String getDisplayName() { return "YAML Pipeline Tools"; }
    @Override public String getUrlName() { return "pipeline-as-yaml-ng"; }

    @RequirePOST
    public HttpResponse doGenerate() {
        Jenkins.get().checkPermission(Jenkins.READ);

        String yaml = Stapler.getCurrentRequest2().getParameter("yaml");
        if (yaml == null || yaml.isBlank()) return jsonError(400, "yaml parameter is required");

        try {
            YamlParser parser = new YamlParser();
            PipelineRoot root = parser.parse(yaml);
            YamlToGroovyConverter generator = new YamlToGroovyConverter();
            String groovy = generator.generate(root);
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
        // Phase 8b: serve a registry-driven schema when the plugin is running on a live
        // Jenkins controller. Falls back to the static permissive schema when the
        // registry is empty (offline / SchemaStore copy).
        //
        // Stale-detection: refresh the registry transparently when the plugin set has
        // changed since the last build, since `ExtensionList<StepDescriptor>` change
        // events are NOT reliably propagated by Jenkins on dynamic plugin install
        // (notably for plugins contributing steps via MetaStep + @Symbol adapters).
        io.jenkins.plugins.yamlpipeline.registry.StepRegistry registry =
                io.jenkins.plugins.yamlpipeline.registry.StepRegistry.instance();
        registry.refreshIfStale();

        String schema = JsonSchemaGenerator.generate(registry);
        String etag = "\"" + Integer.toHexString(schema.hashCode()) + "-" + schema.length() + "\"";

        return new HttpResponse() {
            @Override public void generateResponse(StaplerRequest2 req2, StaplerResponse2 rsp, Object node) throws IOException, ServletException {
                String ifNoneMatch = req2.getHeader("If-None-Match");
                if (etag.equals(ifNoneMatch)) {
                    rsp.setStatus(304);
                    rsp.setHeader("ETag", etag);
                    rsp.setHeader("Cache-Control", "no-cache, must-revalidate");
                    return;
                }
                rsp.setStatus(200);
                // application/schema+json is the IANA-registered media type for JSON Schema
                // documents; VS Code's YAML extension and IntelliJ both recognize it without
                // content sniffing. Charset suffix is required for browsers to render inline.
                rsp.setContentType("application/schema+json;charset=UTF-8");
                rsp.setHeader("ETag", etag);
                rsp.setHeader("Cache-Control", "no-cache, must-revalidate");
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
        io.jenkins.plugins.yamlpipeline.registry.StepRegistry.instance().refresh();
        return HttpResponses.plainText("ok");
    }

    @RequirePOST
    public HttpResponse doGroovyToYaml() {
        Jenkins.get().checkPermission(Jenkins.READ);
        String groovy = Stapler.getCurrentRequest2().getParameter("groovy");
        if (groovy == null || groovy.isBlank()) return jsonError(400, "groovy parameter is required");
        try {
            String yaml = GroovyToYamlConverter.convert(groovy);
            return HttpResponses.plainText(yaml);
        } catch (Exception e) {
            return jsonError(400, e.getMessage());
        }
    }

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
