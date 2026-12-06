package ar.edu.utn.frc.tup.p4.community.shared.exceptions;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frc.tup.p4.community.support.AbstractIntegrationTest;
import ar.edu.utn.frc.tup.p4.community.support.IdentityRequests;
import java.sql.Connection;
import java.util.Optional;
import java.util.UUID;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;

/**
 * Exhausts a two-connection Hikari pool (Flyway needs two while the context starts) and checks the exhausted request is answered as a transient,
 * retryable 503 instead of a generic 500. Open-in-view is on, like the dev and prod profiles.
 */
@TestPropertySource(properties = {
    "spring.datasource.hikari.maximum-pool-size=2",
    "spring.datasource.hikari.minimum-idle=2",
    "spring.datasource.hikari.connection-timeout=500",
    "spring.jpa.open-in-view=true"
})
class PoolExhaustionIT extends AbstractIntegrationTest {

    @Autowired
    private DataSource dataSource;

    @Test
    void anExhaustedPoolIsAnswered503WithRetryAfter() throws Exception {
        when(cohortMembershipPort.findRole(any(), any())).thenReturn(Optional.of("STUDENT"));
        final UUID cohortId = UUID.randomUUID();

        try (Connection first = dataSource.getConnection(); Connection second = dataSource.getConnection()) {
            assertThat(first).isNotSameAs(second);
            mvc.perform(get("/api/community/cohorts/{id}/tags", cohortId)
                            .with(IdentityRequests.asUser(UUID.randomUUID(), "STUDENT")))
                    .andExpect(status().isServiceUnavailable())
                    .andExpect(header().string("Retry-After", "5"))
                    .andExpect(jsonPath("$.code").value("SERVICE_UNAVAILABLE"))
                    .andExpect(jsonPath("$.params.dependency").value("database"));
        }
    }
}
