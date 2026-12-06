package ar.edu.utn.frc.tup.p4.assessment.session.application;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.SessionScope;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.AssessmentAccessDeniedException;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SessionRoutesTest {

    @Test
    void eachRouteFamilyNeedsItsOwnScope() {
        assertThat(SessionRoutes.requiredScope("batches", null)).contains(SessionScope.INGEST);
        assertThat(SessionRoutes.requiredScope("runs", null)).contains(SessionScope.INGEST);
        assertThat(SessionRoutes.requiredScope(SessionRoutes.HEARTBEAT, null)).contains(SessionScope.INGEST);
        assertThat(SessionRoutes.requiredScope(SessionRoutes.READY, null)).contains(SessionScope.INGEST);
        assertThat(SessionRoutes.requiredScope("stack-layer/manifest", null)).contains(SessionScope.INGEST);
        assertThat(SessionRoutes.requiredScope("stack-layer/blob/abc", null)).contains(SessionScope.INGEST);
        assertThat(SessionRoutes.requiredScope(SessionRoutes.ROBOT_SKINS, null)).contains(SessionScope.INGEST);
        assertThat(SessionRoutes.requiredScope(SessionRoutes.ROBOT_SKIN, null)).contains(SessionScope.INGEST);
        assertThat(SessionRoutes.requiredScope("ai/messages", null)).contains(SessionScope.AI);
        assertThat(SessionRoutes.requiredScope("ai/conversation", null)).contains(SessionScope.AI);
        assertThat(SessionRoutes.requiredScope("git/repo.git", null)).contains(SessionScope.GIT);
    }

    @Test
    void renewalLogoutAndUnknownRoutesNeedNoScope() {
        assertThat(SessionRoutes.requiredScope("token/refresh", null)).isEmpty();
        assertThat(SessionRoutes.requiredScope("logout", "AI")).isEmpty();
        assertThat(SessionRoutes.requiredScope("something/else", "INGEST")).isEmpty();
    }

    @Test
    void theDevPingTakesItsScopeFromTheQuery() {
        assertThat(SessionRoutes.requiredScope(SessionRoutes.DEV_PING, "ingest")).contains(SessionScope.INGEST);
        assertThat(SessionRoutes.requiredScope(SessionRoutes.DEV_PING, " AI ")).contains(SessionScope.AI);
        assertThat(SessionRoutes.requiredScope(SessionRoutes.DEV_PING, null)).isEmpty();
    }

    @Test
    void anUnknownDevScopeIsAccessDeniedInsteadOfAServerError() {
        assertThatThrownBy(() -> SessionRoutes.requiredScope(SessionRoutes.DEV_PING, "ADMIN"))
                .isInstanceOf(AssessmentAccessDeniedException.class);
    }
}
