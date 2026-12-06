package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.common.exceptions.ExternalServiceUnavailableException;
import ar.edu.utn.frc.tup.p4.common.integration.ServiceTokenException;
import ar.edu.utn.frc.tup.p4.common.integration.ServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.reporting.configs.t02.T02ClientProperties;
import ar.edu.utn.frc.tup.p4.reporting.configs.t02.T02RestClientFactory;
import ar.edu.utn.frc.tup.p4.reporting.dtos.export.CourseSummaryItemDto;
import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.http.Fault;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.RestClient;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.stream.Stream;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathMatching;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.options;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Unit tests for single-pass paginated organization cohort discovery from
 * course-service (T02) used by Platform ORGANIZATION_SUMMARY exports.
 */
@Tag("unit")
@DisplayName("T02OrganizationCohortCatalog and Platform Period Selection")
class T02OrganizationCohortCatalogTest {

    private static final String COURSES_AUDIENCE = "course-service";
    private static final String COURSES_SCOPE = "course.cohorts.read";
    private static final String CATALOG_PATH = "/api/course/course-cohorts/by-organization";
    private static final String BY_ID_REGEX = "/api/course/course-cohorts/[0-9a-fA-F-]+";
    private static final String JSON = "application/json";
    private static final String COURSE_ONE = "d4d4d4d4-4444-4444-8444-444444444444";
    private static final String COURSE_TWO = "e5e5e5e5-5555-4555-8555-555555555555";
    private static final String COURSE_THREE = "a1a1a1a1-1111-4111-8111-111111111111";
    private static final String COURSE_OUTSIDE = "f6f6f6f6-6666-4666-8666-666666666666";
    private static final LocalDate FROM = LocalDate.of(2026, 10, 1);
    private static final LocalDate TO = LocalDate.of(2026, 10, 31);

    private final T02ClientProperties t02 = new T02ClientProperties();
    private WireMockServer gateway;
    private ServiceTokenProvider tokenProvider;

    @BeforeEach
    void setUp() {
        gateway = new WireMockServer(options().dynamicPort());
        gateway.start();
        tokenProvider = mock(ServiceTokenProvider.class);
        when(tokenProvider.tokenForOrganization(COURSES_AUDIENCE, COURSES_SCOPE, TestOrganizations.ORGANIZATION_ID))
                .thenReturn("tok-courses");
    }

    @AfterEach
    void tearDown() {
        gateway.stop();
    }

    private CohortCourseOrganizationVerifier newVerifier() {
        t02.setRetryBackoffMs(0);
        t02.setMaxReadAttempts(1);
        RestClient courses = T02RestClientFactory.createForCohortVerification(
                RestClient.builder(), gateway.baseUrl() + "/", t02);
        return new CohortCourseOrganizationVerifier(courses, tokenProvider, t02);
    }

    private void stubCatalogPage(int page, int status, String body) {
        gateway.stubFor(get(urlPathEqualTo(CATALOG_PATH))
                .withQueryParam("organization_id", equalTo(TestOrganizations.ORGANIZATION_ID.toString()))
                .withQueryParam("page", equalTo(Integer.toString(page)))
                .withQueryParam("size", equalTo("100"))
                .willReturn(aResponse().withStatus(status).withHeader("Content-Type", JSON).withBody(body)));
    }

    private static String cohortJson(String id, String orgId, String status, String startDate, String endDate) {
        String startField = startDate != null ? "\"" + startDate + "\"" : "null";
        String endField = endDate != null ? "\"" + endDate + "\"" : "null";
        return """
                {"id":"%s","organization_id":"%s","course_base_name":"Course","status":"%s",
                "start_date":%s,"end_date":%s,"settings":{}}""".formatted(id, orgId, status, startField, endField);
    }

    @Test
    @DisplayName("Paginates DRAFT, ACTIVE and ARCHIVED cohorts in a single pass including DRAFT with null settings")
    void listOrganizationCoursesForPeriod_multiPageIncludingNullSettingsDraft_usesSinglePass() {
        // GIVEN
        String orgId = TestOrganizations.ORGANIZATION_ID.toString();
        stubCatalogPage(0, 200, """
                {
                  "content": [
                    {
                      "id": "%s",
                      "organization_id": "%s",
                      "course_base_name": "Programacion IV",
                      "status": "ACTIVE",
                      "start_date": "2026-10-01",
                      "end_date": "2026-12-15",
                      "ai_enabled": true,
                      "authoring_enabled": true,
                      "calibration_status": "APPROVED",
                      "settings": {
                        "display_name": "2W2-2026",
                        "modality": "HYBRID",
                        "visibility": "PUBLIC",
                        "max_students": 60,
                        "git_organization": "utn-frc-tup"
                      }
                    },
                    {
                      "id": "%s",
                      "organization_id": "%s",
                      "course_base_name": "Archived In Period",
                      "status": "ARCHIVED",
                      "start_date": "2026-08-01",
                      "end_date": "2026-10-31",
                      "settings": {
                        "displayName": "Comision B",
                        "modality": "VIRTUAL"
                      }
                    }
                  ],
                  "page": 0,
                  "size": 100,
                  "total_elements": 4,
                  "total_pages": 2
                }
                """.formatted(COURSE_ONE, orgId, COURSE_TWO, orgId));
        stubCatalogPage(1, 200, """
                {
                  "content": [
                    {
                      "id": "%s",
                      "organization_id": "%s",
                      "course_base_name": "Draft Without Settings",
                      "status": "DRAFT",
                      "start_date": "2026-10-15",
                      "end_date": "2026-12-20",
                      "ai_enabled": false,
                      "authoring_enabled": false,
                      "calibration_status": "PENDING",
                      "settings": null
                    },
                    {
                      "id": "%s",
                      "organization_id": "%s",
                      "course_base_name": "Outside",
                      "status": "ARCHIVED",
                      "start_date": "2025-01-01",
                      "end_date": "2025-06-30",
                      "settings": {}
                    }
                  ],
                  "page": 1,
                  "size": 100,
                  "total_elements": 4,
                  "total_pages": 2
                }
                """.formatted(COURSE_THREE, orgId, COURSE_OUTSIDE, orgId));

        // WHEN
        List<CourseSummaryItemDto> courses = newVerifier()
                .listOrganizationCoursesForPeriod(TestOrganizations.ORGANIZATION_ID, FROM, TO);

        // THEN
        assertThat(courses).extracting(CourseSummaryItemDto::getId)
                .containsExactly(COURSE_ONE, COURSE_TWO, COURSE_THREE);
        CourseSummaryItemDto active = courses.get(0);
        assertEquals("Programacion IV", active.getSubjectName());
        assertEquals("2W2-2026", active.getCohortLabel());
        assertEquals("HYBRID", active.getModality());
        assertEquals("PUBLIC", active.getVisibility());
        assertEquals(60, active.getMaxStudents());
        assertEquals("utn-frc-tup", active.getGitOrganization());
        assertEquals(Boolean.TRUE, active.getAiEnabled());
        assertEquals("APPROVED", active.getCalibrationStatus());
        CourseSummaryItemDto archived = courses.get(1);
        assertEquals("ARCHIVED", archived.getStatus());
        assertEquals("Comision B", archived.getCohortLabel());
        CourseSummaryItemDto draft = courses.get(2);
        assertEquals("DRAFT", draft.getStatus());
        assertEquals("Draft Without Settings", draft.getSubjectName());
        assertNull(draft.getCohortLabel());
        assertNull(draft.getModality());
        gateway.verify(1, getRequestedFor(urlPathEqualTo(CATALOG_PATH))
                .withQueryParam("page", equalTo("0"))
                .withHeader("Authorization", equalTo("Bearer tok-courses")));
        gateway.verify(1, getRequestedFor(urlPathEqualTo(CATALOG_PATH))
                .withQueryParam("page", equalTo("1")));
        gateway.verify(0, getRequestedFor(urlPathMatching(BY_ID_REGEX)));
    }

    @ParameterizedTest(name = "Empty organization with total_pages={0} returns empty list")
    @ValueSource(ints = {0, 1})
    @DisplayName("Returns empty list when the organization has zero cohorts across empty pagination shapes")
    void listOrganizationCoursesForPeriod_emptyOrganization_returnsEmptyList(int totalPages) {
        // GIVEN
        stubCatalogPage(0, 200, """
                {"content":[],"page":0,"size":100,"total_elements":0,"total_pages":%d}
                """.formatted(totalPages));

        // WHEN
        List<CourseSummaryItemDto> courses = newVerifier()
                .listOrganizationCoursesForPeriod(TestOrganizations.ORGANIZATION_ID, FROM, TO);

        // THEN
        assertThat(courses).isEmpty();
        gateway.verify(0, getRequestedFor(urlPathMatching(BY_ID_REGEX)));
    }

    @Test
    @DisplayName("Applies exact inclusive period boundaries for start_date, end_date and null dates")
    void listOrganizationCoursesForPeriod_exactPeriodBoundaries_selectsExpectedCohorts() {
        // GIVEN
        String orgId = TestOrganizations.ORGANIZATION_ID.toString();
        String startsAtFrom = "10000000-0000-4000-8000-000000000001";
        String endsAtTo = "10000000-0000-4000-8000-000000000002";
        String startsAtTo = "10000000-0000-4000-8000-000000000003";
        String endsAtFrom = "10000000-0000-4000-8000-000000000004";
        String beforeFrom = "10000000-0000-4000-8000-000000000005";
        String afterTo = "10000000-0000-4000-8000-000000000006";
        String spansOutside = "10000000-0000-4000-8000-000000000007";
        String nullStartValidEnd = "10000000-0000-4000-8000-000000000008";
        String validStartNullEnd = "10000000-0000-4000-8000-000000000009";
        String bothDatesNull = "10000000-0000-4000-8000-000000000010";
        List<String> items = List.of(
                cohortJson(startsAtFrom, orgId, "ACTIVE", "2026-10-01", "2026-12-01"),
                cohortJson(endsAtTo, orgId, "ACTIVE", "2026-08-01", "2026-10-31"),
                cohortJson(startsAtTo, orgId, "ACTIVE", "2026-10-31", "2026-12-31"),
                cohortJson(endsAtFrom, orgId, "ACTIVE", "2026-07-01", "2026-10-01"),
                cohortJson(beforeFrom, orgId, "ARCHIVED", "2026-08-01", "2026-09-30"),
                cohortJson(afterTo, orgId, "DRAFT", "2026-11-01", "2026-12-15"),
                cohortJson(spansOutside, orgId, "ACTIVE", "2026-09-30", "2026-11-01"),
                cohortJson(nullStartValidEnd, orgId, "ACTIVE", null, "2026-10-15"),
                cohortJson(validStartNullEnd, orgId, "DRAFT", "2026-10-15", null),
                cohortJson(bothDatesNull, orgId, "DRAFT", null, null));
        stubCatalogPage(0, 200, "{\"content\":[" + String.join(",", items)
                + "],\"page\":0,\"size\":100,\"total_elements\":10,\"total_pages\":1}");

        // WHEN
        List<CourseSummaryItemDto> selected = newVerifier()
                .listOrganizationCoursesForPeriod(TestOrganizations.ORGANIZATION_ID, FROM, TO);

        // THEN
        assertThat(selected).extracting(CourseSummaryItemDto::getId).containsExactly(
                startsAtFrom, endsAtTo, startsAtTo, endsAtFrom, nullStartValidEnd, validStartNullEnd);
    }

    @Test
    @DisplayName("Normalizes uppercase canonical cohort and organization UUIDs to lowercase")
    void listOrganizationCoursesForPeriod_uppercaseCanonicalUuids_acceptedAndNormalized() {
        // GIVEN
        String upperId = COURSE_ONE.toUpperCase(Locale.ROOT);
        String upperOrg = TestOrganizations.ORGANIZATION_ID.toString().toUpperCase(Locale.ROOT);
        stubCatalogPage(0, 200, """
                {
                  "content": [
                    {
                      "id": "%s",
                      "organization_id": "%s",
                      "course_base_name": "Upper Case",
                      "status": "ACTIVE",
                      "start_date": "2026-10-10",
                      "end_date": "2026-12-20",
                      "settings": {}
                    }
                  ],
                  "page": 0,
                  "size": 100,
                  "total_elements": 1,
                  "total_pages": 1
                }
                """.formatted(upperId, upperOrg));

        // WHEN
        List<CourseSummaryItemDto> courses = newVerifier()
                .listOrganizationCoursesForPeriod(TestOrganizations.ORGANIZATION_ID, FROM, TO);

        // THEN
        assertThat(courses).extracting(CourseSummaryItemDto::getId).containsExactly(COURSE_ONE);
    }

    @ParameterizedTest(name = "Invalid organization_id payload throws 503")
    @MethodSource("invalidOrganizationItems")
    @DisplayName("Fails closed with 503 when an item carries a foreign, null, missing or non-canonical organization_id")
    void listOrganizationCoursesForPeriod_invalidOrganizationItem_throwsUnavailable(String itemJson) {
        // GIVEN
        stubCatalogPage(0, 200, """
                {"content":[%s],"page":0,"size":100,"total_elements":1,"total_pages":1}
                """.formatted(itemJson));

        // WHEN / THEN
        assertThrows(ExternalServiceUnavailableException.class, () -> newVerifier()
                .listOrganizationCoursesForPeriod(TestOrganizations.ORGANIZATION_ID, FROM, TO));
    }

    private static Stream<String> invalidOrganizationItems() {
        return Stream.of(
                cohortJson(COURSE_ONE, TestOrganizations.OTHER_ORGANIZATION_ID.toString(),
                        "ACTIVE", "2026-10-10", "2026-12-20"),
                "{\"id\":\"%s\",\"organization_id\":null,\"start_date\":\"2026-10-10\"}".formatted(COURSE_ONE),
                "{\"id\":\"%s\",\"start_date\":\"2026-10-10\"}".formatted(COURSE_ONE),
                cohortJson(COURSE_ONE, "not-a-uuid", "ACTIVE", "2026-10-10", "2026-12-20"),
                cohortJson(COURSE_ONE, "1-1-1-1-1", "ACTIVE", "2026-10-10", "2026-12-20"));
    }

    @ParameterizedTest(name = "Malformed or inconsistent catalog page throws 503")
    @MethodSource("invalidCatalogPages")
    @DisplayName("Fails closed with 503 on malformed bodies, null elements or envelope violations")
    void listOrganizationCoursesForPeriod_invalidCatalogPage_throwsUnavailable(String body) {
        // GIVEN
        stubCatalogPage(0, 200, body);

        // WHEN / THEN
        assertThrows(ExternalServiceUnavailableException.class, () -> newVerifier()
                .listOrganizationCoursesForPeriod(TestOrganizations.ORGANIZATION_ID, FROM, TO));
    }

    private static Stream<String> invalidCatalogPages() {
        String orgId = TestOrganizations.ORGANIZATION_ID.toString();
        String validItem = cohortJson(COURSE_ONE, orgId, "ACTIVE", "2026-10-10", "2026-12-20");
        return Stream.of(
                "",
                "not json",
                "{\"content\":[],\"page\":0,\"total_elements\":0}",
                "{\"content\":[],\"page\":0,\"total_elements\":0,\"total_pages\":-1}",
                "{\"content\":[],\"page\":0,\"total_elements\":0,\"total_pages\":501}",
                "{\"content\":[],\"total_elements\":0,\"total_pages\":1}",
                "{\"content\":[],\"page\":1,\"total_elements\":0,\"total_pages\":1}",
                "{\"page\":0,\"total_elements\":0,\"total_pages\":1}",
                "{\"content\":[null],\"page\":0,\"total_elements\":1,\"total_pages\":1}",
                "{\"content\":[{\"id\":\"not-a-uuid\",\"organization_id\":\"" + orgId
                        + "\"}],\"page\":0,\"total_elements\":1,\"total_pages\":1}",
                "{\"content\":[" + validItem + "],\"page\":0,\"total_elements\":0,\"total_pages\":0}",
                "{\"content\":[],\"page\":0,\"total_elements\":1,\"total_pages\":0}",
                "{\"content\":[],\"page\":0,\"total_pages\":1}",
                "{\"content\":[" + validItem + "],\"page\":0,\"total_elements\":null,\"total_pages\":1}",
                "{\"content\":[],\"page\":0,\"total_elements\":-1,\"total_pages\":1}",
                "{\"content\":[],\"page\":0,\"total_elements\":50001,\"total_pages\":1}");
    }

    @Test
    @DisplayName("Fails closed with 503 when a single catalog page returns more than 100 items")
    void listOrganizationCoursesForPeriod_pageExceedsMaxSize_throwsUnavailable() {
        // GIVEN
        String orgId = TestOrganizations.ORGANIZATION_ID.toString();
        List<String> items = new ArrayList<>(101);
        for (int index = 0; index < 101; index++) {
            UUID id = new UUID(0x2000000000004000L, 0x8000000000000000L + index);
            items.add(cohortJson(id.toString(), orgId, "ACTIVE", "2026-10-05", "2026-12-01"));
        }
        stubCatalogPage(0, 200, "{\"content\":[" + String.join(",", items)
                + "],\"page\":0,\"size\":100,\"total_elements\":101,\"total_pages\":1}");

        // WHEN / THEN
        assertThrows(ExternalServiceUnavailableException.class, () -> newVerifier()
                .listOrganizationCoursesForPeriod(TestOrganizations.ORGANIZATION_ID, FROM, TO));
    }

    @Test
    @DisplayName("Fails closed with 503 when a subsequent catalog page fails, never returning partial data")
    void listOrganizationCoursesForPeriod_secondPageFails_throwsUnavailable() {
        // GIVEN
        String orgId = TestOrganizations.ORGANIZATION_ID.toString();
        stubCatalogPage(0, 200, "{\"content\":["
                + cohortJson(COURSE_ONE, orgId, "ACTIVE", "2026-10-10", "2026-12-20")
                + "],\"page\":0,\"size\":100,\"total_elements\":2,\"total_pages\":2}");
        stubCatalogPage(1, 500, "{\"status\":500}");

        // WHEN / THEN
        assertThrows(ExternalServiceUnavailableException.class, () -> newVerifier()
                .listOrganizationCoursesForPeriod(TestOrganizations.ORGANIZATION_ID, FROM, TO));
    }

    @Test
    @DisplayName("Fails closed with 503 when total_pages changes between catalog pages")
    void listOrganizationCoursesForPeriod_totalPagesChangesMidPagination_throwsUnavailable() {
        // GIVEN
        String orgId = TestOrganizations.ORGANIZATION_ID.toString();
        stubCatalogPage(0, 200, "{\"content\":["
                + cohortJson(COURSE_ONE, orgId, "ACTIVE", "2026-10-10", "2026-12-20")
                + "],\"page\":0,\"size\":100,\"total_elements\":2,\"total_pages\":2}");
        stubCatalogPage(1, 200, "{\"content\":[],\"page\":1,\"size\":100,\"total_elements\":2,\"total_pages\":3}");

        // WHEN / THEN
        assertThrows(ExternalServiceUnavailableException.class, () -> newVerifier()
                .listOrganizationCoursesForPeriod(TestOrganizations.ORGANIZATION_ID, FROM, TO));
    }

    @ParameterizedTest(name = "total_elements drifting from {0} to {1} throws 503")
    @MethodSource("driftingTotalElements")
    @DisplayName("Fails closed with 503 when total_elements drifts or changes nullability mid-pagination")
    void listOrganizationCoursesForPeriod_totalElementsDrifts_throwsUnavailable(String page0Total, String page1Total) {
        // GIVEN
        String orgId = TestOrganizations.ORGANIZATION_ID.toString();
        stubCatalogPage(0, 200, "{\"content\":["
                + cohortJson(COURSE_ONE, orgId, "ACTIVE", "2026-10-10", "2026-12-20")
                + "],\"page\":0,\"size\":100,\"total_elements\":" + page0Total + ",\"total_pages\":2}");
        stubCatalogPage(1, 200, "{\"content\":["
                + cohortJson(COURSE_TWO, orgId, "ACTIVE", "2026-10-12", "2026-12-20")
                + "],\"page\":1,\"size\":100,\"total_elements\":" + page1Total + ",\"total_pages\":2}");

        // WHEN / THEN
        assertThrows(ExternalServiceUnavailableException.class, () -> newVerifier()
                .listOrganizationCoursesForPeriod(TestOrganizations.ORGANIZATION_ID, FROM, TO));
    }

    private static Stream<Arguments> driftingTotalElements() {
        return Stream.of(
                Arguments.of("2", "3"),
                Arguments.of("2", "null"),
                Arguments.of("null", "2"));
    }

    @Test
    @DisplayName("Fails closed with 503 when cross-page duplicates make final count disagree with total_elements")
    void listOrganizationCoursesForPeriod_duplicateAcrossPagesHidesSkippedCohort_throwsUnavailable() {
        // GIVEN
        String orgId = TestOrganizations.ORGANIZATION_ID.toString();
        String sameItem = cohortJson(COURSE_ONE, orgId, "ACTIVE", "2026-10-10", "2026-12-20");
        stubCatalogPage(0, 200, "{\"content\":[" + sameItem
                + "],\"page\":0,\"size\":100,\"total_elements\":2,\"total_pages\":2}");
        stubCatalogPage(1, 200, "{\"content\":[" + sameItem
                + "],\"page\":1,\"size\":100,\"total_elements\":2,\"total_pages\":2}");

        // WHEN / THEN
        assertThrows(ExternalServiceUnavailableException.class, () -> newVerifier()
                .listOrganizationCoursesForPeriod(TestOrganizations.ORGANIZATION_ID, FROM, TO));
    }

    @Test
    @DisplayName("Fails closed with 503 on duplicate cohort ID across pages even when distinct count equals total_elements")
    void listOrganizationCoursesForPeriod_duplicateAcrossPagesMatchingTotalElements_throwsUnavailable() {
        // GIVEN
        String orgId = TestOrganizations.ORGANIZATION_ID.toString();
        String firstItem = cohortJson(COURSE_ONE, orgId, "ACTIVE", "2026-10-10", "2026-12-20");
        String secondItem = cohortJson(COURSE_TWO, orgId, "ACTIVE", "2026-10-12", "2026-12-20");
        stubCatalogPage(0, 200, "{\"content\":[" + firstItem + "," + secondItem
                + "],\"page\":0,\"size\":100,\"total_elements\":2,\"total_pages\":2}");
        stubCatalogPage(1, 200, "{\"content\":[" + firstItem
                + "],\"page\":1,\"size\":100,\"total_elements\":2,\"total_pages\":2}");

        // WHEN / THEN
        assertThrows(ExternalServiceUnavailableException.class, () -> newVerifier()
                .listOrganizationCoursesForPeriod(TestOrganizations.ORGANIZATION_ID, FROM, TO));
    }

    @Test
    @DisplayName("Fails closed with 503 when distinct cohorts across pages do not match total_elements")
    void listOrganizationCoursesForPeriod_distinctCountDisagreesWithTotalElements_throwsUnavailable() {
        // GIVEN
        String orgId = TestOrganizations.ORGANIZATION_ID.toString();
        stubCatalogPage(0, 200, "{\"content\":["
                + cohortJson(COURSE_ONE, orgId, "ACTIVE", "2026-10-10", "2026-12-20")
                + "],\"page\":0,\"size\":100,\"total_elements\":3,\"total_pages\":2}");
        stubCatalogPage(1, 200, "{\"content\":["
                + cohortJson(COURSE_TWO, orgId, "ACTIVE", "2026-10-12", "2026-12-20")
                + "],\"page\":1,\"size\":100,\"total_elements\":3,\"total_pages\":2}");

        // WHEN / THEN
        assertThrows(ExternalServiceUnavailableException.class, () -> newVerifier()
                .listOrganizationCoursesForPeriod(TestOrganizations.ORGANIZATION_ID, FROM, TO));
    }

    @Test
    @DisplayName("Fails closed with 503 on page 0 when total_elements is zero and total_pages exceeds one")
    void listOrganizationCoursesForPeriod_zeroTotalElementsWithMultiplePages_throwsUnavailableWithoutNextPage() {
        // GIVEN
        stubCatalogPage(0, 200, "{\"content\":[],\"page\":0,\"size\":100,\"total_elements\":0,\"total_pages\":2}");

        // WHEN / THEN
        assertThrows(ExternalServiceUnavailableException.class, () -> newVerifier()
                .listOrganizationCoursesForPeriod(TestOrganizations.ORGANIZATION_ID, FROM, TO));
        gateway.verify(1, getRequestedFor(urlPathEqualTo(CATALOG_PATH)).withQueryParam("page", equalTo("0")));
        gateway.verify(0, getRequestedFor(urlPathEqualTo(CATALOG_PATH)).withQueryParam("page", equalTo("1")));
    }

    @Test
    @DisplayName("Fails closed with 503 when total_elements is positive but page content is empty")
    void listOrganizationCoursesForPeriod_positiveTotalElementsWithEmptyPage_throwsUnavailable() {
        // GIVEN
        stubCatalogPage(0, 200, "{\"content\":[],\"page\":0,\"size\":100,\"total_elements\":1,\"total_pages\":1}");

        // WHEN / THEN
        assertThrows(ExternalServiceUnavailableException.class, () -> newVerifier()
                .listOrganizationCoursesForPeriod(TestOrganizations.ORGANIZATION_ID, FROM, TO));
    }

    @Test
    @DisplayName("Fails closed with 503 on page 0 when total_pages exceeds total_elements")
    void listOrganizationCoursesForPeriod_totalPagesExceedsTotalElements_throwsUnavailableWithoutNextPage() {
        // GIVEN
        String orgId = TestOrganizations.ORGANIZATION_ID.toString();
        stubCatalogPage(0, 200, "{\"content\":["
                + cohortJson(COURSE_ONE, orgId, "ACTIVE", "2026-10-10", "2026-12-20")
                + "],\"page\":0,\"size\":100,\"total_elements\":1,\"total_pages\":2}");

        // WHEN / THEN
        assertThrows(ExternalServiceUnavailableException.class, () -> newVerifier()
                .listOrganizationCoursesForPeriod(TestOrganizations.ORGANIZATION_ID, FROM, TO));
        gateway.verify(1, getRequestedFor(urlPathEqualTo(CATALOG_PATH)).withQueryParam("page", equalTo("0")));
        gateway.verify(0, getRequestedFor(urlPathEqualTo(CATALOG_PATH)).withQueryParam("page", equalTo("1")));
    }

    @Test
    @DisplayName("Honors custom organizationCohortsPath and Gateway base URL path prefix")
    void listOrganizationCoursesForPeriod_customCatalogPathAndGatewayPrefix_usesConfiguredEndpoint() {
        // GIVEN
        String orgId = TestOrganizations.ORGANIZATION_ID.toString();
        String expectedPath = "/gw-prefix/api/course/custom-cohorts/catalog";
        t02.setOrganizationCohortsPath("/custom-cohorts/catalog");
        t02.setRetryBackoffMs(0);
        t02.setMaxReadAttempts(1);
        gateway.stubFor(get(urlPathEqualTo(expectedPath))
                .withQueryParam("organization_id", equalTo(orgId))
                .withQueryParam("page", equalTo("0"))
                .withQueryParam("size", equalTo("100"))
                .willReturn(aResponse().withStatus(200).withHeader("Content-Type", JSON)
                        .withBody("{\"content\":["
                                + cohortJson(COURSE_ONE, orgId, "ACTIVE", "2026-10-10", "2026-12-20")
                                + "],\"page\":0,\"total_elements\":1,\"total_pages\":1}")));
        RestClient prefixedClient = T02RestClientFactory.createForCohortVerification(
                RestClient.builder(), gateway.baseUrl() + "/gw-prefix/", t02);
        CohortCourseOrganizationVerifier verifier = new CohortCourseOrganizationVerifier(
                prefixedClient, tokenProvider, t02);

        // WHEN
        List<CourseSummaryItemDto> courses = verifier
                .listOrganizationCoursesForPeriod(TestOrganizations.ORGANIZATION_ID, FROM, TO);

        // THEN
        assertThat(courses).extracting(CourseSummaryItemDto::getId).containsExactly(COURSE_ONE);
        gateway.verify(1, getRequestedFor(urlPathEqualTo(expectedPath))
                .withQueryParam("organization_id", equalTo(orgId))
                .withQueryParam("page", equalTo("0"))
                .withQueryParam("size", equalTo("100"))
                .withHeader("Authorization", equalTo("Bearer tok-courses")));
    }

    @Test
    @DisplayName("Invalidates the organization service token and throws 503 on 401 from the catalog")
    void listOrganizationCoursesForPeriod_unauthorized_invalidatesTokenAndThrowsUnavailable() {
        // GIVEN
        stubCatalogPage(0, 401, "{\"status\":401}");

        // WHEN / THEN
        assertThrows(ExternalServiceUnavailableException.class, () -> newVerifier()
                .listOrganizationCoursesForPeriod(TestOrganizations.ORGANIZATION_ID, FROM, TO));
        verify(tokenProvider).invalidateForOrganization(
                COURSES_AUDIENCE, COURSES_SCOPE, TestOrganizations.ORGANIZATION_ID);
    }

    @ParameterizedTest(name = "Catalog HTTP {0} throws 503 without invalidating the service token")
    @ValueSource(ints = {403, 404})
    @DisplayName("Fails closed with 503 on 403 and 404 without invalidating the organization service token")
    void listOrganizationCoursesForPeriod_nonAuthClientError_throwsUnavailableWithoutInvalidatingToken(int status) {
        // GIVEN
        stubCatalogPage(0, status, "{\"status\":" + status + "}");

        // WHEN / THEN
        assertThrows(ExternalServiceUnavailableException.class, () -> newVerifier()
                .listOrganizationCoursesForPeriod(TestOrganizations.ORGANIZATION_ID, FROM, TO));
        verify(tokenProvider, never()).invalidateForOrganization(
                COURSES_AUDIENCE, COURSES_SCOPE, TestOrganizations.ORGANIZATION_ID);
    }

    @Test
    @DisplayName("Fails closed with 503 when the service token cannot be obtained")
    void listOrganizationCoursesForPeriod_tokenFailure_throwsUnavailable() {
        // GIVEN
        when(tokenProvider.tokenForOrganization(COURSES_AUDIENCE, COURSES_SCOPE, TestOrganizations.ORGANIZATION_ID))
                .thenThrow(new ServiceTokenException(HttpStatus.SERVICE_UNAVAILABLE, "secret missing", null));

        // WHEN / THEN
        assertThrows(ExternalServiceUnavailableException.class, () -> newVerifier()
                .listOrganizationCoursesForPeriod(TestOrganizations.ORGANIZATION_ID, FROM, TO));
    }

    @Test
    @DisplayName("Fails closed with 503 on network fault reading the catalog")
    void listOrganizationCoursesForPeriod_networkFault_throwsUnavailable() {
        // GIVEN
        gateway.stubFor(get(urlPathEqualTo(CATALOG_PATH))
                .willReturn(aResponse().withFault(Fault.CONNECTION_RESET_BY_PEER)));

        // WHEN / THEN
        assertThrows(ExternalServiceUnavailableException.class, () -> newVerifier()
                .listOrganizationCoursesForPeriod(TestOrganizations.ORGANIZATION_ID, FROM, TO));
    }

    @Test
    @DisplayName("Paginates 201 cohorts across three real pages of size 100 with zero by-id calls")
    void listOrganizationCoursesForPeriod_moreThanTwoHundredAcrossThreePages_zeroByIdCalls() {
        // GIVEN
        String orgId = TestOrganizations.ORGANIZATION_ID.toString();
        int total = 201;
        stubCatalogPage(0, 200, buildPageJson(orgId, 0, 100, 0, total, 3));
        stubCatalogPage(1, 200, buildPageJson(orgId, 100, 200, 1, total, 3));
        stubCatalogPage(2, 200, buildPageJson(orgId, 200, 201, 2, total, 3));

        // WHEN
        List<CourseSummaryItemDto> courses = newVerifier()
                .listOrganizationCoursesForPeriod(TestOrganizations.ORGANIZATION_ID, FROM, TO);

        // THEN
        assertEquals(total, courses.size());
        gateway.verify(1, getRequestedFor(urlPathEqualTo(CATALOG_PATH)).withQueryParam("page", equalTo("0")));
        gateway.verify(1, getRequestedFor(urlPathEqualTo(CATALOG_PATH)).withQueryParam("page", equalTo("1")));
        gateway.verify(1, getRequestedFor(urlPathEqualTo(CATALOG_PATH)).withQueryParam("page", equalTo("2")));
        gateway.verify(0, getRequestedFor(urlPathMatching(BY_ID_REGEX)));
    }

    private static String buildPageJson(String orgId, int startIdx, int endIdx,
                                        int page, int totalElements, int totalPages) {
        List<String> items = new ArrayList<>(endIdx - startIdx);
        for (int index = startIdx; index < endIdx; index++) {
            UUID id = new UUID(0x1000000000004000L, 0x8000000000000000L + index);
            items.add(cohortJson(id.toString(), orgId, "ACTIVE", "2026-10-05", "2026-12-01"));
        }
        return "{\"content\":[" + String.join(",", items)
                + "],\"page\":" + page + ",\"size\":100,\"total_elements\":" + totalElements
                + ",\"total_pages\":" + totalPages + "}";
    }

    @Test
    @DisplayName("WARN logs never leak cohort IDs, organization IDs or bearer tokens")
    void listOrganizationCoursesForPeriod_failures_logsWithoutIdsOrTokens() {
        // GIVEN
        stubCatalogPage(0, 200, "{\"content\":["
                + cohortJson(COURSE_ONE, TestOrganizations.OTHER_ORGANIZATION_ID.toString(),
                        "ACTIVE", "2026-10-10", "2026-12-20")
                + "],\"page\":0,\"size\":100,\"total_elements\":1,\"total_pages\":1}");
        Logger catalogLogger = (Logger) LoggerFactory.getLogger(T02OrganizationCohortCatalog.class);
        Logger validatorLogger = (Logger) LoggerFactory.getLogger(T02CatalogPageValidator.class);
        ListAppender<ILoggingEvent> logs = new ListAppender<>();
        logs.start();
        catalogLogger.addAppender(logs);
        validatorLogger.addAppender(logs);
        try {
            // WHEN
            assertThrows(ExternalServiceUnavailableException.class, () -> newVerifier()
                    .listOrganizationCoursesForPeriod(TestOrganizations.ORGANIZATION_ID, FROM, TO));

            // THEN
            assertThat(logs.list).isNotEmpty().allSatisfy(event -> {
                assertThat(event.getLevel()).isEqualTo(Level.WARN);
                assertThat(event.getFormattedMessage()).doesNotContain(
                        COURSE_ONE,
                        TestOrganizations.ORGANIZATION_ID.toString(),
                        TestOrganizations.OTHER_ORGANIZATION_ID.toString(),
                        "tok-courses",
                        "Bearer");
            });
        } finally {
            catalogLogger.detachAppender(logs);
            validatorLogger.detachAppender(logs);
            logs.stop();
        }
    }
}
