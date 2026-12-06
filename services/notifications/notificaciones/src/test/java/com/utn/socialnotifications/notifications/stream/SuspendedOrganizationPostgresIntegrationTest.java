package com.utn.socialnotifications.notifications.stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.utn.socialnotifications.common.web.ApiException;
import com.utn.socialnotifications.support.Organizations;
import com.utn.socialnotifications.support.PostgresIntegrationTest;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * The suspension of an organization outlives a restart of this service (A4 N-6): a registry built
 * after the suspension, with an empty memory, still refuses the streams of the suspended tenant.
 */
@DisplayName("Suspended organizations on PostgreSQL")
class SuspendedOrganizationPostgresIntegrationTest extends PostgresIntegrationTest {

    private static final long TIMEOUT = 1_800_000L;

    private static final long HEARTBEAT = 25_000L;

    @Autowired
    private SuspendedOrganizationRepository suspensions;

    @AfterEach
    void cleanUp() {
        suspensions.deleteAll();
    }

    @Test
    @DisplayName("A node that restarted after the suspension still refuses the organization's streams")
    void aRestartedNodeStillRefusesTheSuspendedOrganization() {
        newNode().suspendOrganization(Organizations.ORG_B, UUID.randomUUID());

        NotificationStreamRegistry restarted = newNode();

        assertThrows(ApiException.class, () -> restarted.subscribe(Organizations.ORG_B, UUID.randomUUID()));
        assertThat(restarted.subscribe(Organizations.ORG_A, UUID.randomUUID())).isNotNull();
    }

    @Test
    @DisplayName("Reactivating the organization reopens its streams on every node")
    void reactivationReopensTheStreams() {
        newNode().suspendOrganization(Organizations.ORG_B, UUID.randomUUID());

        newNode().reactivateOrganization(Organizations.ORG_B);

        SseEmitter emitter = newNode().subscribe(Organizations.ORG_B, UUID.randomUUID());
        assertThat(emitter).isNotNull();
        assertThat(suspensions.existsById(Organizations.ORG_B)).isFalse();
    }

    @Test
    @DisplayName("Suspending twice stores one record")
    void suspendingTwiceStoresOneRecord() {
        NotificationStreamRegistry node = newNode();
        node.suspendOrganization(Organizations.ORG_B, UUID.randomUUID());
        node.suspendOrganization(Organizations.ORG_B, UUID.randomUUID());

        assertThat(suspensions.count()).isEqualTo(1);
    }

    private NotificationStreamRegistry newNode() {
        return new NotificationStreamRegistry(new NotificationStreamProperties(TIMEOUT, HEARTBEAT),
                timeout -> new SseEmitter(timeout), suspensions);
    }
}
