package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.EvaluationRevisionEntity;
import ar.edu.utn.frc.tup.p4.entities.RecalculationEntity;
import ar.edu.utn.frc.tup.p4.models.RecalculationStatus;
import ar.edu.utn.frc.tup.p4.models.RevisionStatus;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

/** #197: refreshProgress tiene que correr sobre el H2 de dev y tests, no solo sobre PostgreSQL. */
@SpringBootTest
@Transactional
class RecalculationRepositoryTest {

    @Autowired
    private EntityManager entityManager;

    @Autowired
    private RecalculationRepository recalculations;

    @Autowired
    private EvaluationRevisionRepository revisions;

    private Long recalculation(final String revisionStatus, final boolean deleted) {
        final RecalculationEntity recalculation = new RecalculationEntity();
        if (deleted) {
            recalculation.markDeleted(Instant.now());
        }
        final Long id = recalculations.save(recalculation).getId();
        final EvaluationRevisionEntity revision = new EvaluationRevisionEntity();
        revision.setRecalculationId(id);
        revision.setStatus(revisionStatus);
        revisions.save(revision);
        return id;
    }

    private String status(final Long id) {
        return recalculations.findById(id).orElseThrow().getStatus();
    }

    @Test
    @DisplayName("#197: deriva el estado en H2, ignora los borrados y no reescribe estados iguales")
    void refreshProgressRunsOnH2() {
        final Long pending = recalculation(RevisionStatus.PREPARING, false);
        final Long completed = recalculation(RevisionStatus.CONFIRMED, false);
        final Long incompatible = recalculation(RevisionStatus.INCOMPATIBLE, false);
        final Long deleted = recalculation(RevisionStatus.CONFIRMED, true);
        entityManager.flush();

        // El contexto cacheado comparte la base con otros tests que dejan pedidos: el conteo exacto no es nuestro.
        assertThat(recalculations.refreshProgress()).isGreaterThanOrEqualTo(2);
        assertThat(recalculations.refreshProgress()).isZero();

        entityManager.clear();
        assertThat(status(pending)).isEqualTo(RecalculationStatus.PENDING);
        assertThat(status(completed)).isEqualTo(RecalculationStatus.COMPLETED);
        assertThat(status(incompatible)).isEqualTo(RecalculationStatus.INCOMPATIBLE);
        assertThat(status(deleted)).isEqualTo(RecalculationStatus.PENDING);
    }
}
