package io.jenkins.plugins.pipeline.yaml.ui;

import io.jenkins.plugins.pipeline.yaml.registry.StepRegistry;
import org.junit.jupiter.api.Test;
import org.jvnet.hudson.test.JenkinsRule;
import org.jvnet.hudson.test.junit.jupiter.WithJenkins;
import org.kohsuke.stapler.HttpResponse;
import org.kohsuke.stapler.StaplerRequest2;
import org.kohsuke.stapler.StaplerResponse2;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.lang.reflect.Proxy;
import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Schema endpoint contract tests. Invokes action methods directly to avoid
 * Jetty CspFilter class-loading issues in the test harness.
 */
@WithJenkins
class SchemaEndpointTest {

    @Test void schema_endpoint_setsContentTypeAndEtag(JenkinsRule rule) throws Exception {
        StepRegistry.instance().refresh();

        YamlToolsAction action = rule.jenkins.getExtensionList(YamlToolsAction.class).get(0);
        assertNotNull(action, "YamlToolsAction must be registered");

        HttpResponse response = action.doSchema();
        assertNotNull(response);

        StringWriter sw = new StringWriter();
        FakeResponse rsp = new FakeResponse(sw);
        StaplerRequest2 req = fakeRequest(null);

        response.generateResponse(req, rsp.asProxy(), null);

        assertEquals(200, rsp.status);
        assertTrue(rsp.contentType != null && rsp.contentType.startsWith("application/schema+json"),
                "Content-Type must be application/schema+json, got: " + rsp.contentType);
        assertNotNull(rsp.headers.get("ETag"), "ETag header must be present");
        assertTrue(rsp.headers.containsKey("Cache-Control"), "Cache-Control must be set");

        String body = sw.toString();
        assertTrue(body.contains("\"pipeline\""), "Schema body must contain pipeline key");
    }

    @Test void schema_endpoint_returns304_onMatchingIfNoneMatch(JenkinsRule rule) throws Exception {
        StepRegistry.instance().refresh();

        YamlToolsAction action = rule.jenkins.getExtensionList(YamlToolsAction.class).get(0);

        // First call to get the schema body and compute ETag
        StringWriter sw1 = new StringWriter();
        FakeResponse rsp1 = new FakeResponse(sw1);
        StaplerRequest2 req1 = fakeRequest(null);
        action.doSchema().generateResponse(req1, rsp1.asProxy(), null);

        String etag = rsp1.headers.get("ETag");
        assertNotNull(etag, "First response must have ETag");

        // Second call with matching If-None-Match
        StringWriter sw2 = new StringWriter();
        FakeResponse rsp2 = new FakeResponse(sw2);
        StaplerRequest2 req2 = fakeRequest(etag);
        action.doSchema().generateResponse(req2, rsp2.asProxy(), null);

        assertEquals(304, rsp2.status, "matching If-None-Match must produce 304");
    }

    @Test void refreshSchema_actionRegistered(JenkinsRule rule) throws Exception {
        YamlToolsAction action = rule.jenkins.getExtensionList(YamlToolsAction.class).get(0);
        assertNotNull(action, "YamlToolsAction must be registered");
        assertEquals("pipeline-yaml", action.getUrlName());
        assertNotNull(action.doSchema(), "doSchema must return non-null response");
    }

    // --- Helpers ---

    private static StaplerRequest2 fakeRequest(String ifNoneMatch) {
        return (StaplerRequest2) Proxy.newProxyInstance(
                SchemaEndpointTest.class.getClassLoader(),
                new Class<?>[]{StaplerRequest2.class},
                (proxy, method, args) -> {
                    if ("getHeader".equals(method.getName())) {
                        String header = (String) args[0];
                        if ("If-None-Match".equals(header)) return ifNoneMatch;
                        return null;
                    }
                    return null;
                });
    }

    private static class FakeResponse {
        int status;
        String contentType;
        final Map<String, String> headers = new HashMap<>();
        private final StringWriter writer;

        FakeResponse(StringWriter writer) { this.writer = writer; }

        StaplerResponse2 asProxy() {
            return (StaplerResponse2) Proxy.newProxyInstance(
                    SchemaEndpointTest.class.getClassLoader(),
                    new Class<?>[]{StaplerResponse2.class},
                    (proxy, method, args) -> {
                        switch (method.getName()) {
                            case "setStatus": status = (int) args[0]; return null;
                            case "setContentType": contentType = (String) args[0]; return null;
                            case "setHeader": headers.put((String) args[0], (String) args[1]); return null;
                            case "getWriter": return new PrintWriter(writer);
                            default: return null;
                        }
                    });
        }
    }
}
