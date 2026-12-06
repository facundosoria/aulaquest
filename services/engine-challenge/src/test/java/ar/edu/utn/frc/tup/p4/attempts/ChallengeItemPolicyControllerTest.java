package ar.edu.utn.frc.tup.p4.attempts;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.attempts.controller.ChallengeItemPolicyController;
import ar.edu.utn.frc.tup.p4.attempts.service.ChallengeItemPolicyQuery;
import ar.edu.utn.frc.tup.p4.challenges.ChallengeWebFixture;
import ar.edu.utn.frc.tup.p4.platform.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.platform.security.CurrentUser;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.ChallengeItemPolicyResponse;
import ar.edu.utn.frc.tup.p4.shared.error.ChallengeNotFoundException;
import ar.edu.utn.frc.tup.p4.shared.error.CourseAccessDeniedException;
import ar.edu.utn.frc.tup.p4.shared.error.CourseServiceUnavailableException;
import ar.edu.utn.frc.tup.p4.shared.error.RoadmapUnavailableException;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * HTTP contract of the item rules a student reads before opening an attempt (#489): roles,
 * the identity and node it passes on, snake_case names and the error answers.
 */
@SpringBootTest(classes = {ChallengeWebFixture.class, ChallengeItemPolicyControllerTest.Slice.class})
@AutoConfigureMockMvc
@DisplayName("ChallengeItemPolicyController HTTP Tests (#489)")
class ChallengeItemPolicyControllerTest {

    private static final UUID COURSE_ID = UUID.fromString("48900000-0000-4000-8000-0000000000a1");
    private static final UUID CHALLENGE_ID = UUID.fromString("48900000-0000-4000-8000-0000000000a2");
    private static final UUID NODE_ID = UUID.fromString("48900000-0000-4000-8000-0000000000a3");
    private static final UUID STUDENT_ID = UUID.fromString("48900000-0000-4000-8000-0000000000a4");
    private static final UUID PROFESSOR_ID = UUID.fromString("48900000-0000-4000-8000-0000000000a5");
    private static final String URL = "/api/engine-challenge/courses/" + COURSE_ID + "/challenges/"
            + CHALLENGE_ID + "/item-policy";
    private static final String URL_WITH_NODE = URL + "?node_id=" + NODE_ID;

    @Autowired
    private MockMvc http;

    @MockitoBean
    private ChallengeItemPolicyQuery query;

    private static ChallengeItemPolicyResponse policy() {
        return new ChallengeItemPolicyResponse(true, List.of("COIN_MULTIPLIER"), 1, false);
    }

    private void answers(boolean student, ChallengeItemPolicyResponse response) {
        when(query.read(eq(COURSE_ID), eq(CHALLENGE_ID), eq(NODE_ID), any(CurrentUser.class), eq(student)))
                .thenReturn(response);
    }

    @Test
    @DisplayName("a student reads the item rules with snake_case names")
    void studentReadsTheRules() throws Exception {
        answers(true, policy());

        http.perform(user(get(URL_WITH_NODE), STUDENT_ID, "STUDENT"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items_allowed").value(true))
                .andExpect(jsonPath("$.allowed_item_effects[0]").value("COIN_MULTIPLIER"))
                .andExpect(jsonPath("$.max_items_per_attempt").value(1))
                .andExpect(jsonPath("$.exam").value(false))
                .andExpect(jsonPath("$.itemsAllowed").doesNotExist())
                .andExpect(jsonPath("$.allowedItemEffects").doesNotExist())
                .andExpect(jsonPath("$.maxItemsPerAttempt").doesNotExist());
    }

    @Test
    @DisplayName("no limit travels as an explicit null, and an empty list as an empty array")
    void noLimitAndEmptyList() throws Exception {
        answers(true, new ChallengeItemPolicyResponse(true, List.of(), null, false));

        http.perform(user(get(URL_WITH_NODE), STUDENT_ID, "STUDENT"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.allowed_item_effects").isArray())
                .andExpect(jsonPath("$.allowed_item_effects").isEmpty())
                .andExpect(jsonPath("$.max_items_per_attempt").value(nullValue()));
    }

    @Test
    @DisplayName("an exam that takes no items says both")
    void examWithoutItems() throws Exception {
        answers(true, new ChallengeItemPolicyResponse(false, List.of(), null, true));

        http.perform(user(get(URL_WITH_NODE), STUDENT_ID, "STUDENT"))
                .andExpect(jsonPath("$.items_allowed").value(false))
                .andExpect(jsonPath("$.exam").value(true));
    }

    @Test
    @DisplayName("the node is optional: without it only the version rules are read")
    void nodeIsOptional() throws Exception {
        when(query.read(eq(COURSE_ID), eq(CHALLENGE_ID), isNull(), any(CurrentUser.class), eq(true)))
                .thenReturn(policy());

        http.perform(user(get(URL), STUDENT_ID, "STUDENT")).andExpect(status().isOk());

        verify(query).read(eq(COURSE_ID), eq(CHALLENGE_ID), isNull(), any(CurrentUser.class), eq(true));
    }

    @Test
    @DisplayName("the student reaches the read with its identity, organization and node")
    void passesTheStudentAndTheNode() throws Exception {
        answers(true, policy());
        ArgumentCaptor<CurrentUser> caller = ArgumentCaptor.forClass(CurrentUser.class);

        http.perform(user(get(URL_WITH_NODE), STUDENT_ID, "STUDENT")).andExpect(status().isOk());

        verify(query).read(eq(COURSE_ID), eq(CHALLENGE_ID), eq(NODE_ID), caller.capture(), eq(true));
        assertThat(caller.getValue().id()).isEqualTo(STUDENT_ID);
        assertThat(caller.getValue().organizationId()).isEqualTo(TestOrganizations.TEST_ORGANIZATION);
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"PROFESSOR", "ADMIN", "GESTOR"})
    @DisplayName("course staff reads it without being checked as a student")
    void staffIsNotCheckedAsStudent(String role) throws Exception {
        answers(false, policy());

        http.perform(user(get(URL_WITH_NODE), PROFESSOR_ID, role)).andExpect(status().isOk());

        verify(query).read(eq(COURSE_ID), eq(CHALLENGE_ID), eq(NODE_ID), any(CurrentUser.class), eq(false));
    }

    @Test
    @DisplayName("a role outside the course roles is refused")
    void unknownRoleIsForbidden() throws Exception {
        http.perform(user(get(URL_WITH_NODE), STUDENT_ID, "GUEST")).andExpect(status().isForbidden());
        verifyNoInteractions(query);
    }

    @Test
    @DisplayName("without identity the read is unauthorized")
    void withoutIdentityIsUnauthorized() throws Exception {
        http.perform(get(URL_WITH_NODE)).andExpect(status().isUnauthorized());
        verifyNoInteractions(query);
    }

    @Test
    @DisplayName("a service principal cannot read it: it is a person route")
    void serviceIsRefused() throws Exception {
        http.perform(get(URL_WITH_NODE)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "service")
                        .header(IdentityHeaders.SERVICE_ID, "roadmap-service")
                        .header(IdentityHeaders.SERVICE_SCOPES, "challenges.catalog.read"))
                .andExpect(status().isForbidden());
        verifyNoInteractions(query);
    }

    @Test
    @DisplayName("a person without organization context answers 404 and nothing is read")
    void withoutOrganizationIsNotFound() throws Exception {
        http.perform(get(URL_WITH_NODE)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, STUDENT_ID)
                        .header(IdentityHeaders.USER_ROLES, "STUDENT"))
                .andExpect(status().isNotFound());
        verifyNoInteractions(query);
    }

    @Test
    @DisplayName("a challenge that is not published, or of another organization, answers 404")
    void unpublishedIsNotFound() throws Exception {
        when(query.read(eq(COURSE_ID), eq(CHALLENGE_ID), eq(NODE_ID), any(CurrentUser.class), eq(true)))
                .thenThrow(new ChallengeNotFoundException(CHALLENGE_ID));

        http.perform(user(get(URL_WITH_NODE), STUDENT_ID, "STUDENT")).andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("a student outside the course is refused")
    void notEnrolledIsForbidden() throws Exception {
        when(query.read(eq(COURSE_ID), eq(CHALLENGE_ID), eq(NODE_ID), any(CurrentUser.class), eq(true)))
                .thenThrow(new CourseAccessDeniedException("Student is not enrolled in the requested course"));

        http.perform(user(get(URL_WITH_NODE), STUDENT_ID, "STUDENT")).andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("Roadmap being down answers 503, so the client does not promise items")
    void roadmapDownIsServiceUnavailable() throws Exception {
        when(query.read(eq(COURSE_ID), eq(CHALLENGE_ID), eq(NODE_ID), any(CurrentUser.class), eq(true)))
                .thenThrow(new RoadmapUnavailableException());

        http.perform(user(get(URL_WITH_NODE), STUDENT_ID, "STUDENT")).andExpect(status().isServiceUnavailable());
    }

    @Test
    @DisplayName("Courses being down while checking the enrollment answers 503")
    void coursesDownIsServiceUnavailable() throws Exception {
        when(query.read(eq(COURSE_ID), eq(CHALLENGE_ID), eq(NODE_ID), any(CurrentUser.class), eq(true)))
                .thenThrow(new CourseServiceUnavailableException());

        http.perform(user(get(URL_WITH_NODE), STUDENT_ID, "STUDENT")).andExpect(status().isServiceUnavailable());
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {
        "/api/engine-challenge/courses/not-a-uuid/challenges/" + "48900000-0000-4000-8000-0000000000a2"
                + "/item-policy",
        "/api/engine-challenge/courses/48900000-0000-4000-8000-0000000000a1/challenges/not-a-uuid/item-policy",
        "/api/engine-challenge/courses/48900000-0000-4000-8000-0000000000a1/challenges/"
                + "48900000-0000-4000-8000-0000000000a2/item-policy?node_id=not-a-uuid"
    })
    @DisplayName("a malformed identifier is a bad request and nothing is read")
    void malformedIdIsBadRequest(String url) throws Exception {
        http.perform(user(get(url), STUDENT_ID, "STUDENT")).andExpect(status().isBadRequest());
        verifyNoInteractions(query);
    }

    private MockHttpServletRequestBuilder user(MockHttpServletRequestBuilder request, UUID id, String role) {
        return request
                .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                .header(IdentityHeaders.USER_ID, id)
                .header(IdentityHeaders.USER_ROLES, role)
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.TEST_ORGANIZATION_ID);
    }

    @TestConfiguration(proxyBeanMethods = false)
    @Import({ChallengeWebFixture.class, ChallengeItemPolicyController.class})
    static class Slice {
    }
}
