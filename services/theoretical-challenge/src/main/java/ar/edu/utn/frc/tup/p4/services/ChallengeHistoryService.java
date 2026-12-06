package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.dtos.contents.ChallengeHistoryResponse;
import ar.edu.utn.frc.tup.p4.entities.ChallengeHistoryEntity;
import ar.edu.utn.frc.tup.p4.entities.ContentEntity;
import ar.edu.utn.frc.tup.p4.entities.ContentItemEntity;
import ar.edu.utn.frc.tup.p4.exceptions.TheoryErrorCode;
import ar.edu.utn.frc.tup.p4.exceptions.TheoryException;
import ar.edu.utn.frc.tup.p4.models.ChallengeOperation;
import ar.edu.utn.frc.tup.p4.repositories.ChallengeHistoryRepository;
import ar.edu.utn.frc.tup.p4.repositories.ContentRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Historial del cuestionario, escrito en la misma transaccion que el cambio. */
@Service
@RequiredArgsConstructor
public class ChallengeHistoryService {
    /** Registro persistente. */
    private final ChallengeHistoryRepository history;
    /** Versiones, incluidas las reemplazadas. */
    private final ContentRepository contents;
    /** Autorizacion del curso. */
    private final ContentAccessGuard access;
    /** Rol del actor segun Cursos. */
    private final CourseBankGuard courses;
    /** JSON del detalle. */
    private final JsonMapper mapper;
    /** CI-76: reloj de la aplicacion. */
    private final Clock clock;
    /** Nombre publico de quien hizo cada cambio, segun Usuarios. */
    private final G01Port users;
    /** Lee el historial en una transaccion que no espera a Usuarios. */
    private final TransactionTemplate transactions;

    /**
     * Registra una operacion dentro de la transaccion del cambio.
     * @param content version afectada
     * @param operation operacion
     * @param actorId identidad responsable
     * @param restoredFrom origen de restauracion, si corresponde
     * @param detail resumen sin datos de alumnos
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void record(final ContentEntity content, final ChallengeOperation operation, final String actorId,
                       final UUID restoredFrom, final Map<String, ?> detail) {
        if (content.getChallengeId() == null) {
            return;
        }
        final ChallengeHistoryEntity entry = new ChallengeHistoryEntity();
        entry.setOrganizationId(content.getOrganizationId());
        entry.setChallengeId(content.getChallengeId());
        entry.setContentId(content.getId());
        entry.setVersionNumber(contents.countByChallengeIdAndCreatedAtLessThanEqual(
                content.getChallengeId(), content.getCreatedAt()));
        entry.setOperation(operation);
        entry.setActorId(actorId);
        if (operation != ChallengeOperation.DEACTIVATE) {
            entry.setActorRole(content.getCourseCohortId() == null ? "PROFESSOR"
                    : courses.roleOf(content.getOrganizationId(), content.getCourseCohortId(), actorId).name());
        }
        entry.setRestoredFromContentId(restoredFrom);
        entry.setDetail(mapper.writeValueAsString(detail));
        entry.setOccurredAt(operation == ChallengeOperation.DEACTIVATE
                ? (Instant) detail.get("archived_at") : clock.instant());
        history.save(entry);
    }

    /**
     * Lee el historial completo del desafio autorizado, con el nombre de quien hizo cada cambio.
     *
     * <p>Los nombres se piden a Usuarios en un solo pedido y despues de cerrar la transaccion, para no retener
     * la conexion mientras responde.</p>
     *
     * @param userId lector
     * @param challengeId desafio
     * @return operaciones en orden de escritura
     */
    public List<ChallengeHistoryResponse> read(final String userId, final UUID challengeId) {
        final List<ChallengeHistoryEntity> entries = transactions.execute(tx -> {
            final ContentEntity latest = contents.findFirstByChallengeIdOrderByCreatedAtDesc(challengeId)
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,
                            "el desafio no tiene cuestionario"));
            access.requireReader(latest, userId);
            return history.findByOrganizationIdAndChallengeIdOrderByIdAsc(latest.getOrganizationId(), challengeId);
        });
        // Todas las entradas son de la organizacion del desafio: la consulta filtra por ella.
        final Map<String, String> names = entries.isEmpty() ? Map.of() : users.displayNamesOf(
                entries.getFirst().getOrganizationId(), entries.stream().map(ChallengeHistoryEntity::getActorId).toList());
        return entries.stream().map(entry ->
                new ChallengeHistoryResponse(entry.getId(), entry.getContentId(), entry.getVersionNumber(),
                        entry.getOperation(), entry.getActorId(), entry.getActorRole(), names.get(entry.getActorId()),
                        entry.getRestoredFromContentId(), mapper.readValue(entry.getDetail(), Map.class),
                        entry.getOccurredAt())).toList();
    }

    /**
     * H-63: los puntajes de cada pregunta tal como quedaron en la entrada elegida (su snapshot {@code after}), por id
     * de version de la pregunta. Una edicion de puntajes cambia la version en su lugar, asi que solo la entrada dice
     * como estaba entonces.
     *
     * @param organizationId la organizacion del desafio
     * @param challengeId    el desafio
     * @param contentId      la version a la que pertenece la entrada
     * @param entryId        la entrada del historial
     * @return el puntaje de cada pregunta de la entrada
     * @throws ResponseStatusException 404 si la entrada no es de esa version del desafio
     * @throws TheoryException 422 {@code history.snapshot.invalid} si el snapshot no sirve para restaurar
     */
    public Map<Long, BigDecimal> pointsAfter(final UUID organizationId, final UUID challengeId, final UUID contentId,
                                             final long entryId) {
        final ChallengeHistoryEntity entry = history.findById(entryId)
                .filter(found -> organizationId.equals(found.getOrganizationId())
                        && challengeId.equals(found.getChallengeId()) && contentId.equals(found.getContentId()))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,
                        "no existe la entrada del historial de esa version"));
        final JsonNode after = snapshotOf(entry).path("after");
        if (!after.path("items").isArray()) {
            throw snapshotInvalid(null);
        }
        final Map<Long, BigDecimal> points = new LinkedHashMap<>();
        for (final JsonNode item : after.path("items")) {
            points.put(itemVersionIdOf(item), pointsOf(item));
        }
        return points;
    }

    /**
     * El detalle de la entrada como JSON; uno mal formado es un snapshot que no sirve, no un error 500.
     *
     * @param entry la entrada del historial
     * @return la raiz del detalle
     */
    private JsonNode snapshotOf(final ChallengeHistoryEntity entry) {
        try {
            return mapper.readTree(entry.getDetail());
        } catch (final JacksonException ex) {
            throw snapshotInvalid(ex);
        }
    }

    /**
     * El {@code item_version_id} de un item del snapshot: un entero, o el item no sirve.
     *
     * @param item el item del snapshot
     * @return el id de la version de la pregunta
     */
    private static long itemVersionIdOf(final JsonNode item) {
        final JsonNode id = item.path("item_version_id");
        if (!id.isIntegralNumber() || !id.canConvertToLong()) {
            throw snapshotInvalid(null);
        }
        return id.asLong();
    }

    /**
     * El {@code points} de un item del snapshot: un numero (o su texto), o el item no sirve.
     *
     * @param item el item del snapshot
     * @return el puntaje de la pregunta
     */
    private static BigDecimal pointsOf(final JsonNode item) {
        final JsonNode value = item.path("points");
        if (!value.isNumber() && !value.isString()) {
            throw snapshotInvalid(null);
        }
        try {
            return new BigDecimal(value.asString());
        } catch (final NumberFormatException ex) {
            throw snapshotInvalid(ex);
        }
    }

    private static TheoryException snapshotInvalid(final Throwable cause) {
        return new TheoryException(TheoryErrorCode.THEORY_HISTORY_SNAPSHOT_INVALID,
                "history_id: history.snapshot.invalid", Map.of(), cause);
    }

    /**
     * Captura la configuracion y las preguntas exactas para explicar la edicion.
     * @param content version
     * @return resumen con claves del wire
     */
    public static Map<String, ?> snapshot(final ContentEntity content) {
        return Map.of("items", content.getItems().stream().map(ChallengeHistoryService::snapshotItem).toList(),
                "draw_rules", content.getDrawRules().stream().filter(rule -> !rule.isDeleted())
                        .map(rule -> Map.of("rule", rule.getRuleNumber(), "draw_count", rule.getDrawCount(),
                                "distribution_mode", rule.getDistributionMode())).toList(),
                "grade_scale", content.getGradeScale(), "quiz_mode", content.getQuizMode(),
                "presentation_mode", content.getPresentationMode(), "navigation", content.getNavigation(),
                "level_kind", content.getLevelKind(), "shuffle_questions", content.isShuffleQuestions());
    }

    /**
     * Una pregunta del resumen. Lleva la regla de sorteo a la que pertenece, o {@code null} si es fija; por eso no
     * es un {@code Map.of}, que no admite valores nulos.
     *
     * @param item la pregunta del contenido
     * @return sus campos con las claves del wire
     */
    private static Map<String, Object> snapshotItem(final ContentItemEntity item) {
        final Map<String, Object> entry = new LinkedHashMap<>();
        entry.put("item_version_id", item.getItemVersion().getId());
        entry.put("order", item.getOrder());
        entry.put("points", item.getPoints());
        entry.put("draw_rule", item.getDrawRule() == null ? null : item.getDrawRule().getRuleNumber());
        return entry;
    }
}
