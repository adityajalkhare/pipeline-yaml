package io.jenkins.plugins.pipeline_as_yaml_ng.ui;

import edu.umd.cs.findbugs.annotations.NonNull;
import hudson.Extension;
import hudson.model.Action;
import hudson.model.RootAction;
import io.jenkins.plugins.pipeline_as_yaml_ng.definition.YamlParseException;
import io.jenkins.plugins.pipeline_as_yaml_ng.definition.YamlParser;
import io.jenkins.plugins.pipeline_as_yaml_ng.generator.GroovyGenerator;
import io.jenkins.plugins.pipeline_as_yaml_ng.generator.GroovyToYamlConverter;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.PipelineRoot;
import io.jenkins.plugins.pipeline_as_yaml_ng.validation.ValidationIssue;
import io.jenkins.plugins.pipeline_as_yaml_ng.validation.YamlValidator;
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
            GroovyGenerator generator = new GroovyGenerator();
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
        return HttpResponses.plainText(JsonSchemaGenerator.generate());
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
