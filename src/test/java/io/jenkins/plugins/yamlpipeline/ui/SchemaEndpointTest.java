package io.jenkins.plugins.yamlpipeline.ui;

import org.htmlunit.FailingHttpStatusCodeException;
import org.htmlunit.HttpMethod;
import org.htmlunit.WebRequest;
import org.htmlunit.WebResponse;
import io.jenkins.plugins.yamlpipeline.registry.StepRegistry;
import org.junit.jupiter.api.Test;
import org.jvnet.hudson.test.JenkinsRule;
import org.jvnet.hudson.test.MockAuthorizationStrategy;
import org.jvnet.hudson.test.junit.jupiter.WithJenkins;

import java.net.URL;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Phase 8b "completely done": HTTP-level contract for the schema endpoint.
 *
 * <p>Verifies:
 * <ul>
 *   <li>{@code GET /pipeline-as-yaml-ng/schema} returns
 *       {@code application/schema+json} with an {@code ETag} and a
 *       {@code Cache-Control: no-cache} header.</li>
 *   <li>A second GET with matching {@code If-None-Match} returns {@code 304}.</li>
 *   <li>{@code POST /pipeline-as-yaml-ng/refreshSchema} requires ADMINISTER.</li>
 * </ul>
 */
@WithJenkins
class SchemaEndpointTest {

    @Test void schema_endpoint_setsContentTypeAndEtag(JenkinsRule rule) throws Exception {
        // Force the registry to be populated once so the response body is stable.
        StepRegistry.instance().refresh();

        JenkinsRule.WebClient wc = rule.createWebClient();
        WebRequest req = new WebRequest(new URL(rule.getURL(), "pipeline-as-yaml-ng/schema"));
        WebResponse rsp = wc.loadWebResponse(req);

        assertEquals(200, rsp.getStatusCode());
        String contentType = rsp.getContentType();
        assertNotNull(contentType, "Content-Type must be set");
        assertTrue(contentType.startsWith("application/schema+json"),
                "Content-Type must be application/schema+json, got: " + contentType);

        String etag = rsp.getResponseHeaderValue("ETag");
        assertNotNull(etag, "ETag header must be present");
        assertTrue(etag.startsWith("\"") && etag.endsWith("\""),
                "ETag must be a quoted opaque string, got: " + etag);

        String cache = rsp.getResponseHeaderValue("Cache-Control");
        assertNotNull(cache, "Cache-Control must be set");
        assertTrue(cache.contains("no-cache"),
                "Cache-Control must include no-cache, got: " + cache);
    }

    @Test void schema_endpoint_returns304_onMatchingIfNoneMatch(JenkinsRule rule) throws Exception {
        StepRegistry.instance().refresh();
        JenkinsRule.WebClient wc = rule.createWebClient();

        // First request: capture ETag.
        WebRequest first = new WebRequest(new URL(rule.getURL(), "pipeline-as-yaml-ng/schema"));
        WebResponse firstRsp = wc.loadWebResponse(first);
        String etag = firstRsp.getResponseHeaderValue("ETag");
        assertNotNull(etag);

        // Second request with If-None-Match.
        WebRequest second = new WebRequest(new URL(rule.getURL(), "pipeline-as-yaml-ng/schema"));
        second.setAdditionalHeader("If-None-Match", etag);
        WebResponse secondRsp = wc.loadWebResponse(second);
        assertEquals(304, secondRsp.getStatusCode(),
                "matching If-None-Match must produce 304 Not Modified");
    }

    @Test void refreshSchema_requiresAdminister_andPost(JenkinsRule rule) throws Exception {
        // Lock down: anonymous gets only READ; alice gets nothing extra.
        rule.jenkins.setSecurityRealm(rule.createDummySecurityRealm());
        rule.jenkins.setAuthorizationStrategy(new MockAuthorizationStrategy()
                .grant(jenkins.model.Jenkins.READ).everywhere().toEveryone());
        rule.jenkins.setCrumbIssuer(null); // simplify the assertion to permission-only

        JenkinsRule.WebClient anon = rule.createWebClient();
        anon.getOptions().setThrowExceptionOnFailingStatusCode(true);

        WebRequest req = new WebRequest(new URL(rule.getURL(), "pipeline-as-yaml-ng/refreshSchema"),
                HttpMethod.POST);

        FailingHttpStatusCodeException ex = assertThrows(FailingHttpStatusCodeException.class,
                () -> anon.getPage(req),
                "anonymous POST must be rejected (no ADMINISTER)");
        assertTrue(ex.getStatusCode() == 403 || ex.getStatusCode() == 401,
                "expected 401/403 for anonymous, got: " + ex.getStatusCode());
    }
}
