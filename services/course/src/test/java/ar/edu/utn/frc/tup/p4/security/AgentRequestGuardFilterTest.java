package ar.edu.utn.frc.tup.p4.security;

import ar.edu.utn.frc.tup.p4.entities.CohortStatus;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.entities.CourseSection;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortProfessorRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseSectionRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletRequest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** Verifies the agent second wall on Course writes and that human requests are left untouched. */
class AgentRequestGuardFilterTest {

    private static final String BASE = "/api/course";
    private static final UUID ACTOR = UUID.randomUUID();
    private static final UUID COHORT = UUID.randomUUID();
    private static final UUID SECTION = UUID.randomUUID();

    private final ObjectMapper mapper = new ObjectMapper();
    private final CourseSectionRepository sections = mock(CourseSectionRepository.class);
    private final CourseCohortRepository cohorts = mock(CourseCohortRepository.class);
    private final CourseCohortProfessorRepository professors = mock(CourseCohortProfessorRepository.class);
    private final FilterChain chain = mock(FilterChain.class);
    private final AgentRequestGuardFilter filter =
            new AgentRequestGuardFilter(mapper, sections, cohorts, professors, BASE);

    @AfterEach
    void clearAgentContext() {
        AgentContext.clear();
    }

    private MockHttpServletRequest request(String method, String path, String body, boolean agent) {
        MockHttpServletRequest request = new MockHttpServletRequest(method, BASE + path);
        request.addHeader(IdentityHeaders.USER_ID, ACTOR.toString());
        if (agent) {
            AgentContext.set("claude-code");
        }
        if (body != null) {
            request.setContentType("application/json");
            request.setContent(body.getBytes(StandardCharsets.UTF_8));
        }
        return request;
    }

    private MockHttpServletResponse run(MockHttpServletRequest request) throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(request, response, chain);
        return response;
    }

    private List<String> codes(MockHttpServletResponse response) throws Exception {
        JsonNode errors = mapper.readTree(response.getContentAsString()).get("errors");
        List<String> codes = new java.util.ArrayList<>();
        errors.forEach(e -> codes.add(e.get("field").asText() + ":" + e.get("code").asText()));
        return codes;
    }

    private void givenCohort(CohortStatus status) {
        CourseCohort cohort = mock(CourseCohort.class);
        when(cohort.getStatus()).thenReturn(status);
        when(cohorts.findById(COHORT)).thenReturn(Optional.of(cohort));
    }

    private CourseSection givenSection(boolean visible, UUID ownerCohort) {
        CourseSection section = mock(CourseSection.class);
        CourseCohort owner = mock(CourseCohort.class);
        when(owner.getId()).thenReturn(ownerCohort);
        when(section.getCourseCohort()).thenReturn(owner);
        when(section.isVisible()).thenReturn(visible);
        when(sections.findById(SECTION)).thenReturn(Optional.of(section));
        return section;
    }

    private static String content(String extra) {
        return "{\"type\":\"LINK\",\"title\":\"T\",\"external_url\":\"https://example.org/x\","
                + "\"course_section_id\":\"" + SECTION + "\"" + extra + "}";
    }

    // ---- routes ----

    @ParameterizedTest
    @CsvSource({
        "GET,/institution", "GET,/course-base/institution/11111111-1111-1111-1111-111111111101", "GET,/course-base/11111111-1111-1111-1111-111111111101",
        "GET,/course-base/11111111-1111-1111-1111-111111111101/course-cohorts", "GET,/course-cohorts/me",
        "GET,/course-cohorts/11111111-1111-1111-1111-111111111101/sections", "GET,/course-sections/11111111-1111-1111-1111-111111111101", "GET,/course-sections/11111111-1111-1111-1111-111111111101/settings",
        "GET,/course-cohorts/11111111-1111-1111-1111-111111111101/contents",
    })
    void letsTheAllowedReadsThrough(String method, String path) throws Exception {
        MockHttpServletResponse response = run(request(method, path, null, true));

        assertEquals(200, response.getStatus());
        verify(chain).doFilter(any(), any());
    }

    @Test
    void letsAnAgentReadACohortItTeaches() throws Exception {
        when(professors.existsByCourseCohortIdAndProfessorIdAndActiveTrue(COHORT, ACTOR)).thenReturn(true);

        MockHttpServletResponse response = run(request("GET", "/course-cohorts/" + COHORT, null, true));

        assertEquals(200, response.getStatus());
        verify(chain).doFilter(any(), any());
    }

    @Test
    void deniesAnAgentTheReadOfACohortItDoesNotTeach() throws Exception {
        when(professors.existsByCourseCohortIdAndProfessorIdAndActiveTrue(COHORT, ACTOR)).thenReturn(false);

        MockHttpServletResponse response = run(request("GET", "/course-cohorts/" + COHORT, null, true));

        assertEquals(403, response.getStatus());
        assertEquals(List.of("course_cohort_id:agent.cohort_not_taught"), codes(response));
        verify(chain, never()).doFilter(any(), any());
    }

    @Test
    void deniesTheCohortReadWhenTheCallerIdentityIsMissingOrMalformed() throws Exception {
        MockHttpServletRequest request = request("GET", "/course-cohorts/" + COHORT, null, true);
        request.removeHeader(IdentityHeaders.USER_ID);
        request.addHeader(IdentityHeaders.USER_ID, "not-a-uuid");

        assertEquals(403, run(request).getStatus());
        verify(chain, never()).doFilter(any(), any());
    }

    @Test
    void leavesTheCohortReadOfAHumanUntouched() throws Exception {
        MockHttpServletResponse response = run(request("GET", "/course-cohorts/" + COHORT, null, false));

        assertEquals(200, response.getStatus());
        verify(chain).doFilter(any(), any());
        verifyNoInteractions(professors);
    }

    @ParameterizedTest
    @CsvSource({
        "PATCH,/course-cohorts/x1/activate", "POST,/course-cohorts/x1/archive", "PUT,/course-cohorts/x1",
        "DELETE,/course-cohorts/x1", "POST,/course-cohorts/x1/invitations/send",
        "POST,/course-cohorts/x1/invitations/resend", "GET,/course-cohorts", "GET,/course-cohorts/x1/students",
        "GET,/course-cohorts/x1/participants", "GET,/course-contents/x1/download-url",
        "GET,/course-contents/x1/repository/file", "PUT,/course-sections/x1/restrictions",
        "PATCH,/course-sections/x1/visibility", "PUT,/course-sections/x1", "DELETE,/course-contents/x1",
        "PUT,/course-cohorts/x1/final-academic-statuses", "POST,/enrollments/x1/approve-exception",
        "POST,/course-cohorts/", "GET,/course-cohorts//sections", "GET,/course-cohorts/a%2Fb",
        "GET,/course-cohorts/a;b", "GET,/course-cohorts/..", "POST,/admin/section-availabilities/replay",
    })
    void deniesEverythingElseWithForbidden(String method, String path) throws Exception {
        MockHttpServletResponse response = run(request(method, path, "{}", true));

        assertEquals(403, response.getStatus());
        assertTrue(response.getContentAsString().contains("/errors/access-denied"));
        verify(chain, never()).doFilter(any(), any());
    }

    @Test
    void deniesAPathOutsideThePrivatePrefix() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/other/institution");
        AgentContext.set("claude-code");

        assertEquals(403, run(request).getStatus());
    }

    // ---- cohort creation ----

    @Test
    void acceptsADraftCohortWithNoPrivilegedFieldsAndReplaysTheBody() throws Exception {
        String body = "{\"course_base_id\":\"" + UUID.randomUUID() + "\",\"professor_id\":\"" + ACTOR
                + "\",\"professors\":[],\"professor_ids\":[],\"ai_enabled\":false,\"settings\":{\"professors\":[]}}";
        MockHttpServletRequest request = request("POST", "/course-cohorts", body, true);

        MockHttpServletResponse response = run(request);

        ArgumentCaptor<ServletRequest> forwarded = ArgumentCaptor.forClass(ServletRequest.class);
        verify(chain).doFilter(forwarded.capture(), any());
        assertEquals(200, response.getStatus());
        assertArrayEquals(body.getBytes(StandardCharsets.UTF_8), forwarded.getValue().getInputStream().readAllBytes());
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "{\"professors\":[{\"professor_id\":\"11111111-1111-1111-1111-111111111111\",\"role\":\"PROFESSOR\"}]}|professors",
        "{\"professor_ids\":[\"11111111-1111-1111-1111-111111111111\"]}|professor_ids",
        "{\"professor_id\":\"11111111-1111-1111-1111-111111111111\"}|professor_id",
        "{\"ai_enabled\":true}|ai_enabled",
        "{\"ai_enabled\":\"false\"}|ai_enabled",
        "{\"organization\":\"acme\"}|organization",
        "{\"git_organization\":\"acme\"}|git_organization",
        "{\"settings\":{\"professors\":[\"11111111-1111-1111-1111-111111111111\"]}}|settings.professors",
        "{\"settings\":{\"visibility\":\"PUBLIC\"}}|settings.visibility",
        "{\"settings\":{\"visibility\":\"private\"}}|settings.visibility",
        "{\"settings\":{\"visibility\":1}}|settings.visibility",
        "{\"settings\":{\"visibility\":[\"PRIVATE\"]}}|settings.visibility",
    })
    void rejectsPrivilegedCohortFields(String body, String field) throws Exception {
        MockHttpServletResponse response = run(request("POST", "/course-cohorts", body, true));

        assertEquals(400, response.getStatus());
        assertTrue(codes(response).contains(field + ":agent.field_not_allowed"), codes(response).toString());
        verify(chain, never()).doFilter(any(), any());
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "{\"settings\":{\"visibility\":\"PRIVATE\"}}",
        "{\"settings\":{\"visibility\":null}}",
        "{\"settings\":{\"display_name\":\"Draft\"}}",
        "{}",
    })
    void acceptsAPrivateOrAbsentCohortVisibility(String body) throws Exception {
        assertEquals(200, run(request("POST", "/course-cohorts", body, true)).getStatus());
        verify(chain).doFilter(any(), any());
    }

    @Test
    void allowsTheActorAsExplicitProfessorCaseInsensitively() throws Exception {
        String body = "{\"professor_id\":\"" + ACTOR.toString().toUpperCase() + "\"}";

        assertEquals(200, run(request("POST", "/course-cohorts", body, true)).getStatus());
    }

    // ---- sections ----

    @Test
    void acceptsAHiddenSectionOnADraftCohort() throws Exception {
        givenCohort(CohortStatus.DRAFT);

        for (String body : List.of("{\"title\":\"S\"}", "{\"title\":\"S\",\"is_visible\":false}",
                "{\"title\":\"S\",\"is_visible\":null,\"settings\":{\"content\":{\"html\":\"\"}}}")) {
            assertEquals(200, run(request("POST", "/course-cohorts/" + COHORT + "/sections", body, true)).getStatus());
        }
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "{\"title\":\"S\",\"is_visible\":true}|is_visible:agent.section_must_be_hidden",
        "{\"title\":\"S\",\"is_visible\":\"false\"}|is_visible:agent.section_must_be_hidden",
        "{\"title\":\"S\",\"settings\":{\"content\":{\"html\":\"<p>x</p>\"}}}|settings.content.html:agent.field_not_allowed",
    })
    void rejectsVisibleSectionsAndFreeHtml(String body, String expected) throws Exception {
        givenCohort(CohortStatus.DRAFT);

        MockHttpServletResponse response = run(request("POST", "/course-cohorts/" + COHORT + "/sections", body, true));

        assertEquals(400, response.getStatus());
        assertTrue(codes(response).contains(expected), codes(response).toString());
    }

    @ParameterizedTest
    @ValueSource(strings = {"ACTIVE", "ARCHIVED"})
    void rejectsSectionsOnANonDraftCohort(String status) throws Exception {
        givenCohort(CohortStatus.valueOf(status));

        MockHttpServletResponse response = run(request("POST", "/course-cohorts/" + COHORT + "/sections",
                "{\"title\":\"S\"}", true));

        assertEquals(409, response.getStatus());
        assertTrue(codes(response).contains("course_cohort_id:agent.cohort_not_draft"));
        verify(chain, never()).doFilter(any(), any());
    }

    @Test
    void rejectsSectionsOnAnUnknownCohortInsteadOfGuessing() throws Exception {
        MockHttpServletResponse response = run(request("POST", "/course-cohorts/" + COHORT + "/sections",
                "{\"title\":\"S\"}", true));

        assertEquals(409, response.getStatus());
    }

    // ---- contents ----

    @ParameterizedTest
    @ValueSource(strings = {"LINK", "VIDEO_EXTERNAL"})
    void acceptsExternalContentInAHiddenSectionOfADraftCohort(String type) throws Exception {
        givenCohort(CohortStatus.DRAFT);
        givenSection(false, COHORT);
        String body = content("").replace("LINK", type);

        MockHttpServletResponse response = run(request("POST", "/course-cohorts/" + COHORT + "/contents", body, true));

        assertEquals(200, response.getStatus());
        verify(chain).doFilter(any(), any());
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        ",\"repository_token\":\"ghp_x\"|repository_token:agent.field_not_allowed",
        ",\"repository_selection\":{\"x\":1}|repository_selection:agent.field_not_allowed",
        ",\"source_content_id\":\"11111111-1111-1111-1111-111111111111\"|source_content_id:agent.field_not_allowed",
        ",\"file_name\":\"a.pdf\"|file_name:agent.field_not_allowed",
        ",\"size\":10|size:agent.field_not_allowed",
        ",\"include_paths\":[\"src\"]|include_paths:agent.field_not_allowed",
        ",\"transcript_url\":\"http://example.org/t\"|transcript_url:agent.url_must_be_https",
    })
    void rejectsFilesRepositoriesAndCopies(String extra, String expected) throws Exception {
        givenCohort(CohortStatus.DRAFT);
        givenSection(false, COHORT);

        MockHttpServletResponse response = run(request("POST", "/course-cohorts/" + COHORT + "/contents",
                content(extra), true));

        assertEquals(400, response.getStatus());
        assertTrue(codes(response).contains(expected), codes(response).toString());
        verify(chain, never()).doFilter(any(), any());
    }

    @ParameterizedTest
    @ValueSource(strings = {"FILE", "GITHUB_REPO", "link", "", "OTHER"})
    void rejectsContentTypesOtherThanLinkOrExternalVideo(String type) throws Exception {
        givenCohort(CohortStatus.DRAFT);
        givenSection(false, COHORT);

        MockHttpServletResponse response = run(request("POST", "/course-cohorts/" + COHORT + "/contents",
                content("").replace("\"LINK\"", "\"" + type + "\""), true));

        assertEquals(400, response.getStatus());
        assertTrue(codes(response).contains("type:agent.content_type_not_allowed"));
    }

    @Test
    void rejectsPlainHttpAndMissingExternalUrls() throws Exception {
        givenCohort(CohortStatus.DRAFT);
        givenSection(false, COHORT);

        for (String body : List.of(content("").replace("https:", "http:"),
                content("").replace("\"external_url\":\"https://example.org/x\",", ""))) {
            MockHttpServletResponse response = run(request("POST", "/course-cohorts/" + COHORT + "/contents",
                    body, true));
            assertEquals(400, response.getStatus());
            assertTrue(codes(response).contains("external_url:agent.url_must_be_https"));
        }
    }

    @Test
    void rejectsContentWithNoSection() throws Exception {
        givenCohort(CohortStatus.DRAFT);
        String body = "{\"type\":\"LINK\",\"title\":\"T\",\"external_url\":\"https://example.org/x\"}";

        MockHttpServletResponse response = run(request("POST", "/course-cohorts/" + COHORT + "/contents", body, true));

        assertEquals(400, response.getStatus());
        assertTrue(codes(response).contains("course_section_id:agent.section_required"));
    }

    @Test
    void rejectsContentInAVisibleSection() throws Exception {
        givenCohort(CohortStatus.DRAFT);
        givenSection(true, COHORT);

        MockHttpServletResponse response = run(request("POST", "/course-cohorts/" + COHORT + "/contents",
                content(""), true));

        assertEquals(409, response.getStatus());
        assertTrue(codes(response).contains("course_section_id:agent.section_visible"));
    }

    @Test
    void rejectsContentInASectionOfAnotherCohortOrAnUnknownOne() throws Exception {
        givenCohort(CohortStatus.DRAFT);
        givenSection(false, UUID.randomUUID());
        assertEquals(409, run(request("POST", "/course-cohorts/" + COHORT + "/contents", content(""), true))
                .getStatus());

        when(sections.findById(SECTION)).thenReturn(Optional.empty());
        MockHttpServletResponse response = run(request("POST", "/course-cohorts/" + COHORT + "/contents",
                content(""), true));
        assertEquals(409, response.getStatus());
        assertTrue(codes(response).contains("course_section_id:agent.section_not_in_cohort"));
    }

    @Test
    void rejectsContentOnANonDraftCohort() throws Exception {
        givenCohort(CohortStatus.ACTIVE);
        givenSection(false, COHORT);

        MockHttpServletResponse response = run(request("POST", "/course-cohorts/" + COHORT + "/contents",
                content(""), true));

        assertEquals(409, response.getStatus());
        assertTrue(codes(response).contains("course_cohort_id:agent.cohort_not_draft"));
        verify(chain, never()).doFilter(any(), any());
    }

    @ParameterizedTest
    @ValueSource(strings = {"not json", "[]", ""})
    void rejectsUnreadableBodies(String body) throws Exception {
        MockHttpServletResponse response = run(request("POST", "/course-cohorts", body, true));

        assertEquals(400, response.getStatus());
        assertTrue(codes(response).contains("body:agent.body_invalid"));
    }

    // ---- human path ----

    // ---- cohort summary ----

    @Test
    void letsAnAgentReadTheSummaryOfACohortItTeaches() throws Exception {
        when(professors.existsByCourseCohortIdAndProfessorIdAndActiveTrue(COHORT, ACTOR)).thenReturn(true);

        MockHttpServletResponse response = run(request("GET", "/course-cohorts/" + COHORT + "/summary", null, true));

        assertEquals(200, response.getStatus());
        verify(chain).doFilter(any(), any());
    }

    @Test
    void deniesAnAgentTheSummaryOfACohortItDoesNotTeach() throws Exception {
        MockHttpServletResponse response = run(request("GET", "/course-cohorts/" + COHORT + "/summary", null, true));

        assertEquals(403, response.getStatus());
        assertEquals(List.of("course_cohort_id:agent.cohort_not_taught"), codes(response));
        verify(chain, never()).doFilter(any(), any());
    }

    @Test
    void keepsThePlatformSummaryClosedToAgents() throws Exception {
        assertEquals(403, run(request("GET", "/course-cohorts/summary", null, true)).getStatus());
        verify(chain, never()).doFilter(any(), any());
    }

    // ---- cohort roster ----

    private MockHttpServletRequest roster(String scopes) {
        MockHttpServletRequest request = request("GET", "/course-cohorts/" + COHORT + "/roster", null, true);
        if (scopes != null) {
            request.addHeader(IdentityHeaders.AGENT_SCOPES, scopes);
        }
        return request;
    }

    @ParameterizedTest
    @ValueSource(strings = {"agent.read", "agent.read,agent.draft", "agent.draft agent.read agent.rubric.write"})
    void letsAnAgentWithTheReadScopeReadTheStudentsOfACohortItTeaches(String scopes) throws Exception {
        when(professors.existsByCourseCohortIdAndProfessorIdAndActiveTrue(COHORT, ACTOR)).thenReturn(true);

        MockHttpServletResponse response = run(roster(scopes));

        assertEquals(200, response.getStatus());
        verify(chain).doFilter(any(), any());
    }

    @ParameterizedTest
    @ValueSource(strings = {"agent.draft", "agent.draft,agent.rubric.write", "agent.rubric.write",
        "agent.reader", "agent.read.x", "read", ""})
    void deniesTheRosterToAnAgentTokenWithoutTheReadScope(String scopes) throws Exception {
        when(professors.existsByCourseCohortIdAndProfessorIdAndActiveTrue(COHORT, ACTOR)).thenReturn(true);

        MockHttpServletResponse response = run(roster(scopes));

        assertEquals(403, response.getStatus());
        assertEquals(List.of("scope:agent.scope_missing"), codes(response));
        verify(chain, never()).doFilter(any(), any());
    }

    @Test
    void deniesTheRosterWhenTheScopesHeaderIsAbsent() throws Exception {
        when(professors.existsByCourseCohortIdAndProfessorIdAndActiveTrue(COHORT, ACTOR)).thenReturn(true);

        MockHttpServletResponse response = run(roster(null));

        assertEquals(403, response.getStatus());
        verify(chain, never()).doFilter(any(), any());
    }

    @Test
    void deniesAnAgentTheRosterOfACohortItDoesNotTeachLikeTheOtherCohortReads() throws Exception {
        when(professors.existsByCourseCohortIdAndProfessorIdAndActiveTrue(COHORT, ACTOR)).thenReturn(false);

        MockHttpServletResponse response = run(roster("agent.read"));

        assertEquals(403, response.getStatus());
        assertEquals(List.of("course_cohort_id:agent.cohort_not_taught"), codes(response));
        verify(chain, never()).doFilter(any(), any());
    }

    @ParameterizedTest
    @ValueSource(strings = {"size=1000", "expand=email", "fields=email,student_number", "role=PROFESSOR",
        "status=VALIDATED", "search=ana", "focus_user_id=11111111-1111-1111-1111-111111111101", "x"})
    void refusesEveryQueryParameterOnTheRoster(String query) throws Exception {
        when(professors.existsByCourseCohortIdAndProfessorIdAndActiveTrue(COHORT, ACTOR)).thenReturn(true);
        MockHttpServletRequest request = roster("agent.read");
        request.setQueryString(query);
        for (String pair : query.split("&")) {
            String[] parts = pair.split("=", 2);
            request.addParameter(parts[0], parts.length > 1 ? parts[1] : "");
        }

        MockHttpServletResponse response = run(request);

        assertEquals(400, response.getStatus());
        assertEquals(List.of("query:agent.field_not_allowed"), codes(response));
        verify(chain, never()).doFilter(any(), any());
    }

    @ParameterizedTest
    @ValueSource(strings = {"/participants", "/roster/x", "/students", "/participants/export"})
    void keepsTheParticipantsListAndOtherRosterPathsClosedToAgents(String suffix) throws Exception {
        when(professors.existsByCourseCohortIdAndProfessorIdAndActiveTrue(COHORT, ACTOR)).thenReturn(true);
        MockHttpServletRequest request = request("GET", "/course-cohorts/" + COHORT + suffix, null, true);
        request.addHeader(IdentityHeaders.AGENT_SCOPES, "agent.read,agent.draft");

        assertEquals(403, run(request).getStatus());
        verify(chain, never()).doFilter(any(), any());
    }

    @Test
    void leavesAHumanRosterReadUntouched() throws Exception {
        MockHttpServletRequest request = request("GET", "/course-cohorts/" + COHORT + "/roster", null, false);
        request.setQueryString("size=1000");

        assertEquals(200, run(request).getStatus());
        verify(chain).doFilter(any(), any());
        verifyNoInteractions(professors);
    }

    // ---- cohort clone ----

    private static String clone(String extra) {
        return "{\"name\":\"PIV 2027\",\"start_date\":\"2027-03-01\",\"end_date\":\"2027-07-31\","
                + "\"inherit_professors\":false" + extra + "}";
    }

    @Test
    void acceptsTheCloneOfATaughtCohortAndReplaysTheBody() throws Exception {
        when(professors.existsByCourseCohortIdAndProfessorIdAndActiveTrue(COHORT, ACTOR)).thenReturn(true);
        String body = clone(",\"git_organization\":\"tup-2027\",\"professors\":[],"
                + "\"settings\":{\"visibility\":\"PRIVATE\",\"git_organization\":\"tup-2027\"}");

        MockHttpServletResponse response = run(request("POST", "/course-cohorts/" + COHORT + "/clone", body, true));

        ArgumentCaptor<ServletRequest> forwarded = ArgumentCaptor.forClass(ServletRequest.class);
        verify(chain).doFilter(forwarded.capture(), any());
        assertEquals(200, response.getStatus());
        assertArrayEquals(body.getBytes(StandardCharsets.UTF_8), forwarded.getValue().getInputStream().readAllBytes());
        verify(cohorts, never()).findById(any());
    }

    @Test
    void deniesTheCloneOfACohortTheAgentDoesNotTeachBeforeReadingTheBody() throws Exception {
        MockHttpServletResponse response = run(request("POST", "/course-cohorts/" + COHORT + "/clone",
                "not json", true));

        assertEquals(403, response.getStatus());
        assertEquals(List.of("course_cohort_id:agent.cohort_not_taught"), codes(response));
        verify(chain, never()).doFilter(any(), any());
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "{\"name\":\"N\"}|inherit_professors:agent.inherit_professors_must_be_false",
        "{\"inherit_professors\":true}|inherit_professors:agent.inherit_professors_must_be_false",
        "{\"inherit_professors\":\"false\"}|inherit_professors:agent.inherit_professors_must_be_false",
        "{\"inherit_professors\":null}|inherit_professors:agent.inherit_professors_must_be_false",
        "{\"inherit_professors\":false,\"professors\":[{\"professor_id\":\"11111111-1111-1111-1111-111111111111\"}]}"
            + "|professors:agent.field_not_allowed",
        "{\"inherit_professors\":false,\"professors\":\"x\"}|professors:agent.field_not_allowed",
        "{\"inherit_professors\":false,\"organization\":\"UBA\"}|organization:agent.field_not_allowed",
        "{\"inherit_professors\":false,\"settings\":{\"visibility\":\"PUBLIC\"}}"
            + "|settings.visibility:agent.field_not_allowed",
        "{\"inherit_professors\":false,\"settings\":{\"professors\":[\"11111111-1111-1111-1111-111111111111\"]}}"
            + "|settings.professors:agent.field_not_allowed",
    })
    void rejectsCloneRequestsThatCopyProfessorsOrChooseTheInstitution(String body, String expected)
            throws Exception {
        when(professors.existsByCourseCohortIdAndProfessorIdAndActiveTrue(COHORT, ACTOR)).thenReturn(true);

        MockHttpServletResponse response = run(request("POST", "/course-cohorts/" + COHORT + "/clone", body, true));

        assertEquals(400, response.getStatus());
        assertTrue(codes(response).contains(expected), codes(response).toString());
        verify(chain, never()).doFilter(any(), any());
    }

    @Test
    void leavesTheCloneOfAHumanUntouched() throws Exception {
        MockHttpServletRequest human = request("POST", "/course-cohorts/" + COHORT + "/clone",
                "{\"inherit_professors\":true,\"organization\":\"UBA\"}", false);

        run(human);

        verify(chain).doFilter(eq(human), any());
        verifyNoInteractions(professors);
    }

    @Test
    void leavesRequestsWithoutTheAgentHeaderUntouched() throws Exception {
        MockHttpServletRequest activate = request("PATCH", "/course-cohorts/x1/activate", "{}", false);
        MockHttpServletRequest visible = request("POST", "/course-cohorts/" + COHORT + "/sections",
                "{\"title\":\"S\",\"is_visible\":true}", false);
        MockHttpServletRequest file = request("POST", "/course-cohorts/" + COHORT + "/contents",
                "{\"type\":\"FILE\",\"repository_token\":\"t\"}", false);

        run(activate);
        run(visible);
        run(file);

        verify(chain).doFilter(eq(activate), any());
        verify(chain).doFilter(eq(visible), any());
        verify(chain).doFilter(eq(file), any());
        verify(cohorts, never()).findById(any());
    }

    @Test
    void guardsTheAgentHeaderEvenWhenTheAgentContextIsEmpty() throws Exception {
        MockHttpServletRequest request = request("PATCH", "/course-cohorts/x1/activate", "{}", false);
        request.addHeader(IdentityHeaders.AGENT_CLIENT_ID, "claude-code");

        assertEquals(403, run(request).getStatus());
        verify(chain, never()).doFilter(any(), any());
    }

    @Test
    void aBlankAgentHeaderStillCountsAsAnAgentRequest() throws Exception {
        MockHttpServletRequest request = request("PATCH", "/course-cohorts/x1/activate", "{}", false);
        AgentContext.set("");

        assertEquals(403, run(request).getStatus());
    }
}
