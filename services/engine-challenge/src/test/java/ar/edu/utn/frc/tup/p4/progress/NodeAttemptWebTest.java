package ar.edu.utn.frc.tup.p4.progress;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.platform.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.progress.controller.NodeAttemptController;
import ar.edu.utn.frc.tup.p4.progress.service.NodeCountedAttemptQuery;
import ar.edu.utn.frc.tup.p4.shared.api.progress.NodeCountedAttemptResponse;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AcademicResultStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.CountedAttempt;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.NodeAttemptState;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** Routes, roles and wire names of the node counted-attempt endpoints (#316). */
@SpringBootTest(classes = {ProgressWebFixture.class, NodeAttemptController.class})
@AutoConfigureMockMvc
class NodeAttemptWebTest {
    private static final UUID USER_ID = UUID.randomUUID();
    private static final UUID STUDENT_ID = UUID.randomUUID();
    private static final UUID COURSE_ID = UUID.randomUUID();
    private static final UUID NODE_ID = UUID.randomUUID();
    private static final UUID CHALLENGE_ID = UUID.randomUUID();
    private static final UUID ATTEMPT_ID = UUID.randomUUID();
    private static final String STUDENTS = "/api/engine-challenge/courses/" + COURSE_ID + "/students/";
    private static final String NODE = "/nodes/" + NODE_ID + "/challenges/" + CHALLENGE_ID + "/counted-attempt";

    @Autowired private MockMvc mvc;
    @MockitoBean private NodeCountedAttemptQuery query;

    private static NodeCountedAttemptResponse counted() {
        return new NodeCountedAttemptResponse(USER_ID, COURSE_ID, NODE_ID, CHALLENGE_ID, NodeAttemptState.COUNTED,
                ATTEMPT_ID, new BigDecimal("87.50"), AcademicResultStatus.PASSED, CountedAttempt.LAST, 2, 1, 100, null);
    }

    private static NodeCountedAttemptResponse without(NodeAttemptState state) {
        return new NodeCountedAttemptResponse(USER_ID, COURSE_ID, NODE_ID, CHALLENGE_ID, state,
                null, null, null, CountedAttempt.BEST, 0, 3, 100, null);
    }

    private static MockHttpServletRequestBuilder request(String path, String role) {
        return get(path).header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                .header(IdentityHeaders.USER_ID, USER_ID.toString())
                .header(IdentityHeaders.USER_ROLES, role)
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.TEST_ORGANIZATION_ID);
    }

    @Test
    void aStudentReadsTheirOwnNodeThroughTheMeRoute() throws Exception {
        when(query.read(any(), any(), any(), eq(COURSE_ID), eq(NODE_ID), eq(CHALLENGE_ID), eq(null))).thenReturn(counted());

        mvc.perform(request(STUDENTS + "me" + NODE, "STUDENT")).andExpect(status().isOk());

        verify(query).read(USER_ID, List.of("ROLE_STUDENT"), TestOrganizations.TEST_ORGANIZATION, COURSE_ID, NODE_ID, CHALLENGE_ID, null);
    }

    @Test
    void theAnswerTravelsInSnakeCase() throws Exception {
        when(query.read(any(), any(), any(), eq(COURSE_ID), eq(NODE_ID), eq(CHALLENGE_ID), eq(null))).thenReturn(counted());

        mvc.perform(request(STUDENTS + "me" + NODE, "STUDENT"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.student_id").value(USER_ID.toString()))
                .andExpect(jsonPath("$.course_id").value(COURSE_ID.toString()))
                .andExpect(jsonPath("$.node_id").value(NODE_ID.toString()))
                .andExpect(jsonPath("$.challenge_id").value(CHALLENGE_ID.toString()))
                .andExpect(jsonPath("$.state").value("COUNTED"))
                .andExpect(jsonPath("$.counted_attempt_id").value(ATTEMPT_ID.toString()))
                .andExpect(jsonPath("$.counted_score").value(87.5))
                .andExpect(jsonPath("$.verdict").value("PASSED"))
                .andExpect(jsonPath("$.counted_attempt_rule").value("LAST"))
                .andExpect(jsonPath("$.attempts_used").value(2))
                .andExpect(jsonPath("$.attempts_left").value(1))
                .andExpect(jsonPath("$.max_score").value(100))
                .andExpect(jsonPath("$.maxScore").doesNotExist())
                .andExpect(jsonPath("$.countedAttemptId").doesNotExist())
                .andExpect(jsonPath("$.attemptsLeft").doesNotExist());
    }

    @Test
    void aNodeWithoutCountedAttemptAnswersItsStateAndNulls() throws Exception {
        when(query.read(any(), any(), any(), eq(COURSE_ID), eq(NODE_ID), eq(CHALLENGE_ID), eq(null)))
                .thenReturn(without(NodeAttemptState.NO_HISTORICAL_REFERENCE));

        mvc.perform(request(STUDENTS + "me" + NODE, "STUDENT"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.state").value("NO_HISTORICAL_REFERENCE"))
                .andExpect(jsonPath("$.counted_attempt_id").doesNotExist())
                .andExpect(jsonPath("$.counted_score").doesNotExist())
                .andExpect(jsonPath("$.max_score").value(100))
                .andExpect(jsonPath("$.attempts_left").value(3));
    }

    @Test
    void aProfessorReadsTheStudentInThePath() throws Exception {
        when(query.read(any(), any(), any(), eq(COURSE_ID), eq(NODE_ID), eq(CHALLENGE_ID), eq(STUDENT_ID)))
                .thenReturn(counted());

        mvc.perform(request(STUDENTS + STUDENT_ID + NODE, "PROFESSOR")).andExpect(status().isOk());

        verify(query).read(USER_ID, List.of("ROLE_PROFESSOR"), TestOrganizations.TEST_ORGANIZATION, COURSE_ID, NODE_ID, CHALLENGE_ID, STUDENT_ID);
    }

    @Test
    void aCourseManagerReadsTheStudentInThePath() throws Exception {
        when(query.read(any(), any(), any(), eq(COURSE_ID), eq(NODE_ID), eq(CHALLENGE_ID), eq(STUDENT_ID)))
                .thenReturn(counted());

        mvc.perform(request(STUDENTS + STUDENT_ID + NODE, "GESTOR")).andExpect(status().isOk());

        verify(query).read(USER_ID, List.of("ROLE_GESTOR"), TestOrganizations.TEST_ORGANIZATION, COURSE_ID, NODE_ID, CHALLENGE_ID, STUDENT_ID);
    }

    @Test
    void anUnknownRoleIsForbiddenWithoutReading() throws Exception {
        mvc.perform(request(STUDENTS + "me" + NODE, "VISITOR")).andExpect(status().isForbidden());

        verifyNoInteractions(query);
    }

    @Test
    void aRequestWithoutIdentityIsRejectedWithoutReading() throws Exception {
        mvc.perform(get(STUDENTS + "me" + NODE)).andExpect(status().isUnauthorized());

        verifyNoInteractions(query);
    }

    @Test
    void aMalformedNodeIsABadRequest() throws Exception {
        mvc.perform(request(STUDENTS + "me/nodes/not-a-uuid/challenges/" + CHALLENGE_ID + "/counted-attempt",
                "STUDENT")).andExpect(status().isBadRequest());

        verifyNoInteractions(query);
    }
}
