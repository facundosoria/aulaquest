package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.dtos.audience.ChallengeAudienceResponse;
import ar.edu.utn.frc.tup.p4.dtos.audience.ChallengeEligibilityResponse;
import ar.edu.utn.frc.tup.p4.entities.ChallengeAudienceRuleEntity;
import ar.edu.utn.frc.tup.p4.entities.ChallengeOwnerEntity;
import ar.edu.utn.frc.tup.p4.entities.ContentEntity;
import ar.edu.utn.frc.tup.p4.exceptions.TheoryErrorCode;
import ar.edu.utn.frc.tup.p4.exceptions.TheoryException;
import ar.edu.utn.frc.tup.p4.models.AudienceMode;
import ar.edu.utn.frc.tup.p4.models.AudienceRuleKind;
import ar.edu.utn.frc.tup.p4.models.CohortGroup;
import ar.edu.utn.frc.tup.p4.models.CohortRoster;
import ar.edu.utn.frc.tup.p4.repositories.ChallengeAudienceRuleRepository;
import ar.edu.utn.frc.tup.p4.repositories.ChallengeOwnerRepository;
import ar.edu.utn.frc.tup.p4.repositories.ContentRepository;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Etapa 1 de la audiencia: a quien se restringe un desafio, y su lectura y edicion.
 *
 * <p>La cohorte es la del cuestionario vigente: los grupos y alumnos que se piden se validan contra el roster de
 * Cursos. Si Cursos no responde, el error sale 503 y nunca se toma como un "si". La decision de si un alumno puede
 * abrir el desafio la toma {@link StudentAudienceGate}.</p>
 *
 * <p>Cambiar la audiencia no toca los intentos ya abiertos: la regla se aplica solo al abrir un intento nuevo. Un
 * desafio dado de baja ({@code deactivatedAt}) no se puede modificar; no se chequea ningun otro estado.</p>
 */
@Service
@RequiredArgsConstructor
public class ChallengeAudienceService {

    /** Mensaje del rechazo cuando el desafio no tiene curso o Cursos no tiene la cohorte. */
    private static final String NO_COHORT_MESSAGE = "el desafio no tiene una cohorte activa en Cursos: "
            + "sin cohorte no se puede restringir la audiencia";

    /** Mensaje del rechazo de un grupo que no es de la cohorte del desafio. */
    private static final String GROUP_MESSAGE = "groups: audience.group.not_in_cohort";

    /** Mensaje del rechazo de un alumno que no esta inscripto como alumno en la cohorte del desafio. */
    private static final String STUDENT_MESSAGE = "students: audience.student.not_in_cohort";

    /** Clave del rechazo de una audiencia restringida sin grupos ni alumnos; el front la traduce. */
    private static final String EMPTY_RESTRICTION_MESSAGE = "audience.restriction.empty";

    /** Las reglas de cada desafio. */
    private final ChallengeAudienceRuleRepository rules;

    /** El desafio: su baja y la auditoria de su audiencia. */
    private final ChallengeOwnerRepository owners;

    /** El cuestionario vigente, de donde sale la cohorte del desafio. */
    private final ContentRepository contents;

    /** Quien puede leer o editar el cuestionario. */
    private final ContentAccessGuard access;

    /** Cursos: el roster de la cohorte. */
    private final G02Port courses;

    /** Decide si un alumno puede abrir el desafio. */
    private final StudentAudienceGate gate;

    /** Reloj de la aplicacion para fechar los cambios. */
    private final Clock clock;

    /** Relee la fila bloqueada: la baja pudo confirmarse mientras se consultaba a Cursos. */
    private final EntityManager entityManager;

    /**
     * La audiencia del desafio, para quien puede leer el cuestionario.
     *
     * @param userId      quien consulta
     * @param challengeId el desafio
     * @return la audiencia y su auditoria
     */
    @Transactional(readOnly = true)
    public ChallengeAudienceResponse read(final String userId, final UUID challengeId) {
        final ContentEntity content = latestContent(challengeId);
        access.requireReader(content, userId);
        return viewOf(content, challengeId);
    }

    /**
     * Reemplaza la audiencia completa. {@link AudienceMode#ALL} la deja para todos; {@link AudienceMode#RESTRICTED}
     * exige al menos un grupo o alumno. Sin modo (compatibilidad), dos listas vacias la dejan para todos.
     *
     * <p>Los grupos y alumnos se validan contra Cursos antes de tomar el bloqueo del desafio; el bloqueo se toma solo
     * para escribir las reglas. La apertura de intentos lo toma compartido, asi que un cambio y una apertura no se
     * cruzan, y una consulta lenta a Cursos no frena las aperturas.</p>
     *
     * @param userId      el profesor que edita (escritor del cuestionario)
     * @param challengeId el desafio
     * @param mode        la forma pedida; null = inferida de las listas
     * @param groupIds    los grupos de la audiencia
     * @param studentIds  los alumnos sueltos de la audiencia
     * @return la audiencia resultante
     * @throws TheoryException 409 si no hay cohorte; 422 si un grupo o alumno no es de la cohorte, o si la audiencia
     *                         es restringida sin ningun grupo ni alumno
     */
    @Transactional
    public ChallengeAudienceResponse replace(final String userId, final UUID challengeId, final AudienceMode mode,
                                             final List<UUID> groupIds, final List<UUID> studentIds) {
        final ChallengeOwnerEntity unlocked = owners.findById(challengeId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "el desafio no existe"));
        requireNotDeactivated(unlocked);
        final ContentEntity content = latestContent(challengeId);
        access.requireWriter(content, userId);
        // "Para todos" no lleva reglas: lo que viniera en las listas no se guarda.
        final Set<RuleKey> wanted = mode == AudienceMode.ALL
                ? Set.of()
                : wantedRules(groupIds, studentIds);
        if (mode == AudienceMode.RESTRICTED && wanted.isEmpty()) {
            throw new TheoryException(TheoryErrorCode.THEORY_AUDIENCE_EMPTY_RESTRICTION, EMPTY_RESTRICTION_MESSAGE);
        }
        if (!wanted.isEmpty()) {
            requireInCohort(content, wanted);
        }
        // El bloqueo se toma recien aca, solo para escribir: la llamada a Cursos de arriba no lo retiene. Se
        // revalida la baja porque pudo llegar mientras se consultaba a Cursos.
        final ChallengeOwnerEntity owner = owners.findLockedByChallengeId(challengeId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "el desafio no existe"));
        entityManager.refresh(owner);
        requireNotDeactivated(owner);
        final Instant now = clock.instant();
        final List<ChallengeAudienceRuleEntity> active = rules.findByChallengeIdAndDeletedAtIsNull(challengeId);
        final Set<RuleKey> current = active.stream().map(ChallengeAudienceService::keyOf).collect(Collectors.toSet());
        final List<ChallengeAudienceRuleEntity> removed = active.stream()
                .filter(rule -> !wanted.contains(keyOf(rule)))
                .toList();
        removed.forEach(rule -> rule.markDeleted(now));
        final List<ChallengeAudienceRuleEntity> added = wanted.stream()
                .filter(key -> !current.contains(key))
                .map(key -> new ChallengeAudienceRuleEntity(challengeId, key.kind(), key.ref(), userId, now))
                .toList();
        rules.saveAll(added);
        if (!removed.isEmpty() || !added.isEmpty()) {
            owner.setAudienceUpdatedBy(userId);
            owner.setAudienceUpdatedAt(now);
        }
        return viewOf(content, challengeId);
    }

    /**
     * Si el alumno puede abrir el desafio, para el endpoint de elegibilidad del alumno. Responde lo mismo que el
     * arranque del intento: la audiencia y la vista previa del profesor pasan por la misma decision.
     *
     * @param studentId   el alumno del token
     * @param challengeId el desafio
     * @return elegible, o fuera de la audiencia con su motivo
     * (sin transaccion propia: consulta a Cursos por HTTP)
     */
    public ChallengeEligibilityResponse eligibility(final String studentId, final UUID challengeId) {
        latestContent(challengeId);
        return gate.mayStart(challengeId, studentId)
                ? ChallengeEligibilityResponse.allowed()
                : ChallengeEligibilityResponse.notInAudience();
    }

    /**
     * La elegibilidad del alumno en varios desafios, con una lectura local por tipo de dato (cuestionarios, reglas) y
     * una sola lectura de Cursos por cohorte. Un desafio sin cuestionario, o de otra organizacion, responde
     * {@link ChallengeEligibilityResponse#unknown()}: no se revela si existe. Un error de Cursos no se traga: sale para
     * todo el pedido, nunca como un "si".
     * (sin transaccion propia: consulta a Cursos por HTTP)
     *
     * @param organization la organizacion de quien consulta
     * @param studentId    el alumno del token
     * @param challengeIds los desafios, sin repetidos y en el orden pedido
     * @return una respuesta por desafio, en el orden de la entrada
     */
    public Map<UUID, ChallengeEligibilityResponse> eligibilityBatch(final UUID organization, final String studentId,
                                                                    final List<UUID> challengeIds) {
        final Map<UUID, ChallengeEligibilityResponse> answers = new LinkedHashMap<>();
        if (challengeIds.isEmpty()) {
            return answers;
        }
        final Map<UUID, ContentEntity> latest = latestContentsOf(challengeIds);
        final Map<UUID, List<ChallengeAudienceRuleEntity>> rulesById = rules
                .findByChallengeIdInAndDeletedAtIsNull(challengeIds).stream()
                .collect(Collectors.groupingBy(ChallengeAudienceRuleEntity::getChallengeId));
        final Map<CohortKey, Optional<CohortRoster>> rosters = new HashMap<>();
        final StudentAudienceGate.Rosters rosterOf = (organizationId, cohortId) -> rosters.computeIfAbsent(
                new CohortKey(organizationId, cohortId), key -> courses.rosterOf(key.organizationId(), key.cohortId()));
        for (final UUID challengeId : challengeIds) {
            final ContentEntity content = latest.get(challengeId);
            if (content == null || !organization.equals(content.getOrganizationId())) {
                answers.put(challengeId, ChallengeEligibilityResponse.unknown());
                continue;
            }
            final boolean mayStart = gate.mayStart(content, rulesById.getOrDefault(challengeId, List.of()),
                    studentId, rosterOf);
            answers.put(challengeId, mayStart
                    ? ChallengeEligibilityResponse.allowed()
                    : ChallengeEligibilityResponse.notInAudience());
        }
        return answers;
    }

    /**
     * El cuestionario vigente de cada desafio pedido, en una sola consulta. Si un desafio tiene varios, gana el ultimo
     * compuesto, igual que {@link ContentRepository#findFirstByChallengeIdOrderByCreatedAtDesc}.
     *
     * @param challengeIds los desafios del lote
     * @return el cuestionario vigente por desafio; los desafios sin cuestionario no aparecen
     */
    private Map<UUID, ContentEntity> latestContentsOf(final List<UUID> challengeIds) {
        return contents.findByChallengeIdIn(challengeIds).stream()
                .collect(Collectors.toMap(ContentEntity::getChallengeId, Function.identity(),
                        (left, right) -> newer(left, right)));
    }

    private static ContentEntity newer(final ContentEntity left, final ContentEntity right) {
        return Comparator.comparing(ContentEntity::getCreatedAt, Comparator.nullsFirst(Comparator.<Instant>naturalOrder()))
                .compare(left, right) >= 0 ? left : right;
    }

    private ChallengeAudienceResponse viewOf(final ContentEntity content, final UUID challengeId) {
        final List<ChallengeAudienceRuleEntity> active = rules.findByChallengeIdAndDeletedAtIsNull(challengeId);
        final Optional<ChallengeOwnerEntity> owner = owners.findById(challengeId);
        final String updatedBy = owner.map(ChallengeOwnerEntity::getAudienceUpdatedBy).orElse(null);
        final Instant updatedAt = owner.map(ChallengeOwnerEntity::getAudienceUpdatedAt).orElse(null);
        if (active.isEmpty()) {
            return new ChallengeAudienceResponse(AudienceMode.ALL, List.of(), List.of(), updatedBy, updatedAt, null);
        }
        final Optional<CohortRoster> roster = content.getCourseCohortId() == null
                ? Optional.empty()
                : courses.rosterOf(content.getOrganizationId(), content.getCourseCohortId());
        final List<ChallengeAudienceResponse.Group> groups = new ArrayList<>();
        final List<ChallengeAudienceResponse.Student> students = new ArrayList<>();
        for (final ChallengeAudienceRuleEntity rule : active) {
            if (rule.getRuleKind() == AudienceRuleKind.GROUP) {
                groups.add(new ChallengeAudienceResponse.Group(rule.getRefId(), nameOf(roster, rule.getRefId())));
            } else {
                students.add(new ChallengeAudienceResponse.Student(rule.getRefId()));
            }
        }
        // Un roster vacio no es Cursos caido (eso ya cortó con 503): el arranque decide igual, y sin roster
        // solo entran los alumnos sueltos. Nulo queda para el modo ALL.
        final List<UUID> admitted = AudienceAdmission.admitted(roster, groups, students);
        return new ChallengeAudienceResponse(AudienceMode.RESTRICTED, groups, students, updatedBy, updatedAt,
                admitted);
    }

    private static String nameOf(final Optional<CohortRoster> roster, final UUID groupId) {
        return roster.flatMap(found -> found.groups().stream()
                        .filter(group -> groupId.equals(group.id()))
                        .map(CohortGroup::name)
                        .findFirst())
                .orElse(null);
    }

    private static Set<RuleKey> wantedRules(final List<UUID> groupIds, final List<UUID> studentIds) {
        final Set<RuleKey> wanted = new LinkedHashSet<>();
        if (groupIds != null) {
            groupIds.stream().filter(Objects::nonNull)
                    .forEach(id -> wanted.add(new RuleKey(AudienceRuleKind.GROUP, id)));
        }
        if (studentIds != null) {
            studentIds.stream().filter(Objects::nonNull)
                    .forEach(id -> wanted.add(new RuleKey(AudienceRuleKind.STUDENT, id)));
        }
        return wanted;
    }

    private void requireInCohort(final ContentEntity content, final Set<RuleKey> wanted) {
        final UUID cohortId = content.getCourseCohortId();
        if (cohortId == null) {
            throw new TheoryException(TheoryErrorCode.THEORY_AUDIENCE_NO_COHORT, NO_COHORT_MESSAGE);
        }
        final CohortRoster roster = courses.rosterOf(content.getOrganizationId(), cohortId)
                .orElseThrow(() -> new TheoryException(TheoryErrorCode.THEORY_AUDIENCE_NO_COHORT, NO_COHORT_MESSAGE));
        for (final RuleKey key : wanted) {
            if (key.kind() == AudienceRuleKind.GROUP && roster.groups().stream()
                    .noneMatch(group -> key.ref().equals(group.id()))) {
                throw new TheoryException(TheoryErrorCode.THEORY_AUDIENCE_GROUP_NOT_IN_COHORT, GROUP_MESSAGE);
            }
            if (key.kind() == AudienceRuleKind.STUDENT && !roster.hasStudent(key.ref())) {
                throw new TheoryException(TheoryErrorCode.THEORY_AUDIENCE_STUDENT_NOT_IN_COHORT, STUDENT_MESSAGE);
            }
        }
    }

    private static void requireNotDeactivated(final ChallengeOwnerEntity owner) {
        if (owner.getDeactivatedAt() != null) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "el desafio esta dado de baja");
        }
    }

    private ContentEntity latestContent(final UUID challengeId) {
        return contents.findFirstByChallengeIdOrderByCreatedAtDesc(challengeId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "el desafio no tiene cuestionario"));
    }

    private static RuleKey keyOf(final ChallengeAudienceRuleEntity rule) {
        return new RuleKey(rule.getRuleKind(), rule.getRefId());
    }

    /**
     * Una regla de la audiencia, para comparar la pedida con la guardada.
     *
     * @param kind grupo o alumno
     * @param ref  el id del grupo o del alumno
     */
    private record RuleKey(AudienceRuleKind kind, UUID ref) {
    }

    /**
     * Una cohorte consultada en un lote, para pedir su roster a Cursos una sola vez.
     *
     * @param organizationId la organizacion del cuestionario
     * @param cohortId       la cohorte del cuestionario
     */
    private record CohortKey(UUID organizationId, UUID cohortId) {
    }
}
