package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.entities.ContentEntity;
import ar.edu.utn.frc.tup.p4.entities.ItemEntity;
import ar.edu.utn.frc.tup.p4.models.CorrectionMode;
import ar.edu.utn.frc.tup.p4.models.GradingResult;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.ContentRepository;
import ar.edu.utn.frc.tup.p4.repositories.ItemRepository;
import jakarta.persistence.EntityManagerFactory;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * HU52 (CI-68) - Buscar la version vigente de cada pregunta no agrega una consulta por pregunta:
 * la pregunta, sus versiones y la version compuesta se traen en lote (N+1 senalado en la revision).
 */
@SpringBootTest
class CurrentCriterionGradingQueriesTest {

    /** Preguntas del contenido: con una consulta por pregunta, el conteo pasaria largamente el limite. */
    private static final int QUESTIONS = 10;

    /** Consultas que admite corregir el contenido entero, sin importar cuantas preguntas tenga. */
    private static final int MAX_QUERIES = 6;

    private static final String AUTHOR = "teacher-hu52-queries";

    @Autowired
    private GradingService grading;

    @Autowired
    private ContentRepository contents;

    @Autowired
    private ItemRepository items;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private EntityManagerFactory entityManagerFactory;

    @Autowired
    private JdbcTemplate jdbc;

    private UUID contentId;

    /** La H2 es compartida entre contextos: se borra solo lo que creo este test. */
    @AfterEach
    void cleanUp() {
        jdbc.update("DELETE FROM teoricos.content_items WHERE content_id = ?", contentId);
        jdbc.update("DELETE FROM teoricos.contents WHERE id = ?", contentId);
        jdbc.update("DELETE FROM teoricos.item_versions WHERE item_id IN (SELECT id FROM teoricos.items WHERE author_id = ?)",
                AUTHOR);
        jdbc.update("DELETE FROM teoricos.items WHERE author_id = ?", AUTHOR);
    }

    @Test
    @DisplayName("HU52 (CI-68) - corregir diez copias editadas lleva una cantidad fija de consultas, no una por pregunta")
    void gradingEditedCopiesTakesAConstantNumberOfQueries() {
        final TransactionTemplate transaction = new TransactionTemplate(transactionManager);
        final String answers = transaction.execute(status -> composeTenEditedCopies());
        final Statistics statistics = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
        statistics.setStatisticsEnabled(true);
        statistics.clear();

        final GradingResult result = transaction.execute(status ->
                grading.grade(contents.findById(contentId).orElseThrow(), answers, UUID.randomUUID()));

        final long queries = statistics.getPrepareStatementCount();
        statistics.setStatisticsEnabled(false);
        assertThat(result.grade()).as("cada copia se corrige con su clave arreglada").isEqualByComparingTo("100.00");
        assertThat(queries).isLessThanOrEqualTo(MAX_QUERIES);
    }

    /**
     * Diez copias de verdadero/falso con la clave mal cargada en la v1 y arreglada en la v2, y un
     * contenido que muestra la v1 de cada una.
     *
     * @return las respuestas del alumno, todas correctas segun la clave arreglada
     */
    private String composeTenEditedCopies() {
        final Instant now = Instant.now();
        final ContentEntity content = new ContentEntity(TestOrganizations.PRIMARY, UUID.randomUUID(), AUTHOR, now);
        content.setTotalPoints(new BigDecimal("100.00"));
        content.setCorrection(CorrectionMode.IMMEDIATE);
        final List<String> answers = new ArrayList<>();
        for (int order = 1; order <= QUESTIONS; order++) {
            final ItemEntity copy = new ItemEntity(TestOrganizations.PRIMARY, AUTHOR, now);
            copy.setSourceItemId(-1L);
            copy.setSourceItemVersionId(-1L);
            copy.addVersion("Q" + order, ItemType.TRUE_FALSE, "{}", "{\"correct_value\":true}", now);
            copy.addVersion("Q" + order, ItemType.TRUE_FALSE, "{}", "{\"correct_value\":false}", now);
            final ItemEntity saved = items.save(copy);
            content.addItem(saved.getVersions().get(0), order, new BigDecimal("10.00"));
            answers.add("{\"item_version_id\":" + saved.getVersions().get(0).getId() + ",\"response\":{\"value\":false}}");
        }
        contentId = contents.save(content).getId();
        return "[" + String.join(",", answers) + "]";
    }
}
