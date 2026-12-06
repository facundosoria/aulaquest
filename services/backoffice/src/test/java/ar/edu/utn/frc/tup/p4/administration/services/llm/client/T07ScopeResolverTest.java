package ar.edu.utn.frc.tup.p4.administration.services.llm.client;

import ar.edu.utn.frc.tup.p4.administration.configs.llm.client.T07ClientProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpRequest;
import org.springframework.mock.http.client.MockClientHttpRequest;

import java.net.URI;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Unit tests of the scope chosen for each T07 route group (C1, agreed on 2026-10-06).
 */
@Tag("unit")
class T07ScopeResolverTest {

    private static final String BASE_PATH = "/api/llm";
    private static final String GOLDEN_SET = "llm.golden-set.manage";
    private static final String INSTITUTIONAL = "llm.institutional-calibration.manage";
    private static final String ASSIGNMENT = "llm.model-assignment.manage";
    private static final String RUBRIC_TEMPLATE = "llm.rubric-template.manage";

    private T07ClientProperties.Scopes scopes;

    @BeforeEach
    void setUp() {
        scopes = new T07ClientProperties.Scopes();
    }

    private static MockClientHttpRequest request(String path) {
        return new MockClientHttpRequest(HttpMethod.GET, URI.create("http://gateway:8080" + path));
    }

    @ParameterizedTest(name = "{0} -> {1}")
    @CsvSource({
            "/api/llm/admin/institutional-calibration/profile, " + INSTITUTIONAL,
            "/api/llm/admin/institutional-calibration, " + INSTITUTIONAL,
            "/api/llm/model-assignments/TUTOR, " + ASSIGNMENT,
            "/api/llm/model-assignments/TUTOR/candidates, " + ASSIGNMENT,
            "/api/llm/admin/rubric-templates/r-1/publish, " + RUBRIC_TEMPLATE,
            "/api/llm/admin/provider-credentials/c-1/deployments, " + GOLDEN_SET,
            "/api/llm/admin/providers, " + GOLDEN_SET,
            "/api/llm/admin/evaluator-models/active, " + GOLDEN_SET,
            "/api/llm/admin/model-adapters, " + GOLDEN_SET,
            "/api/llm/courses/CURS-2W2/calibrations/run-1/activate, " + GOLDEN_SET,
            "/api/llm/courses/CURS-2W2/active-calibration, " + GOLDEN_SET
    })
    @DisplayName("Each T07 route group gets the scope agreed in C1")
    void apply_routeOfEachGroup_returnsItsScope(String path, String expectedScope) {
        // GIVEN
        T07ScopeResolver resolver = new T07ScopeResolver(BASE_PATH, scopes);

        // WHEN
        String scope = resolver.apply(request(path));

        // THEN
        assertEquals(expectedScope, scope);
    }

    @Test
    @DisplayName("A route that only starts like a group name is not part of that group")
    void apply_routeSharingOnlyThePrefixText_returnsGoldenSet() {
        // GIVEN
        T07ScopeResolver resolver = new T07ScopeResolver(BASE_PATH, scopes);

        // WHEN
        String scope = resolver.apply(request("/api/llm/model-assignments-history"));

        // THEN
        assertEquals(GOLDEN_SET, scope);
    }

    @Test
    @DisplayName("A base path with a trailing slash resolves the same groups")
    void apply_basePathWithTrailingSlash_returnsTheGroupScope() {
        // GIVEN
        T07ScopeResolver resolver = new T07ScopeResolver("/api/llm/", scopes);

        // WHEN
        String scope = resolver.apply(request("/api/llm/model-assignments/TUTOR"));

        // THEN
        assertEquals(ASSIGNMENT, scope);
    }

    @Test
    @DisplayName("A path without the base path is matched as already relative")
    void apply_pathWithoutBasePath_matchesTheRelativeRoute() {
        // GIVEN
        T07ScopeResolver resolver = new T07ScopeResolver(BASE_PATH, scopes);

        // WHEN
        String scope = resolver.apply(request("/admin/institutional-calibration/profile"));

        // THEN
        assertEquals(INSTITUTIONAL, scope);
    }

    @Test
    @DisplayName("An empty base path leaves the request path untouched")
    void apply_emptyBasePath_matchesTheFullPath() {
        // GIVEN
        T07ScopeResolver resolver = new T07ScopeResolver("", scopes);

        // WHEN
        String scope = resolver.apply(request("/admin/rubric-templates"));

        // THEN
        assertEquals(RUBRIC_TEMPLATE, scope);
    }

    @Test
    @DisplayName("A null base path leaves the request path untouched")
    void apply_nullBasePath_matchesTheFullPath() {
        // GIVEN
        T07ScopeResolver resolver = new T07ScopeResolver(null, scopes);

        // WHEN
        String scope = resolver.apply(request("/model-assignments/EVALUATOR"));

        // THEN
        assertEquals(ASSIGNMENT, scope);
    }

    @Test
    @DisplayName("A request without a path falls back to the golden-set scope")
    void apply_requestWithoutPath_returnsGoldenSet() {
        // GIVEN
        T07ScopeResolver resolver = new T07ScopeResolver(BASE_PATH, scopes);
        MockClientHttpRequest opaque = new MockClientHttpRequest(HttpMethod.GET, URI.create("urn:t07"));

        // WHEN
        String scope = resolver.apply(opaque);

        // THEN
        assertEquals(GOLDEN_SET, scope);
    }

    @Test
    @DisplayName("Configured scopes replace the defaults")
    void apply_configuredScopes_returnsTheConfiguredValue() {
        // GIVEN
        scopes.setInstitutionalCalibration("custom.institutional");
        T07ScopeResolver resolver = new T07ScopeResolver(BASE_PATH, scopes);

        // WHEN
        String scope = resolver.apply(request("/api/llm/admin/institutional-calibration/profile"));

        // THEN
        assertEquals("custom.institutional", scope);
    }

    @Test
    @DisplayName("Null scopes fall back to the scopes agreed with T07")
    void apply_nullScopes_usesTheDefaultScopes() {
        // GIVEN
        T07ScopeResolver resolver = new T07ScopeResolver(BASE_PATH, null);

        // WHEN
        String scope = resolver.apply(request("/api/llm/admin/institutional-calibration/profile"));

        // THEN
        assertEquals(INSTITUTIONAL, scope);
    }

    @Test
    @DisplayName("A null request falls back to the golden-set scope")
    void apply_nullRequest_returnsGoldenSet() {
        // GIVEN
        T07ScopeResolver resolver = new T07ScopeResolver(BASE_PATH, scopes);

        // WHEN
        String scope = resolver.apply(null);

        // THEN
        assertEquals(GOLDEN_SET, scope);
    }

    @Test
    @DisplayName("A request without URI falls back to the golden-set scope")
    void apply_requestWithoutUri_returnsGoldenSet() {
        // GIVEN
        T07ScopeResolver resolver = new T07ScopeResolver(BASE_PATH, scopes);
        HttpRequest noUri = mock(HttpRequest.class);
        when(noUri.getURI()).thenReturn(null);

        // WHEN
        String scope = resolver.apply(noUri);

        // THEN
        assertEquals(GOLDEN_SET, scope);
    }

    @Test
    @DisplayName("A base path with several trailing slashes resolves the same groups")
    void apply_basePathWithSeveralTrailingSlashes_returnsTheGroupScope() {
        // GIVEN
        T07ScopeResolver resolver = new T07ScopeResolver("/api/llm//", scopes);

        // WHEN
        String scope = resolver.apply(request("/api/llm/admin/rubric-templates/r-1"));

        // THEN
        assertEquals(RUBRIC_TEMPLATE, scope);
    }

    @Test
    @DisplayName("A group whose scope is blank falls back to the configured golden-set scope")
    void apply_blankGroupScope_returnsTheGoldenSetScope() {
        // GIVEN
        scopes.setModelAssignment("  ");
        T07ScopeResolver resolver = new T07ScopeResolver(BASE_PATH, scopes);

        // WHEN
        String scope = resolver.apply(request("/api/llm/model-assignments/TUTOR"));

        // THEN
        assertEquals(GOLDEN_SET, scope);
    }

    @Test
    @DisplayName("With every scope blank it still returns the default golden-set scope, never null")
    void apply_blankGroupAndGoldenSetScopes_returnsTheDefaultGoldenSetScope() {
        // GIVEN
        scopes.setInstitutionalCalibration(null);
        scopes.setGoldenSet("");
        T07ScopeResolver resolver = new T07ScopeResolver(BASE_PATH, scopes);

        // WHEN
        String scope = resolver.apply(request("/api/llm/admin/institutional-calibration/profile"));

        // THEN
        assertEquals(T07ScopeResolver.DEFAULT_GOLDEN_SET_SCOPE, scope);
    }
}
