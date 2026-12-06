package ar.edu.utn.frc.tup.p4.community.support;

import ar.edu.utn.frc.tup.p4.community.cohorts.services.CohortMembershipPort;
import ar.edu.utn.frc.tup.p4.community.integration.challenges.ChallengeClientPort;
import ar.edu.utn.frc.tup.p4.community.integration.courses.CourseClient;
import ar.edu.utn.frc.tup.p4.community.integration.roadmap.RoadmapClient;
import ar.edu.utn.frc.tup.p4.community.integration.users.UsersClient;
import ar.edu.utn.frc.tup.p4.community.storage.StoragePort;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

public abstract class AbstractIntegrationTest extends AbstractRealClientsIntegrationTest {

    @MockitoBean
    protected UsersClient usersClient;

    @MockitoBean
    protected CohortMembershipPort cohortMembershipPort;

    @MockitoBean
    protected StoragePort storagePort;

    @MockitoBean
    protected CourseClient courseClient;

    @MockitoBean
    protected ChallengeClientPort challengeClientPort;

    @MockitoBean
    protected RoadmapClient roadmapClient;
}
