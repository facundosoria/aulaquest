package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.entities.ContentEntity;
import ar.edu.utn.frc.tup.p4.entities.ContentItemEntity;
import ar.edu.utn.frc.tup.p4.entities.ItemEntity;
import ar.edu.utn.frc.tup.p4.entities.ItemVersionEntity;
import ar.edu.utn.frc.tup.p4.grading.Corrector;
import ar.edu.utn.frc.tup.p4.grading.impl.MatchingCorrector;
import ar.edu.utn.frc.tup.p4.grading.impl.MultipleChoiceCorrector;
import ar.edu.utn.frc.tup.p4.grading.impl.OrderingCorrector;
import ar.edu.utn.frc.tup.p4.grading.impl.ShortAnswerCorrector;
import ar.edu.utn.frc.tup.p4.grading.impl.TrueFalseCorrector;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

/**
 * HU41-CA3 / BDD 4 (#3093): una pregunta de un tipo sin {@link Corrector} hace
 * fallar la correccion de forma explicita y auditable, en vez de ignorarla o de
 * ponerla en cero en silencio.
 *
 * <p>Hay dos barreras y se prueban las dos. La primera es el arranque: el
 * constructor de produccion no deja levantar el servicio si falta un tipo. La
 * segunda es la correccion: si igual llega una pregunta sin corrector (con el
 * constructor de test, que no exige completitud), {@code grade()} tira un 500
 * que nombra el tipo y deja un ERROR en el log. Que ese error no deje nada
 * guardado lo prueba {@code EvaluationServiceTest}, y que le llegue a G09 como
 * {@code ErrorApi} lo prueba {@code EvaluationControllerTest}.</p>
 */
class GradingServiceUnregisteredTypeTest {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();
    private static final Instant NOW = Instant.parse("2026-09-25T12:00:00Z");
    private static final String SECRET_ANSWER = "RESPUESTA-DEL-ALUMNO-5521";

    private final List<Corrector> originalCorrectors = List.of(new MultipleChoiceCorrector(), new TrueFalseCorrector(),
            new MatchingCorrector(), new OrderingCorrector());

    private ContentEntity content;
    private Logger logger;
    private ListAppender<ILoggingEvent> captured;

    @BeforeEach
    void setUp() {
        content = new ContentEntity(TestOrganizations.PRIMARY, UUID.randomUUID(), "teacher", NOW);
        add(1L, ItemType.TRUE_FALSE, "{}", "{\"correct_value\":true}", "50.00");
        add(2L, ItemType.SHORT_ANSWER, "{}", "{\"answers\":[\"Madrid\"]}", "50.00");

        logger = (Logger) LoggerFactory.getLogger(GradingService.class);
        captured = new ListAppender<>();
        captured.start();
        logger.addAppender(captured);
    }

    @AfterEach
    void tearDown() {
        logger.detachAppender(captured);
        captured.stop();
    }

    private void add(final Long versionId, final ItemType type, final String payload, final String criterion,
                     final String points) {
        final ItemVersionEntity version = new ItemEntity(TestOrganizations.PRIMARY, "teacher", NOW).addVersion("Q" + versionId, type, payload, criterion, NOW);
        version.setId(versionId);
        final ContentItemEntity item = content.addItem(version, content.getItems().size() + 1, new BigDecimal(points));
        item.setId(versionId * 10);
    }

    private static String answers() {
        return "[{\"item_version_id\":1,\"response\":{\"value\":true}},"
                + "{\"item_version_id\":2,\"response\":{\"answer\":\"" + SECRET_ANSWER + "\"}}]";
    }

    @Test
    @DisplayName("BDD 4 / CA3 - grading a question whose type has no Corrector fails explicitly, naming the type and the version")
    void grade_ca3UnregisteredTypeFailsExplicitly() {
        final GradingService service = new GradingService(originalCorrectors, MAPPER, mock(CalculatedDrawService.class), false);

        assertThatThrownBy(() -> service.grade(content, answers(), UUID.randomUUID()))
                .isInstanceOfSatisfying(ResponseStatusException.class, ex -> {
                    assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
                    assertThat(ex.getReason()).contains("SHORT_ANSWER").contains("itemVersionId=2");
                });
    }

    @Test
    @DisplayName("BDD 4 / CA3 - the failure leaves an auditable ERROR log with the type and ids, never the student's answers")
    void grade_ca3UnregisteredTypeLeavesAnAuditableLog() {
        final GradingService service = new GradingService(originalCorrectors, MAPPER, mock(CalculatedDrawService.class), false);

        assertThatThrownBy(() -> service.grade(content, answers(), UUID.randomUUID())).isInstanceOf(ResponseStatusException.class);

        assertThat(captured.list).singleElement().satisfies(event -> {
            assertThat(event.getLevel()).isEqualTo(Level.ERROR);
            assertThat(event.getFormattedMessage())
                    .contains("SHORT_ANSWER")
                    .contains("contentId=" + content.getId())
                    .contains("itemVersionId=2")
                    .doesNotContain(SECRET_ANSWER);
        });
    }

    @Test
    @DisplayName("CA3 - with the missing Corrector registered the same content is graded and nothing is logged as an error")
    void grade_ca3WithTheCorrectorRegisteredItGrades() {
        final GradingService service = new GradingService(List.of(new TrueFalseCorrector(), new ShortAnswerCorrector()),
                MAPPER, mock(CalculatedDrawService.class), false);

        assertThat(service.grade(content, "[{\"item_version_id\":1,\"response\":{\"value\":true}},"
                + "{\"item_version_id\":2,\"response\":{\"answer\":\"madrid \"}}]", UUID.randomUUID()).grade()).isEqualByComparingTo("100.00");
        assertThat(captured.list).noneMatch(event -> event.getLevel() == Level.ERROR);
    }

    @Test
    @DisplayName("CA3 - the service does not start without the Correctors of the four extended types, and names all of them")
    void constructor_ca3FailsNamingTheFourExtendedTypes() {
        assertThatThrownBy(() -> new GradingService(originalCorrectors, MAPPER, mock(CalculatedDrawService.class)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("SHORT_ANSWER")
                .hasMessageContaining("NUMERIC")
                .hasMessageContaining("MISSING_WORD")
                .hasMessageContaining("RANDOM_MATCHING");
    }
}
