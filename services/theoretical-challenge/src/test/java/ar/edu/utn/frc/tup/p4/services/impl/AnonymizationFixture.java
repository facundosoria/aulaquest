package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.entities.ContentEntity;
import ar.edu.utn.frc.tup.p4.entities.DraftAttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.ItemEntity;
import ar.edu.utn.frc.tup.p4.entities.ItemVersionEntity;
import ar.edu.utn.frc.tup.p4.models.AppealStatus;
import ar.edu.utn.frc.tup.p4.models.CorrectionMode;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.ContentRepository;
import ar.edu.utn.frc.tup.p4.repositories.DraftAttemptRepository;
import ar.edu.utn.frc.tup.p4.repositories.ItemRepository;
import ar.edu.utn.frc.tup.p4.services.EvaluationService;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

/**
 * Datos de prueba de HU19: alumnos con entregas corregidas de verdad y con fechas en el pasado.
 *
 * <p>Las entregas pasan por {@code EvaluationService.submit}, el mismo camino que usa el alumno
 * (HU65), para que la nota, el estado y el detalle por pregunta sean los que calcula el servicio y no
 * valores escritos a mano: el CA2 pide que eso no cambie, y solo tiene sentido si es real.</p>
 *
 * <p>Para envejecer una entrega se usan {@code UPDATE} directos sobre las fechas: la regla de D13
 * mira cuanto paso desde la ultima actividad, y el reloj del servicio no se puede mover solo para
 * los datos de un test sin mover tambien el del proceso que se esta probando.</p>
 *
 * <p>Es propio de los tests de HU19 y no vive en {@code support/}: no es infraestructura comun
 * (AGENTS.md §8).</p>
 */
public final class AnonymizationFixture {

    /** El profesor que compone los cuestionarios de prueba. */
    public static final String TEACHER = "prof-hu19";

    /** Lo que vale cada una de las dos preguntas del cuestionario. */
    private static final BigDecimal HALF = new BigDecimal("50.00");

    /** El total del cuestionario (CI-69). */
    private static final BigDecimal FULL = new BigDecimal("100.00");

    private final ItemRepository items;
    private final ContentRepository contents;
    private final DraftAttemptRepository drafts;
    private final EvaluationService evaluations;
    private final JdbcTemplate jdbc;
    private final Clock clock;

    /**
     * Arma el fixture con los beans del contexto del test.
     *
     * @param itemRepository        el banco
     * @param contentRepository     los cuestionarios
     * @param draftRepository       los intentos
     * @param evaluationService     la entrega del alumno (HU65)
     * @param jdbcTemplate          para envejecer fechas y limpiar
     * @param appClock              el reloj del servicio
     */
    public AnonymizationFixture(final ItemRepository itemRepository, final ContentRepository contentRepository,
                                final DraftAttemptRepository draftRepository, final EvaluationService evaluationService,
                                final JdbcTemplate jdbcTemplate, final Clock appClock) {
        this.items = itemRepository;
        this.contents = contentRepository;
        this.drafts = draftRepository;
        this.evaluations = evaluationService;
        this.jdbc = jdbcTemplate;
        this.clock = appClock;
    }

    /**
     * Un cuestionario de correccion inmediata con dos preguntas de verdadero/falso de 50 puntos,
     * las dos con respuesta correcta {@code true}.
     *
     * @return el cuestionario y sus dos versiones
     */
    public Quiz quiz() {
        final Instant now = clock.instant();
        final ItemVersionEntity first = trueFalse("La JVM ejecuta bytecode.", now);
        final ItemVersionEntity second = trueFalse("Java tiene herencia simple de clases.", now);
        final ContentEntity content = new ContentEntity(TestOrganizations.PRIMARY, UUID.randomUUID(), TEACHER, now);
        content.setCorrection(CorrectionMode.IMMEDIATE);
        content.setTotalPoints(FULL);
        content.addItem(first, 1, HALF);
        content.addItem(second, 2, HALF);
        return new Quiz(contents.saveAndFlush(content).getId(), first.getId(), second.getId());
    }

    /**
     * Un intento abierto, todavia sin entregar.
     *
     * @param quiz     el cuestionario
     * @param student  el alumno
     * @param openedAt cuando se abrio; tambien es su ultimo guardado
     * @param closesAt el plazo que mando el motor, o {@code null} si no mando ninguno (hoy, siempre)
     * @return el id del intento
     */
    public UUID openAttempt(final Quiz quiz, final String student, final Instant openedAt, final Instant closesAt) {
        final UUID deliveryId = UUID.randomUUID();
        drafts.saveAndFlush(DraftAttemptEntity.builder().correctionDeadlineHours(72)
                .deliveryId(deliveryId)
                .contentId(quiz.contentId())
                .studentId(student)
                .presentedVersions(List.of(quiz.firstVersion(), quiz.secondVersion()).toString())
                .answers(answers(quiz, true, true))
                .closed(false)
                .createdAt(openedAt)
                .updatedAt(openedAt)
                .closesAt(closesAt)
                .build());
        return deliveryId;
    }

    /**
     * Un intento entregado y corregido por el servicio. Con {@code true} en las dos respuestas la
     * nota es 100; con una sola, 50; con ninguna, 0.
     *
     * @param quiz    el cuestionario
     * @param student el alumno
     * @param first   la respuesta a la primera pregunta
     * @param second  la respuesta a la segunda pregunta
     * @return el id del intento
     */
    public UUID submitted(final Quiz quiz, final String student, final boolean first, final boolean second) {
        final UUID deliveryId = UUID.randomUUID();
        final Instant now = clock.instant();
        drafts.saveAndFlush(DraftAttemptEntity.builder().correctionDeadlineHours(72)
                .deliveryId(deliveryId)
                .contentId(quiz.contentId())
                .studentId(student)
                .presentedVersions(List.of(quiz.firstVersion(), quiz.secondVersion()).toString())
                .answers(answers(quiz, first, second))
                .closed(false)
                .createdAt(now)
                .updatedAt(now)
                .build());
        evaluations.submit(student, deliveryId);
        return deliveryId;
    }

    /**
     * Mueve toda la actividad de un intento al instante dado: apertura, ultimo guardado y, si se
     * entrego, el cierre de la evaluacion.
     *
     * @param deliveryId el intento
     * @param at         el instante nuevo
     */
    public void backdate(final UUID deliveryId, final Instant at) {
        backdateDraft(deliveryId, at);
        backdateClosure(deliveryId, at);
    }

    /**
     * Mueve solo la apertura y el ultimo guardado del borrador.
     *
     * @param deliveryId el intento
     * @param at         el instante nuevo
     */
    public void backdateDraft(final UUID deliveryId, final Instant at) {
        jdbc.update("UPDATE teoricos.draft_attempt SET created_at = ?, updated_at = ? WHERE delivery_id = ?",
                Timestamp.from(at), Timestamp.from(at), deliveryId);
    }

    /**
     * Mueve solo el cierre de la evaluacion del intento.
     *
     * @param deliveryId el intento
     * @param at         el instante nuevo
     */
    public void backdateClosure(final UUID deliveryId, final Instant at) {
        jdbc.update("UPDATE teoricos.evaluation SET created_at = ?, closed_at = ? WHERE delivery_id = ?",
                Timestamp.from(at), Timestamp.from(at), deliveryId);
    }

    /**
     * Hace cuantos anos fue algo, contado en anos calendario y en UTC, como la regla de D13.
     *
     * @param years cuantos anos atras
     * @return el instante
     */
    public Instant yearsAgo(final int years) {
        return clock.instant().atOffset(ZoneOffset.UTC).minusYears(years).toInstant();
    }

    /**
     * Una apelacion pendiente del alumno sobre una pregunta del intento (HU122), con su entrada en la cola de
     * correccion ya corregida.
     *
     * <p>Se escribe con SQL y no por {@code GradeAppealService}: el cuestionario de prueba es de verdadero/falso
     * y no tiene preguntas abiertas que apelar. Lo que importa aca es que la fila exista y guarde al alumno,
     * colgada de la evaluacion por la misma cadena de claves foraneas que una apelacion real.</p>
     *
     * @param deliveryId el intento, ya entregado
     * @param student    el alumno que apela
     * @return el id de la apelacion
     */
    public UUID appealed(final UUID deliveryId, final String student) {
        final Long evaluationItem = jdbc.queryForObject("SELECT ei.id FROM teoricos.evaluation_item ei "
                + "JOIN teoricos.evaluation e ON e.id = ei.evaluation_id WHERE e.delivery_id = ? "
                + "ORDER BY ei.id LIMIT 1", Long.class, deliveryId);
        final Timestamp now = Timestamp.from(clock.instant());
        final UUID correction = UUID.randomUUID();
        jdbc.update("INSERT INTO teoricos.manual_correction (id, evaluation_item_id, created_at, corrected_by, "
                + "corrected_at) VALUES (?, ?, ?, ?, ?)", correction, evaluationItem, now, TEACHER, now);
        final UUID appeal = UUID.randomUUID();
        jdbc.update("INSERT INTO teoricos.grade_appeal (id, manual_correction_id, student_id, reason, status, "
                + "previous_points, created_at) VALUES (?, ?, ?, ?, ?, ?, ?)",
                appeal, correction, student, "La respuesta cubre lo pedido.", AppealStatus.PENDING.name(), HALF, now);
        return appeal;
    }

    /**
     * El {@code student_id} que tiene hoy una apelacion.
     *
     * @param appealId la apelacion
     * @return el identificador guardado
     */
    public String appellantOf(final UUID appealId) {
        return jdbc.queryForObject("SELECT student_id FROM teoricos.grade_appeal WHERE id = ?", String.class, appealId);
    }

    /**
     * El {@code student_id} que tiene hoy un intento.
     *
     * @param deliveryId el intento
     * @return el identificador guardado
     */
    public String studentOf(final UUID deliveryId) {
        return jdbc.queryForObject("SELECT student_id FROM teoricos.draft_attempt WHERE delivery_id = ?",
                String.class, deliveryId);
    }

    /**
     * Borra todo lo que crean los tests de HU19, en el orden de las claves foraneas. Se hace con SQL
     * porque los repositorios no borran (HU20).
     */
    public void cleanup() {
        jdbc.update("DELETE FROM teoricos.anonymization_run");
        jdbc.update("DELETE FROM teoricos.grade_appeal");
        jdbc.update("DELETE FROM teoricos.manual_correction");
        jdbc.update("DELETE FROM teoricos.outbox_event");
        jdbc.update("DELETE FROM teoricos.evaluation_item");
        jdbc.update("DELETE FROM teoricos.evaluation");
        jdbc.update("DELETE FROM teoricos.calculated_item_draw");
        jdbc.update("DELETE FROM teoricos.draft_attempt");
        jdbc.update("DELETE FROM teoricos.content_items");
        jdbc.update("DELETE FROM teoricos.contents");
        jdbc.update("DELETE FROM teoricos.item_audit");
        jdbc.update("DELETE FROM teoricos.item_versions");
        jdbc.update("DELETE FROM teoricos.items");
    }

    private ItemVersionEntity trueFalse(final String statement, final Instant now) {
        final ItemEntity item = new ItemEntity(TestOrganizations.PRIMARY, TEACHER, now);
        item.addVersion(statement, ItemType.TRUE_FALSE, "{}", "{\"correct_value\":true}", now);
        return items.saveAndFlush(item).getVersions().getFirst();
    }

    private static String answers(final Quiz quiz, final boolean first, final boolean second) {
        return "[{\"item_version_id\":" + quiz.firstVersion() + ",\"response\":{\"value\":" + first + "}},"
                + "{\"item_version_id\":" + quiz.secondVersion() + ",\"response\":{\"value\":" + second + "}}]";
    }

    /**
     * Un cuestionario de prueba.
     *
     * @param contentId     el cuestionario
     * @param firstVersion  la version de la primera pregunta
     * @param secondVersion la version de la segunda pregunta
     */
    public record Quiz(UUID contentId, Long firstVersion, Long secondVersion) {
    }
}
