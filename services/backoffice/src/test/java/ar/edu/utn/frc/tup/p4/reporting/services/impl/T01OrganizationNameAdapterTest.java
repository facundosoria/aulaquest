package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.common.integration.ServiceTokenException;
import ar.edu.utn.frc.tup.p4.common.integration.ServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.configs.T01ClientProperties;
import ar.edu.utn.frc.tup.p4.reporting.configs.t01.T01OrganizationClientProperties;
import ar.edu.utn.frc.tup.p4.reporting.configs.t01.T01OrganizationRestClientFactory;
import ar.edu.utn.frc.tup.p4.reporting.configs.t01.T01UsersClientProperties;
import ar.edu.utn.frc.tup.p4.reporting.dtos.organization.OrganizationReportProfile;
import com.github.tomakehurst.wiremock.WireMockServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.client.RestClient;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.options;
import static com.github.tomakehurst.wiremock.stubbing.Scenario.STARTED;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Tests of the organization name read from users-service (T01) against a
 * WireMock Gateway: route, service token, display name or name, the cache
 * and the answer to every kind of failure.
 */
@Tag("unit")
@DisplayName("T01OrganizationNameAdapter")
class T01OrganizationNameAdapterTest {

    private static final UUID ORGANIZATION_ID =
            UUID.fromString("10000000-0000-4000-8000-000000000001");
    private static final String AUDIENCE = "users-service";
    private static final String SCOPE = "users.organizations.read";
    private static final String URL = "/api/users/organizations/" + ORGANIZATION_ID;
    private static final String FULL_BODY = "{\"id\":\"" + ORGANIZATION_ID
            + "\",\"slug\":\"tup\",\"name\":\"Tecnológica Universitaria\","
            + "\"display_name\":\"TUP\",\"status\":\"ACTIVE\"}";

    private WireMockServer gateway;
    private ServiceTokenProvider tokenProvider;
    private T01ClientProperties gatewayProperties;
    private T01OrganizationClientProperties properties;
    private T01UsersClientProperties users;
    private MutableClock clock;
    private T01OrganizationNameAdapter adapter;

    @BeforeEach
    void setUp() {
        gateway = new WireMockServer(options().dynamicPort());
        gateway.start();
        tokenProvider = mock(ServiceTokenProvider.class);
        when(tokenProvider.tokenForOrganization(AUDIENCE, SCOPE, ORGANIZATION_ID)).thenReturn("tok-1");
        gatewayProperties = new T01ClientProperties();
        gatewayProperties.setBaseUrl(gateway.baseUrl());
        properties = new T01OrganizationClientProperties();
        users = new T01UsersClientProperties();
        users.setRetryBackoffMs(1);
        users.setMaxReadAttempts(1);
        clock = new MutableClock(Instant.parse("2026-11-04T12:00:00Z"));
        RestClient client = T01OrganizationRestClientFactory.create(
                RestClient.builder(), gateway.baseUrl(), users);
        adapter = new T01OrganizationNameAdapter(
                client, tokenProvider, properties, users, gatewayProperties, clock);
    }

    @AfterEach
    void tearDown() {
        gateway.stop();
    }

    @Test
    @DisplayName("It asks the route of the organization with the service token and prefers the display name")
    void displayName_organizationWithDisplayName_returnsItAndSendsTheToken() {
        // GIVEN
        gateway.stubFor(get(urlEqualTo(URL)).willReturn(okJson(FULL_BODY)));

        // WHEN
        Optional<String> name = adapter.displayName(ORGANIZATION_ID);

        // THEN
        assertEquals(Optional.of("TUP"), name);
        gateway.verify(getRequestedFor(urlEqualTo(URL))
                .withHeader("Authorization", equalTo("Bearer tok-1")));
    }

    @Test
    @DisplayName("It falls back to the name when the display name is null or blank")
    void displayName_noDisplayName_returnsTheName() {
        // GIVEN
        gateway.stubFor(get(urlEqualTo(URL)).willReturn(okJson(
                "{\"id\":\"x\",\"name\":\" Tecnológica Universitaria \",\"display_name\":\"  \"}")));

        // WHEN / THEN
        assertEquals(Optional.of("Tecnológica Universitaria"), adapter.displayName(ORGANIZATION_ID));
    }

    @Test
    @DisplayName("It answers empty when the answer carries no usable name")
    void displayName_answerWithoutNames_returnsEmpty() {
        // GIVEN
        gateway.stubFor(get(urlEqualTo(URL)).willReturn(okJson("{\"id\":\"x\",\"status\":\"ACTIVE\"}")));

        // WHEN / THEN
        assertEquals(Optional.empty(), adapter.displayName(ORGANIZATION_ID));
    }

    @Test
    @DisplayName("It answers empty without calling T01 when there is no organization")
    void displayName_nullOrganization_returnsEmptyWithoutACall() {
        // GIVEN / WHEN / THEN
        assertEquals(Optional.empty(), adapter.displayName(null));
        assertEquals(0, gateway.getAllServeEvents().size());
    }

    @Test
    @DisplayName("It keeps the name for the cache time and asks again when it passes")
    void displayName_secondCall_usesTheCacheUntilItExpires() {
        // GIVEN
        gateway.stubFor(get(urlEqualTo(URL)).willReturn(okJson(FULL_BODY)));

        // WHEN
        adapter.displayName(ORGANIZATION_ID);
        clock.advance(properties.getCacheTtl().minusSeconds(1));
        adapter.displayName(ORGANIZATION_ID);

        // THEN: one call so far; after the TTL the name is asked again
        assertEquals(1, gateway.getAllServeEvents().size());
        clock.advance(Duration.ofSeconds(2));
        adapter.displayName(ORGANIZATION_ID);
        assertEquals(2, gateway.getAllServeEvents().size());
    }

    @Test
    @DisplayName("A 404 gives no name and is not asked again until the failure time passes")
    void displayName_notFound_returnsEmptyAndRemembersTheFailure() {
        // GIVEN
        gateway.stubFor(get(urlEqualTo(URL)).willReturn(aResponse().withStatus(404)));

        // WHEN
        Optional<String> first = adapter.displayName(ORGANIZATION_ID);
        Optional<String> second = adapter.displayName(ORGANIZATION_ID);

        // THEN
        assertEquals(Optional.empty(), first);
        assertEquals(Optional.empty(), second);
        assertEquals(1, gateway.getAllServeEvents().size());
        clock.advance(properties.getFailureTtl().plusSeconds(1));
        adapter.displayName(ORGANIZATION_ID);
        assertEquals(2, gateway.getAllServeEvents().size());
    }

    @Test
    @DisplayName("A 401 renews the token of that organization once and repeats the call")
    void displayName_expiredToken_renewsTheTokenOnceAndSucceeds() {
        // GIVEN
        when(tokenProvider.tokenForOrganization(AUDIENCE, SCOPE, ORGANIZATION_ID)).thenReturn("old", "new");
        gateway.stubFor(get(urlEqualTo(URL)).inScenario("renew").whenScenarioStateIs(STARTED)
                .willReturn(aResponse().withStatus(401)).willSetStateTo("renewed"));
        gateway.stubFor(get(urlEqualTo(URL)).inScenario("renew").whenScenarioStateIs("renewed")
                .willReturn(okJson(FULL_BODY)));

        // WHEN
        Optional<String> name = adapter.displayName(ORGANIZATION_ID);

        // THEN
        assertEquals(Optional.of("TUP"), name);
        verify(tokenProvider).invalidateForOrganization(AUDIENCE, SCOPE, ORGANIZATION_ID);
        gateway.verify(getRequestedFor(urlEqualTo(URL)).withHeader("Authorization", equalTo("Bearer old")));
        gateway.verify(getRequestedFor(urlEqualTo(URL)).withHeader("Authorization", equalTo("Bearer new")));
    }

    @Test
    @DisplayName("A token refused twice gives no name and is not retried again")
    void displayName_tokenRefusedTwice_returnsEmpty() {
        // GIVEN
        gateway.stubFor(get(urlEqualTo(URL)).willReturn(aResponse().withStatus(401)));

        // WHEN
        Optional<String> name = adapter.displayName(ORGANIZATION_ID);

        // THEN
        assertEquals(Optional.empty(), name);
        assertEquals(2, gateway.getAllServeEvents().size());
    }

    @Test
    @DisplayName("A 403 (scope not granted yet) gives no name instead of failing")
    void displayName_forbidden_returnsEmpty() {
        // GIVEN
        gateway.stubFor(get(urlEqualTo(URL)).willReturn(aResponse().withStatus(403)));

        // WHEN / THEN
        assertEquals(Optional.empty(), adapter.displayName(ORGANIZATION_ID));
    }

    @Test
    @DisplayName("A 5xx gives no name instead of failing")
    void displayName_serverError_returnsEmpty() {
        // GIVEN
        gateway.stubFor(get(urlEqualTo(URL)).willReturn(aResponse().withStatus(503)));

        // WHEN / THEN
        assertEquals(Optional.empty(), adapter.displayName(ORGANIZATION_ID));
    }

    @Test
    @DisplayName("An unreachable Gateway gives no name instead of failing")
    void displayName_gatewayDown_returnsEmpty() {
        // GIVEN
        gateway.stop();

        // WHEN / THEN
        assertEquals(Optional.empty(), adapter.displayName(ORGANIZATION_ID));
    }

    @Test
    @DisplayName("Without a service token it gives no name and does not call T01")
    void displayName_noServiceToken_returnsEmptyWithoutACall() {
        // GIVEN
        when(tokenProvider.tokenForOrganization(AUDIENCE, SCOPE, ORGANIZATION_ID))
                .thenThrow(new ServiceTokenException(HttpStatus.BAD_GATEWAY, "no token", null));

        // WHEN / THEN
        assertEquals(Optional.empty(), adapter.displayName(ORGANIZATION_ID));
        assertEquals(0, gateway.getAllServeEvents().size());
    }

    @Test
    @DisplayName("Two organizations get their own name, each with the token of its own organization")
    void displayName_twoOrganizations_eachGetsItsOwnNameAndToken() {
        // GIVEN
        UUID other = UUID.fromString("20000000-0000-4000-8000-000000000002");
        when(tokenProvider.tokenForOrganization(AUDIENCE, SCOPE, other)).thenReturn("tok-2");
        gateway.stubFor(get(urlEqualTo(URL)).willReturn(okJson(FULL_BODY)));
        gateway.stubFor(get(urlEqualTo("/api/users/organizations/" + other))
                .willReturn(okJson("{\"id\":\"" + other + "\",\"name\":\"Otra\",\"display_name\":\"OTRA\"}")));

        // WHEN
        Optional<String> first = adapter.displayName(ORGANIZATION_ID);
        Optional<String> second = adapter.displayName(other);

        // THEN
        assertEquals(Optional.of("TUP"), first);
        assertEquals(Optional.of("OTRA"), second);
        gateway.verify(getRequestedFor(urlEqualTo(URL)).withHeader("Authorization", equalTo("Bearer tok-1")));
        gateway.verify(getRequestedFor(urlEqualTo("/api/users/organizations/" + other))
                .withHeader("Authorization", equalTo("Bearer tok-2")));
    }

    @Test
    @DisplayName("A 401 of one organization renews only its own token, not the one of another")
    void displayName_expiredTokenOfOneOrganization_doesNotInvalidateTheOther() {
        // GIVEN
        UUID other = UUID.fromString("20000000-0000-4000-8000-000000000002");
        when(tokenProvider.tokenForOrganization(AUDIENCE, SCOPE, other)).thenReturn("tok-2");
        gateway.stubFor(get(urlEqualTo(URL)).willReturn(okJson(FULL_BODY)));
        gateway.stubFor(get(urlEqualTo("/api/users/organizations/" + other))
                .willReturn(aResponse().withStatus(401)));

        // WHEN
        Optional<String> first = adapter.displayName(ORGANIZATION_ID);
        Optional<String> second = adapter.displayName(other);

        // THEN
        assertEquals(Optional.of("TUP"), first);
        assertEquals(Optional.empty(), second);
        verify(tokenProvider).invalidateForOrganization(AUDIENCE, SCOPE, other);
        verify(tokenProvider, never()).invalidateForOrganization(AUDIENCE, SCOPE, ORGANIZATION_ID);
    }

    @Test
    @DisplayName("Expired entries leave the cache when another organization is written")
    void displayName_afterTheTtl_dropsTheExpiredEntries() {
        // GIVEN
        UUID other = UUID.fromString("20000000-0000-4000-8000-000000000002");
        when(tokenProvider.tokenForOrganization(AUDIENCE, SCOPE, other)).thenReturn("tok-2");
        gateway.stubFor(get(urlEqualTo(URL)).willReturn(okJson(FULL_BODY)));
        gateway.stubFor(get(urlEqualTo("/api/users/organizations/" + other)).willReturn(okJson(FULL_BODY)));
        adapter.displayName(ORGANIZATION_ID);
        clock.advance(properties.getCacheTtl().plusSeconds(1));

        // WHEN
        adapter.displayName(other);

        // THEN: only the fresh entry is kept
        Map<?, ?> cache = (Map<?, ?>) ReflectionTestUtils.getField(adapter, "cache");
        assertEquals(1, cache.size());
        assertEquals(true, cache.containsKey(other));
    }

    @Test
    @DisplayName("Reads logo_url from T01 response, converts image bytes to PNG data URL and caches it")
    void logoDataUrl_directLogoUrl_downloadsConvertsAndCaches() throws IOException {
        // GIVEN
        String logoPath = "/api/users/public/organizations/tup/logo/28190393";
        gateway.stubFor(get(urlEqualTo(URL)).willReturn(okJson("{\"id\":\"" + ORGANIZATION_ID
                + "\",\"slug\":\"tup\",\"name\":\"Tecnológica\",\"display_name\":\"TUP\","
                + "\"status\":\"ACTIVE\",\"logo_url\":\"" + logoPath + "\"}")));
        gateway.stubFor(get(urlEqualTo(logoPath)).willReturn(aResponse()
                .withStatus(200)
                .withHeader("Content-Type", "image/png")
                .withBody(pngBytes(10, 5))));

        // WHEN
        Optional<String> name = adapter.displayName(ORGANIZATION_ID);
        Optional<String> firstLogo = adapter.logoDataUrl(ORGANIZATION_ID);
        Optional<String> secondLogo = adapter.logoDataUrl(ORGANIZATION_ID);
        Optional<OrganizationReportProfile> profile = adapter.findProfile(ORGANIZATION_ID);

        // THEN
        assertEquals(Optional.of("TUP"), name);
        assertTrue(firstLogo.isPresent());
        assertTrue(firstLogo.get().startsWith("data:image/png;base64,"));
        assertEquals(firstLogo, secondLogo);
        assertEquals(Optional.of(new OrganizationReportProfile("TUP", "tup", "ACTIVE")), profile);
        gateway.verify(1, getRequestedFor(urlEqualTo(URL)));
        gateway.verify(1, getRequestedFor(urlEqualTo(logoPath)));
    }

    @Test
    @DisplayName("Falls back to public organization endpoint by slug when private payload omits logo_url")
    void logoDataUrl_missingInPrivatePayload_fallsBackToPublicSlug() throws IOException {
        // GIVEN
        String publicUrl = "/api/users/public/organizations/tup";
        String logoPath = "/api/users/public/organizations/tup/logo/abc";
        gateway.stubFor(get(urlEqualTo(URL)).willReturn(okJson(FULL_BODY)));
        gateway.stubFor(get(urlEqualTo(publicUrl)).willReturn(okJson(
                "{\"slug\":\"tup\",\"logo_url\":\"" + logoPath + "\"}")));
        gateway.stubFor(get(urlEqualTo(logoPath)).willReturn(aResponse()
                .withStatus(200)
                .withHeader("Content-Type", "image/png")
                .withBody(pngBytes(8, 8))));

        // WHEN
        Optional<String> logo = adapter.logoDataUrl(ORGANIZATION_ID);

        // THEN
        assertTrue(logo.isPresent());
        assertTrue(logo.get().startsWith("data:image/png;base64,"));
        gateway.verify(1, getRequestedFor(urlEqualTo(publicUrl)));
        gateway.verify(1, getRequestedFor(urlEqualTo(logoPath)));
    }

    @Test
    @DisplayName("Accepts same-origin absolute Gateway URL for logo_url and converts JPEG bytes to PNG")
    void logoDataUrl_sameOriginAbsoluteUrl_downloadsAndConverts() throws IOException {
        // GIVEN
        String logoPath = "/api/users/public/organizations/tup/logo/img.jpg";
        ByteArrayOutputStream jpegOut = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(6, 4, BufferedImage.TYPE_INT_RGB), "jpeg", jpegOut);
        gateway.stubFor(get(urlEqualTo(URL)).willReturn(okJson("{\"id\":\"" + ORGANIZATION_ID
                + "\",\"slug\":\"tup\",\"display_name\":\"TUP\",\"logo_url\":\""
                + gateway.baseUrl() + logoPath + "\"}")));
        gateway.stubFor(get(urlEqualTo(logoPath)).willReturn(aResponse()
                .withStatus(200)
                .withHeader("Content-Type", "image/jpeg")
                .withBody(jpegOut.toByteArray())));

        // WHEN
        Optional<String> logo = adapter.logoDataUrl(ORGANIZATION_ID);

        // THEN
        assertTrue(logo.isPresent());
        assertTrue(logo.get().startsWith("data:image/png;base64,"));
        gateway.verify(1, getRequestedFor(urlEqualTo(logoPath)));
    }

    @Test
    @DisplayName("Rejects external hosts, traversal paths and non-users routes without issuing HTTP request")
    void logoDataUrl_unsafeLogoUrls_rejectedBeforeFetch() {
        // GIVEN
        List<String> unsafeUrls = List.of(
                "https://evil.example/api/users/logo.png",
                "/api/users/../backoffice/secret.png",
                "/api/backoffice/parameters/logo.png",
                "file:///etc/passwd",
                "//evil.example/api/users/logo.png");
        for (int index = 0; index < unsafeUrls.size(); index++) {
            UUID orgId = UUID.fromString("30000000-0000-4000-8000-00000000000" + (index + 1));
            when(tokenProvider.tokenForOrganization(AUDIENCE, SCOPE, orgId)).thenReturn("tok-safe-" + index);
            gateway.stubFor(get(urlEqualTo("/api/users/organizations/" + orgId)).willReturn(okJson("{\"id\":\""
                    + orgId + "\",\"slug\":\"s" + index + "\",\"display_name\":\"Org\",\"logo_url\":\""
                    + unsafeUrls.get(index) + "\"}")));

            // WHEN
            Optional<String> logo = adapter.logoDataUrl(orgId);

            // THEN
            assertFalse(logo.isPresent(), "Expected unsafe logo_url to be rejected: " + unsafeUrls.get(index));
        }
        assertEquals(unsafeUrls.size(), gateway.getAllServeEvents().size());
    }

    @Test
    @DisplayName("Returns empty logo when T01 logo download fails with 404 or corrupt payload")
    void logoDataUrl_logoEndpointFails_returnsEmptyWithoutBreakingDisplayName() {
        // GIVEN
        String logoPath = "/api/users/public/organizations/tup/logo/missing";
        gateway.stubFor(get(urlEqualTo(URL)).willReturn(okJson("{\"id\":\"" + ORGANIZATION_ID
                + "\",\"slug\":\"tup\",\"display_name\":\"TUP\",\"logo_url\":\"" + logoPath + "\"}")));
        gateway.stubFor(get(urlEqualTo(logoPath)).willReturn(aResponse().withStatus(404)));

        // WHEN
        Optional<String> name = adapter.displayName(ORGANIZATION_ID);
        Optional<String> logo = adapter.logoDataUrl(ORGANIZATION_ID);

        // THEN
        assertEquals(Optional.of("TUP"), name);
        assertEquals(Optional.empty(), logo);
    }

    @Test
    @DisplayName("Falls back to /public/organizations/{slug} and bearer-protected logo routes")
    void logoDataUrl_privateMissingAndBearerLogo_resolvesPublicOrAuthenticatedLogo() throws IOException {
        // GIVEN: private endpoint omits logo_url -> public lookup supplies protected logo route
        byte[] png = pngBytes(24, 12);
        String protectedLogoPath = "/api/users/organizations/" + ORGANIZATION_ID + "/logo?v=2";
        gateway.stubFor(get(urlEqualTo(URL)).willReturn(okJson(
                "{\"id\":\"" + ORGANIZATION_ID + "\",\"slug\":\"utn-frc\",\"display_name\":\"UTN\"}")));
        gateway.stubFor(get(urlEqualTo("/api/users/public/organizations/utn-frc")).willReturn(okJson(
                "{\"id\":\"" + ORGANIZATION_ID + "\",\"slug\":\"utn-frc\",\"logo_url\":\""
                        + protectedLogoPath + "\"}")));
        gateway.stubFor(get(urlEqualTo(protectedLogoPath))
                .withHeader("Authorization", equalTo("Bearer tok-1"))
                .willReturn(aResponse().withStatus(200).withHeader("Content-Type", "image/png").withBody(png)));

        // WHEN
        Optional<String> logo = adapter.logoDataUrl(ORGANIZATION_ID);

        // THEN
        assertTrue(logo.isPresent());
        assertTrue(logo.get().startsWith("data:image/png;base64,"));
        gateway.verify(1, getRequestedFor(urlEqualTo(protectedLogoPath)));
    }

    @Test
    @DisplayName("Accepts inline data:image URLs in logo_url and rejects oversized or malformed targets")
    void logoDataUrl_dataUrlOversizedAndMalformed_handledSafely() throws IOException {
        // GIVEN 1: inline SVG data URL normalized directly
        UUID dataOrg = UUID.fromString("40000000-0000-4000-8000-000000000001");
        when(tokenProvider.tokenForOrganization(AUDIENCE, SCOPE, dataOrg)).thenReturn("tok-data");
        String svgDataUrl = "data:image/svg+xml;base64,"
                + Base64.getEncoder().encodeToString(
                        "<svg xmlns='http://www.w3.org/2000/svg' width='16' height='16'/>"
                                .getBytes(StandardCharsets.UTF_8));
        gateway.stubFor(get(urlEqualTo("/api/users/organizations/" + dataOrg)).willReturn(okJson(
                "{\"id\":\"" + dataOrg + "\",\"slug\":\"svg-org\",\"display_name\":\"SVG\",\"logo_url\":\""
                        + svgDataUrl + "\"}")));

        // GIVEN 2: oversized payload (> 512 KB) + public lookup error
        UUID hugeOrg = UUID.fromString("40000000-0000-4000-8000-000000000002");
        when(tokenProvider.tokenForOrganization(AUDIENCE, SCOPE, hugeOrg)).thenReturn("tok-huge");
        gateway.stubFor(get(urlEqualTo("/api/users/organizations/" + hugeOrg)).willReturn(okJson(
                "{\"id\":\"" + hugeOrg + "\",\"slug\":\"huge\",\"display_name\":\"Huge\",\"logo_url\":"
                        + "\"/api/users/public/huge-logo.png\"}")));
        gateway.stubFor(get(urlEqualTo("/api/users/public/huge-logo.png"))
                .willReturn(aResponse().withStatus(200).withBody(new byte[513 * 1024])));

        UUID failSlugOrg = UUID.fromString("40000000-0000-4000-8000-000000000003");
        when(tokenProvider.tokenForOrganization(AUDIENCE, SCOPE, failSlugOrg)).thenReturn("tok-fail");
        gateway.stubFor(get(urlEqualTo("/api/users/organizations/" + failSlugOrg)).willReturn(okJson(
                "{\"id\":\"" + failSlugOrg + "\",\"slug\":\"broken-slug\",\"display_name\":\"Broken\"}")));
        gateway.stubFor(get(urlEqualTo("/api/users/public/organizations/broken-slug"))
                .willReturn(aResponse().withStatus(500)));

        // WHEN
        Optional<String> svgResult = adapter.logoDataUrl(dataOrg);
        Optional<String> hugeResult = adapter.logoDataUrl(hugeOrg);
        Optional<String> brokenSlugResult = adapter.logoDataUrl(failSlugOrg);

        // THEN
        assertTrue(svgResult.isPresent());
        assertTrue(svgResult.get().startsWith("data:image/png;base64,"));
        assertTrue(hugeResult.isEmpty());
        assertTrue(brokenSlugResult.isEmpty());
    }

    @Test
    @DisplayName("Validates logo URIs for traversal, credentials, blank inputs and default ports")
    void logoUriValidator_boundaryCases_enforced() {
        // GIVEN
        T01ClientProperties httpsGateway = new T01ClientProperties();
        httpsGateway.setBaseUrl("https://api.platform.test");
        T01ClientProperties httpGateway = new T01ClientProperties();
        httpGateway.setBaseUrl("http://api.platform.test");

        // WHEN / THEN
        assertEquals("/organizations/1/logo?size=sm", T01LogoUriValidator.toValidatedRelativeUri(
                "https://api.platform.test:443/api/users/organizations/1/logo?size=sm",
                "api/users/", httpsGateway, ORGANIZATION_ID));
        assertEquals("/organizations/1/logo", T01LogoUriValidator.toValidatedRelativeUri(
                "http://api.platform.test:80/api/users/organizations/1/logo",
                "/api/users", httpGateway, ORGANIZATION_ID));
        assertNull(T01LogoUriValidator.toValidatedRelativeUri(" ", "/api/users", httpsGateway, ORGANIZATION_ID));
        assertNull(T01LogoUriValidator.toValidatedRelativeUri(
                "https://user:pass@api.platform.test/api/users/logo.png", "/api/users", httpsGateway, ORGANIZATION_ID));
        assertNull(T01LogoUriValidator.toValidatedRelativeUri(
                "https://api.platform.test/api/users/%2e%2e/logo.png", "/api/users", httpsGateway, ORGANIZATION_ID));
        assertNull(T01LogoUriValidator.toValidatedRelativeUri(
                "http://[invalid", "/api/users", httpsGateway, ORGANIZATION_ID));
        assertNull(T01LogoUriValidator.toValidatedRelativeUri(
                "https://api.platform.test/api/users/logo.png", "/api/users", new T01ClientProperties(), ORGANIZATION_ID));
        assertNull(T01LogoUriValidator.toValidatedRelativeUri(
                "https://api.platform.test/api/users/me", "/api/users", httpsGateway, ORGANIZATION_ID));
        assertNull(T01LogoUriValidator.toValidatedRelativeUri(
                "https://api.platform.test/api/users/public/", "/api/users", httpsGateway, ORGANIZATION_ID));
        assertNull(T01LogoUriValidator.toValidatedRelativeUri(
                "https://api.platform.test/api/users/organizations/1%2Fadmin/logo",
                "/api/users", httpsGateway, ORGANIZATION_ID));
        assertNull(T01LogoUriValidator.toValidatedRelativeUri(
                "https://api.platform.test/api/users/organizations/1/logo;v=1",
                "/api/users", httpsGateway, ORGANIZATION_ID));
    }

    @Test
    @DisplayName("Preserves percent-encoded spaces, retries 401 on protected logos, refuses redirects and caps oversized payloads")
    void logoDownload_percentEncodingRetryTimeoutRedirectAndCap_handledSafely() throws IOException {
        // GIVEN 1: %20 in public logo path & query must arrive un-double-encoded at WireMock
        byte[] png = pngBytes(20, 10);
        UUID encodedOrg = UUID.fromString("40000000-0000-4000-8000-000000000010");
        String encodedPath = "/api/users/public/organizations/utn/logo%20v2.png?name=a%20b";
        when(tokenProvider.tokenForOrganization(AUDIENCE, SCOPE, encodedOrg)).thenReturn("tok-enc");
        gateway.stubFor(get(urlEqualTo("/api/users/organizations/" + encodedOrg)).willReturn(okJson(
                "{\"id\":\"" + encodedOrg + "\",\"slug\":\"enc\",\"display_name\":\"Encoded\",\"logo_url\":\""
                        + encodedPath + "\"}")));
        gateway.stubFor(get(urlEqualTo(encodedPath))
                .willReturn(aResponse().withStatus(200).withHeader("Content-Type", "image/png").withBody(png)));

        // GIVEN 2: HTTP 401 on protected logo endpoint triggers token invalidation and 1 retry
        UUID retryOrg = UUID.fromString("40000000-0000-4000-8000-000000000011");
        String protectedPath = "/api/users/organizations/" + retryOrg + "/logo";
        when(tokenProvider.tokenForOrganization(AUDIENCE, SCOPE, retryOrg))
                .thenReturn("tok-org", "tok-expired", "tok-fresh");
        gateway.stubFor(get(urlEqualTo("/api/users/organizations/" + retryOrg))
                .withHeader("Authorization", equalTo("Bearer tok-org"))
                .willReturn(okJson("{\"id\":\"" + retryOrg + "\",\"slug\":\"retry\",\"display_name\":\"Retry\","
                        + "\"logo_url\":\"" + protectedPath + "\"}")));
        gateway.stubFor(get(urlEqualTo(protectedPath)).inScenario("logo-401")
                .whenScenarioStateIs(STARTED)
                .withHeader("Authorization", equalTo("Bearer tok-expired"))
                .willReturn(aResponse().withStatus(HttpStatus.UNAUTHORIZED.value()))
                .willSetStateTo("retried"));
        gateway.stubFor(get(urlEqualTo(protectedPath)).inScenario("logo-401")
                .whenScenarioStateIs("retried")
                .withHeader("Authorization", equalTo("Bearer tok-fresh"))
                .willReturn(aResponse().withStatus(200).withHeader("Content-Type", "image/png").withBody(png)));

        // GIVEN 3: HTTP 302 redirect and read timeout both degrade to empty without following external redirects
        UUID redirectOrg = UUID.fromString("40000000-0000-4000-8000-000000000012");
        when(tokenProvider.tokenForOrganization(AUDIENCE, SCOPE, redirectOrg)).thenReturn("tok-redir");
        gateway.stubFor(get(urlEqualTo("/api/users/organizations/" + redirectOrg)).willReturn(okJson(
                "{\"id\":\"" + redirectOrg + "\",\"slug\":\"redir\",\"display_name\":\"Redir\","
                        + "\"logo_url\":\"/api/users/public/redir.png\"}")));
        gateway.stubFor(get(urlEqualTo("/api/users/public/redir.png"))
                .willReturn(aResponse().withStatus(302)
                        .withHeader("Location", "https://evil.example/secret.png")));

        UUID timeoutOrg = UUID.fromString("40000000-0000-4000-8000-000000000013");
        users.setReadTimeoutMs(150);
        RestClient shortTimeoutClient = T01OrganizationRestClientFactory.create(
                RestClient.builder(), gateway.baseUrl(), users);
        T01OrganizationNameAdapter timeoutAdapter = new T01OrganizationNameAdapter(
                shortTimeoutClient, tokenProvider, properties, users, gatewayProperties, clock);
        when(tokenProvider.tokenForOrganization(AUDIENCE, SCOPE, timeoutOrg)).thenReturn("tok-slow");
        gateway.stubFor(get(urlEqualTo("/api/users/organizations/" + timeoutOrg)).willReturn(okJson(
                "{\"id\":\"" + timeoutOrg + "\",\"slug\":\"slow\",\"display_name\":\"Slow\","
                        + "\"logo_url\":\"/api/users/public/slow.png\"}")));
        gateway.stubFor(get(urlEqualTo("/api/users/public/slow.png"))
                .willReturn(aResponse().withStatus(200).withFixedDelay(400)
                        .withHeader("Content-Type", "image/png").withBody(png)));

        UUID bloatedRawOrg = UUID.fromString("40000000-0000-4000-8000-000000000014");
        when(tokenProvider.tokenForOrganization(AUDIENCE, SCOPE, bloatedRawOrg)).thenReturn("tok-bloat");
        String hugeDataUrl = "data:image/png;base64," + "A".repeat(700_100);
        gateway.stubFor(get(urlEqualTo("/api/users/organizations/" + bloatedRawOrg)).willReturn(okJson(
                "{\"id\":\"" + bloatedRawOrg + "\",\"slug\":\"\",\"display_name\":\"Bloated\",\"logo_url\":\""
                        + hugeDataUrl + "\"}")));

        // WHEN
        Optional<String> encodedLogo = adapter.logoDataUrl(encodedOrg);
        Optional<String> retriedLogo = adapter.logoDataUrl(retryOrg);
        Optional<String> redirectLogo = adapter.logoDataUrl(redirectOrg);
        Optional<String> timedOutLogo = timeoutAdapter.logoDataUrl(timeoutOrg);
        Optional<String> bloatedLogo = adapter.logoDataUrl(bloatedRawOrg);

        // THEN
        assertTrue(encodedLogo.isPresent());
        gateway.verify(1, getRequestedFor(urlEqualTo(encodedPath)));
        assertTrue(retriedLogo.isPresent());
        verify(tokenProvider).invalidateForOrganization(AUDIENCE, SCOPE, retryOrg);
        verify(tokenProvider, times(3)).tokenForOrganization(AUDIENCE, SCOPE, retryOrg);
        assertTrue(redirectLogo.isEmpty());
        gateway.verify(1, getRequestedFor(urlEqualTo("/api/users/public/redir.png")));
        assertTrue(timedOutLogo.isEmpty());
        assertTrue(bloatedLogo.isEmpty());
    }

    private static byte[] pngBytes(final int width, final int height) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB), "png", out);
        return out.toByteArray();
    }

    /** A clock the test moves by hand. */
    private static final class MutableClock extends Clock {

        private Instant now;

        MutableClock(final Instant start) {
            this.now = start;
        }

        void advance(final Duration amount) {
            now = now.plus(amount);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(final ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }
}
