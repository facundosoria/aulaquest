package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.services.courseCohort.CourseMembershipReplayService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class CourseMembershipReplayControllerTest {

    private MockMvc mockMvc;

    @Mock
    private CourseMembershipReplayService replayService;

    private CourseCohortsApiController cohortsApiController;

    @BeforeEach
    void setUp() {
        cohortsApiController = new CourseCohortsApiController(null, null, null, null);
        cohortsApiController.setCourseMembershipReplayService(replayService);
        mockMvc = MockMvcBuilders.standaloneSetup(cohortsApiController).build();
    }

    @Test
    void replayReturnsOkWithSnapshotCounts() throws Exception {
        when(replayService.replayActiveMemberships())
                .thenReturn(new CourseMembershipReplayService.ReplayResult(15, 120));

        mockMvc.perform(post("/api/course/admin/course-memberships/replay")
                        .contentType(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.professors").value(15))
                .andExpect(jsonPath("$.students").value(120));

        verify(replayService).replayActiveMemberships();
    }
}
