package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.clients.accounting.LostLivesClient;
import com.utn.tpi.roadmap.clients.accounting.LostLivesUnavailableException;
import com.utn.tpi.roadmap.clients.backoffice.ParLevel;
import com.utn.tpi.roadmap.clients.backoffice.ParUnavailableException;
import com.utn.tpi.roadmap.clients.motor.MotorGradesUnavailableException;
import com.utn.tpi.roadmap.clients.users.UserProfile;
import com.utn.tpi.roadmap.clients.users.UserProfilesClient;
import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.dtos.GraphDtos.GroupOption;
import com.utn.tpi.roadmap.dtos.LevelDtos.StudentLevel;
import com.utn.tpi.roadmap.dtos.RankingDtos.CutoffScore;
import com.utn.tpi.roadmap.dtos.RankingDtos.RankingRow;
import com.utn.tpi.roadmap.dtos.RankingDtos.RowProfile;
import com.utn.tpi.roadmap.dtos.RankingDtos.RowStats;
import com.utn.tpi.roadmap.dtos.RankingDtos.StaffCutoffs;
import com.utn.tpi.roadmap.dtos.RankingDtos.StaffRankingView;
import com.utn.tpi.roadmap.dtos.RankingDtos.StudentCutoff;
import com.utn.tpi.roadmap.dtos.RankingDtos.StudentCutoffs;
import com.utn.tpi.roadmap.dtos.RankingDtos.StudentRankingView;
import com.utn.tpi.roadmap.dtos.RankingSettings;
import com.utn.tpi.roadmap.models.RankingVisibility;
import com.utn.tpi.roadmap.entities.StudentCourseEntity;
import com.utn.tpi.roadmap.models.NodeType;
import com.utn.tpi.roadmap.models.RankingDataStatus;
import com.utn.tpi.roadmap.models.RankingEntry;
import com.utn.tpi.roadmap.models.RankingEntry.Standing;
import com.utn.tpi.roadmap.models.RankingEntry.Tiebreak;
import com.utn.tpi.roadmap.models.RankingOrder;
import com.utn.tpi.roadmap.models.RankingTiebreakCriterion;
import com.utn.tpi.roadmap.models.RankingZone;
import com.utn.tpi.roadmap.repositories.BadgeAwardRepository;
import com.utn.tpi.roadmap.repositories.CompletedNodeRepository;
import com.utn.tpi.roadmap.repositories.CourseRankingSettingsRepository;
import com.utn.tpi.roadmap.repositories.NodeRepository;
import com.utn.tpi.roadmap.repositories.RoadmapRepository;
import com.utn.tpi.roadmap.repositories.StudentCourseRepository;
import com.utn.tpi.roadmap.repositories.XpMovementRepository;
import com.utn.tpi.roadmap.services.RankingMotorScores.ChallengeScope;
import com.utn.tpi.roadmap.services.XpScopeService.CohortXp;
import com.utn.tpi.roadmap.services.dashboard.CourseComparisonService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.TransactionException;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Ranking de una cohorte (HU-24, HU-25) por el XP del ámbito (T-17.3), con
 * puesto, percentil y zona ({@link RankingRules}). El servidor aplica la visibilidad
 * configurada para el alumno (RF-RNK-03). Lee la red antes que la base ({@link RankingSnapshot})
 * y respalda la vista del profesor por ámbito y comisión (T-45.7, T-45.8).
 */
@Slf4j
@Service
@RequiredArgsConstructor
@SuppressWarnings({"PMD.GodClass", "PMD.CommentSize"})
public class RankingService {

    /** Valor de vidas perdidas con el que el criterio no desempata (T-25.2). */
    private static final int LOST_LIVES_NEUTRAL = 0;

    /** Código de error cuando el ranking no está disponible. */
    private static final String UNAVAILABLE_CODE = "ranking.unavailable";

    /** Filas que se muestran en cada extremo del ranking del alumno. */
    private static final int PODIUM_SIZE = 3;

    /** Filas de la vista previa del profesor. */
    private static final int PREVIEW_PAGE_SIZE = 5;

    /** Seudónimo estable por puesto de una fila anónima. */
    private static final String PSEUDONYM_FORMAT = "Estudiante #%02d";

    /** Porcentaje completo: también el de una cohorte sin desafíos obligatorios. */
    private static final int FULL_PCT = 100;

    /** Primer percentil mostrado fuera de la zona de riesgo. */
    private static final int FIRST_PERCENTILE_ABOVE_P10 = 11;

    /** Tipos de nodo que cuentan como desafío obligatorio (RF-RNK-05). */
    private static final List<NodeType> CHALLENGE_TYPES =
            List.of(NodeType.THEORETICAL_CHALLENGE, NodeType.PRACTICAL_CHALLENGE, NodeType.EXAM);

    /** Matrículas de alumnos en cohortes. */
    private final StudentCourseRepository studentCourses;

    /** Matrícula activa con fallback pull contra Courses (HU-48, T9). */
    private final EnrollmentResolver enrollmentResolver;

    /** Insignias otorgadas, 1° criterio de desempate (T-25.1). */
    private final BadgeAwardRepository badgeAwards;

    /** Vidas perdidas históricas de Accounting, 2° criterio de desempate (T-25.2). */
    private final LostLivesClient lostLives;

    /** Ejercicios superados, 3° criterio de desempate (T-25.3). */
    private final CompletedNodeRepository completedNodes;

    /** Desafíos obligatorios de la cohorte. */
    private final NodeRepository nodes;

    /** Parámetros efectivos de la cohorte, con fallback global. */
    private final EffectiveCourseParameterService parameters;

    /** Perfiles de Users para la vista del profesor (T-24.3). */
    private final UserProfilesClient profiles;

    /** Transacción de solo lectura para las consultas de una vista. */
    private final RankingSnapshot snapshot;

    /** XP de la cohorte en el ámbito: curso o roadmap propio (T-17.3). */
    private final XpScopeService xpScopes;

    /** Caché de respaldo en memoria ante caídas de la base de datos (T-45.7). */
    private final RankingFallbackCache fallbackCache;

    /** Filtro del ranking por comisión (T-45.8). */
    private final RankingGroupFilter groupFilter;

    /** Roadmaps vigentes para resolver el criterio de orden del ranking (T-45.11). */
    private final RoadmapRepository roadmaps;

    /** Movimientos de XP para calcular el promedio de mejores notas (T-45.11). */
    private final XpMovementRepository movements;

    /** Anonymous dashboard comparison computed from the same ranking snapshot. */
    private final CourseComparisonService comparisons;

    /** Vista completa reciente del profesor, compartida por las páginas de un ranking. */
    private final RankingPageCache pageCache;

    /** Baile y apariencia públicos de los primeros puestos. */
    private final RankingCelebrations celebrations;
    /** Visibilidad guardada por cohorte. */
    private final CourseRankingSettingsRepository courseRankingSettings;

    /** Nota del Motor para el ranking por notas, si está activada. */
    private final RankingMotorScores motorScores;

    /**
     * Arma la vista del alumno con los ajustes vigentes de la cohorte.
     * @param scope ámbito del ranking
     * @param studentId alumno que consulta
     * @param groupId comisión seleccionada, si corresponde
     * @param page ventana solicitada para la vista completa
     * @return ranking proyectado según la visibilidad autorizada
     */
    public StudentRankingView configuredStudentView(XpScope scope, UUID studentId, UUID groupId,
                                                     RankingPageRequest page) {
        verifyEnrollment(scope.courseCohortId(), studentId);
        try {
            RankingVisibility visibility = visibilityOf(scope.courseCohortId());
            RankingGroupFilter.FilterResult groups = groupFilter.forStudent(scope.courseCohortId(), studentId,
                    groupId);
            return configuredView(scope, studentId, groups, visibility, null, page, null);
        } catch (DataAccessException | TransactionException ex) {
            // A cached FULL response cannot be served without verifying the current visibility.
            log.warn("Falla al armar el ranking de alumno (ranking.unavailable): {}", ex.getMessage());
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, ex, UNAVAILABLE_CODE);
        }
    }

    /**
     * Ajustes efectivos de la cohorte: la visibilidad guardada (compacta si nunca se configuró) y el
     * orden del ranking, que es el del roadmap principal y el mismo que ve el profesor (T-45.11).
     * @param courseCohortId cohorte consultada
     * @return ajustes que aplican hoy a la vista del alumno
     */
    public RankingSettings settingsOf(UUID courseCohortId) {
        return new RankingSettings(visibilityOf(courseCohortId),
                resolveRankingConfig(XpScope.ofCourse(courseCohortId)).order(),
                courseRankingSettings.findHiddenFields(courseCohortId, RankingVisibility.COMPACT),
                courseRankingSettings.findHiddenFields(courseCohortId, RankingVisibility.FULL), rulesOf(courseCohortId));
    }

    /**
     * Campos ocultos para la vista actual del alumno.
     * @param courseCohortId cohorte consultada
     * @param visibility vista configurada
     * @return campos ocultos para los compañeros
     */
    public Set<RankingSettings.RankingField> hiddenFieldsOf(UUID courseCohortId,
                                                                      RankingVisibility visibility) {
        return courseRankingSettings.findHiddenFields(courseCohortId, visibility);
    }

    private RankingVisibility visibilityOf(UUID courseCohortId) {
        return courseRankingSettings.findVisibility(courseCohortId).orElse(RankingSettings.DEFAULT.visibility());
    }

    /**
     * Simula la vista del alumno para un profesor autorizado.
     * @param courseId cohorte consultada
     * @param studentId alumno de la vista previa
     * @param settings ajustes propuestos
     * @return vista con datos reales y ajustes propuestos
     */
    public StudentRankingView preview(UUID courseId, UUID studentId, RankingSettings settings) {
        verifyEnrollment(courseId, studentId);
        try {
            var groups = new RankingGroupFilter.FilterResult(Optional.empty(), List.of());
            return configuredView(XpScope.ofCourse(courseId), studentId, groups, settings.visibility(),
                    settings.order(), RankingPageRequest.of(0, PREVIEW_PAGE_SIZE, null, null, null), settings.rules());
        } catch (DataAccessException | TransactionException ex) {
            log.warn("Falla al armar la vista previa de ranking (ranking.unavailable): {}", ex.getMessage());
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, ex, UNAVAILABLE_CODE);
        }
    }

    private StudentRankingView configuredView(XpScope scope, UUID studentId, RankingGroupFilter.FilterResult groups,
                                              RankingVisibility visibility, RankingOrder previewOrder,
                                              RankingPageRequest page, RankingSettings.Rules draftRules) {
        Prepared prepared = prepared(scope, previewOrder);
        Remote remote = remoteDataOf(scope, prepared);
        StudentRankingView full = snapshot.read(() -> studentViewOf(scope, configOf(scope, prepared), studentId,
                remote, groups, visibility, draftRules));
        StudentRankingView view = visibility == RankingVisibility.FULL && page != null
                ? RankingPaging.student(full, page) : full;
        List<UUID> visibleIds = Stream.of(List.of(view.me()), view.top3(), view.list())
                .flatMap(List::stream).map(RankingRow::studentId).distinct().toList();
        Map<UUID, UserProfile> known = profiles.profilesOf(visibleIds);
        RankingDataStatus status = visibleIds.stream().allMatch(known::containsKey)
                ? view.dataStatus() : RankingDataStatus.DEGRADED;
        return new StudentRankingView(publicProfile(view.me(), known), publicProfiles(view.top3(), known),
                List.of(), view.cutoffs(), publicProfiles(view.list(), known),
                view.totalEnrolled(), status, view.generatedAt(), view.availableGroups(),
                view.rankingOrder(), view.roadmapId(), view.comparison(), view.paging(), visibility, view.rules());
    }

    private static List<RankingRow> publicProfiles(List<RankingRow> rows, Map<UUID, UserProfile> known) {
        return rows.stream().map(row -> publicProfile(row, known)).toList();
    }

    private static RankingRow publicProfile(RankingRow row, Map<UUID, UserProfile> known) {
        UserProfile profile = known.get(row.studentId());
        String pseudonym = profile == null ? String.format(PSEUDONYM_FORMAT, row.position()) : null;
        RowProfile publicProfile = profile == null ? null
                : new RowProfile(profile.firstNames(), profile.lastNames(), null, profile.avatarUrl());
        return row.withProfile(pseudonym, publicProfile);
    }

    /**
     * Ranking solo con datos propios, sin Accounting ni vidas perdidas, para
     * usar dentro de una transacción con locks (insignias). Ordena siempre
     * por XP, sin el ajuste del roadmap: ZONE_P90 premia el XP (T-45.11).
     * @param courseCohortId cohorte (Courses, courseCohortId)
     * @return filas ordenadas con puesto, percentil y zona
     */
    @Transactional(readOnly = true)
    public List<RankingEntry> localRankingOf(UUID courseCohortId) {
        return rank(xpScopes.cohortXpOf(XpScope.ofCourse(courseCohortId)), Map.of(), null, RankingOrder.XP,
                null, false, RankingSettings.Rules.DEFAULT);
    }

    /**
     * Ajuste de orden y roadmap que lo contiene para un ámbito (T-45.11, D5).
     * @param order criterio de orden (XP o SCORE)
     * @param roadmapId roadmap dueño del ajuste para permitir PATCH desde el front
     */
    private record RankingConfig(RankingOrder order, UUID roadmapId) {
    }

    /**
     * Un roadmap ROADMAP usa su propio ajuste; el ámbito del curso (y todo
     * roadmap COURSE) usa el del principal, así el ranking compartido es uno solo.
     * @param scope ámbito del ranking
     * @return criterio de orden y roadmap que lo guarda
     */
    private RankingConfig resolveRankingConfig(XpScope scope) {
        if (scope.ownRoadmapId() != null) {
            return roadmaps.findById(scope.ownRoadmapId())
                    .map(r -> new RankingConfig(r.getRankingOrder(), r.getId()))
                    .orElseGet(() -> new RankingConfig(RankingOrder.XP, scope.ownRoadmapId()));
        }
        return roadmaps.findByCourseCohortIdAndPrimaryTrue(scope.courseCohortId())
                .map(p -> new RankingConfig(p.getRankingOrder(), p.getId()))
                .orElseGet(() -> new RankingConfig(RankingOrder.XP, null));
    }

    /**
     * Ordena la cohorte o la comisión; sin dato de vidas no desempatan.
     * @param cohort XP y roadmaps del ámbito (T-17.3)
     * @param lost vidas perdidas por alumno; sin entrada = dato desconocido
     * @param studentIdsFilter alumnos a incluir o null para toda la cohorte
     * @param order criterio de orden del ranking (XP o SCORE, T-45.11)
     * @param motorGrades nota del Motor por alumno, o null para usar la nota local
     * @param promotionAware aplica los requisitos de promoción y riesgo
     * @param rules condiciones académicas de la cohorte
     * @return filas ordenadas con puesto, percentil y zona
     */
    private List<RankingEntry> rank(CohortXp cohort, Map<UUID, Integer> lost, Set<UUID> studentIdsFilter,
                                   RankingOrder order, Map<UUID, Double> motorGrades, boolean promotionAware, RankingSettings.Rules rules) {
        UUID courseCohortId = cohort.scope().courseCohortId();
        Map<UUID, Integer> badges = countsByStudent(badgeAwards.countAwardsByStudent(courseCohortId));
        Map<UUID, Integer> completed = cohort.roadmapIds().isEmpty() ? Map.of()
                : countsByStudent(completedNodes.countCompletedByStudent(cohort.roadmapIds()));
        Map<UUID, Double> scores = motorGrades != null ? motorGrades : localScoresOf(cohort);
        Map<UUID, Instant> reachedAt = xpReachedAtOf(cohort.scope());
        List<StudentCourseEntity> enrolled =
                studentCourses.findByCourseCohortIdAndActiveTrueOrderByStudentIdAsc(courseCohortId);
        if (studentIdsFilter != null) {
            enrolled = enrolled.stream()
                    .filter(enrollment -> studentIdsFilter.contains(enrollment.getStudentId()))
                    .toList();
        }
        Set<TieGroup> withoutData = enrolled.stream()
                .filter(enrollment -> !lost.containsKey(enrollment.getStudentId()))
                .map(enrollment -> tieGroupOf(cohort, enrollment, badges, scores, order))
                .collect(Collectors.toSet());
        List<RankingEntry> rows = enrolled.stream()
                .map(enrollment -> toEntry(cohort, enrollment, scores.get(enrollment.getStudentId()), new Tiebreak(
                        badges.getOrDefault(enrollment.getStudentId(), 0),
                        withoutData.contains(tieGroupOf(cohort, enrollment, badges, scores, order))
                                ? LOST_LIVES_NEUTRAL : lost.get(enrollment.getStudentId()),
                        completed.getOrDefault(enrollment.getStudentId(), 0),
                        reachedAt.get(enrollment.getStudentId()))))
                .toList();
        if (!promotionAware) {
            return RankingRules.rank(rows, order);
        }
        List<UUID> roadmapIds = cohort.roadmapIds();
        long mandatoryTotal = roadmapIds.isEmpty() ? 0 : nodes.countMandatoryChallenges(roadmapIds, CHALLENGE_TYPES);
        Map<UUID, Integer> mandatoryDone = roadmapIds.isEmpty() ? Map.of() : countsByStudent(
                completedNodes.countMandatoryCompletedByStudent(roadmapIds, CHALLENGE_TYPES));

        Set<UUID> promotionEligible = enrolled.stream()
                .map(StudentCourseEntity::getStudentId)
                .filter(id -> mandatoryTotal > 0 && lost.get(id) != null && lost.get(id) <= rules.maxLostLives()
                        && percent(mandatoryDone.getOrDefault(id, 0), mandatoryTotal) >= rules.promotionPct())
                .collect(Collectors.toSet());
        return RankingRules.rank(rows, order, promotionEligible).stream()
                .map(row -> adjustRiskStanding(row, mandatoryDone.getOrDefault(row.studentId(), 0),
                        mandatoryTotal, rules.riskPct()))
                .toList();
    }

    /**
     * Promedio de la mejor nota de cada desafío rendido, de los eventos de
     * cierre guardados en Roadmap (T-45.11, T-45.12).
     * @param cohort roadmaps del ámbito
     * @return nota por alumno; sin entrada = sin notas
     */
    private Map<UUID, Double> localScoresOf(CohortXp cohort) {
        return cohort.roadmapIds().isEmpty() ? Map.of()
                : scoresByStudent(movements.findAverageBestScoresByStudent(cohort.roadmapIds()));
    }

    /**
     * Último movimiento que sumó XP en el ámbito, truncado al segundo: el
     * último criterio de desempate (gana quien llegó antes a su XP).
     * @param scope curso o roadmap con XP propio
     * @return momento por alumno; sin entrada si nunca sumó XP
     */
    private Map<UUID, Instant> xpReachedAtOf(XpScope scope) {
        // recorded_at es cuando Roadmap consumió el evento, no el hecho: con el
        // consumer caído o con lag, los atrasados se registran juntos y el
        // desempate sigue el orden de procesamiento (no cronológico entre
        // particiones). Para corregirlo: guardar el timestamp del envelope.
        List<Object[]> rows = scope.isCourse()
                ? movements.lastXpAtByStudentInCourse(scope.courseCohortId())
                : movements.lastXpAtByStudentInRoadmap(scope.ownRoadmapId());
        Map<UUID, Instant> reachedAt = new HashMap<>();
        for (Object[] row : rows) {
            reachedAt.put((UUID) row[0], ((Instant) row[1]).truncatedTo(ChronoUnit.SECONDS));
        }
        return reachedAt;
    }

    private static TieGroup tieGroupOf(CohortXp cohort, StudentCourseEntity enrollment, Map<UUID, Integer> badges,
                                       Map<UUID, Double> scores, RankingOrder order) {
        if (order == RankingOrder.SCORE) {
            return new TieGroup(null, scores.get(enrollment.getStudentId()),
                    badges.getOrDefault(enrollment.getStudentId(), 0));
        }
        return new TieGroup(cohort.xpOf(enrollment), null, badges.getOrDefault(enrollment.getStudentId(), 0));
    }

    /**
     * Valida matrícula activa del alumno. La autorización falla cerrado: ante
     * un error de base se responde 503.
     * @param courseCohortId cohorte consultada
     * @param studentId alumno que consulta
     */
    private void verifyEnrollment(UUID courseCohortId, UUID studentId) {
        try {
            enrollmentResolver.requireEnrolled(courseCohortId, studentId);
        } catch (ApiException notEnrolled) {
            log.info("Rechazo de ranking por falta de matrícula activa: courseCohortId={}, userId={}",
                    courseCohortId, studentId);
            throw notEnrolled;
        } catch (DataAccessException | TransactionException ex) {
            log.warn("Falla al verificar matrícula para ranking (ranking.unavailable): {}", ex.getMessage());
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, ex, UNAVAILABLE_CODE);
        }
    }

    private StudentRankingView studentViewOf(XpScope scope, RankingConfig config, UUID studentId, Remote fetched,
                                             RankingGroupFilter.FilterResult groups,
                                             RankingVisibility visibility, RankingSettings.Rules draftRules) {
        UUID courseCohortId = scope.courseCohortId();
        var rules = draftRules == null ? rulesOf(courseCohortId) : draftRules;
        CohortXp cohort = xpScopes.cohortXpOf(scope);
        Remote remote = consistent(cohort, fetched);
        List<RankingEntry> ranking = rank(cohort, remote.lost(), groups.members().orElse(null),
                config.order(), remote.motorScores(), true, rules);
        int ownIndex = indexOf(ranking, studentId);
        if (ownIndex < 0) {
            throw new ApiException(HttpStatus.FORBIDDEN, "student.not-enrolled", courseCohortId);
        }
        List<RowStats> stats = statsOf(cohort, ranking, remote, config.order());
        var presentation = new StudentViewSettings(visibility, rules);
        return visibleStudentRows(remote, groups.availableGroups(), config, ranking, ownIndex, stats, presentation);
    }

    private record StudentViewSettings(RankingVisibility visibility, RankingSettings.Rules rules) {
    }

    private StudentRankingView visibleStudentRows(Remote remote, List<GroupOption> groups,
                                                  RankingConfig config, List<RankingEntry> ranking, int ownIndex,
                                                  List<RowStats> stats, StudentViewSettings settings) {
        int total = ranking.size();
        boolean compact = settings.visibility() == RankingVisibility.COMPACT;
        int from = compact ? Math.max(0, Math.min(ownIndex - 1, total - PODIUM_SIZE)) : 0;
        int to = compact ? Math.min(total, from + PODIUM_SIZE) : total;
        Map<UUID, RankingCelebrations.Celebration> podium = compact
                ? celebrations.ofStage(ranking.subList(from, to)) : celebrations.of(ranking);
        List<RankingRow> visible = new ArrayList<>(to - from);
        for (int i = from; i < to; i++) {
            RankingEntry entry = ranking.get(i);
            visible.add(celebrate(identified(entry, stats.get(i), i + 1), podium.get(entry.studentId())));
        }
        long p90Count = ranking.stream().filter(row -> row.zone() == RankingZone.P90).count();
        StudentCutoffs cutoffs = RankingRules.activeCutoffs(total)
                ? new StudentCutoffs(p90Count == 0 ? null : cutoff(ranking.get((int) p90Count - 1), config.order()),
                        ranking.stream().filter(row -> row.zone() == RankingZone.P10).findFirst()
                                .map(row -> cutoff(row, config.order())).orElse(null)) : null;
        RankingDataStatus status = remote.degraded() ? RankingDataStatus.DEGRADED : RankingDataStatus.FRESH;
        return new StudentRankingView(visible.get(ownIndex - from),
                List.copyOf(visible.subList(0, Math.min(PODIUM_SIZE, visible.size()))), List.of(), cutoffs,
                visible, total, status, fallbackCache.now(), groups, config.order(), config.roadmapId(),
                comparisons.compare(ranking, ranking.get(ownIndex).percentile()), null,
                settings.visibility(), settings.rules());
    }

    private static RankingEntry adjustRiskStanding(RankingEntry row, int passed, long total, int threshold) {
        boolean meetsRisk = threshold > 0 && (total == 0 || percent(passed, total) < threshold);
        if (row.zone() != RankingZone.P10 || meetsRisk) {
            return row;
        }
        return row.withStanding(new Standing(row.position(), Math.max(FIRST_PERCENTILE_ABOVE_P10, row.percentile()), RankingZone.NONE));
    }

    private static StudentCutoff cutoff(RankingEntry entry, RankingOrder order) {
        boolean score = order == RankingOrder.SCORE;
        return new StudentCutoff(entry.position(), entry.zone(), score ? null : entry.totalXp(),
                new CutoffScore(score ? entry.avgScore() : null));
    }

    /**
     * Vista del profesor dueño o ADMIN (RF-RNK-10), toda identificada. Los
     * perfiles de Users se leen por red después de cerrar la transacción de
     * la base, para no retener una conexión mientras se espera.
     * Si el armado falla, recupera la vista en caché con estado STALE.
     * @param courseCohortId cohorte consultada
     * @return ranking identificado
     */
    public StaffRankingView staffView(UUID courseCohortId) {
        return staffViewIn(XpScope.ofCourse(courseCohortId), null);
    }

    /**
     * Vista del profesor dueño o ADMIN del curso filtrada por comisión (T-45.8).
     * @param courseCohortId cohorte consultada
     * @param groupId comisión consultada o null para el curso completo
     * @return ranking identificado
     */
    public StaffRankingView staffView(UUID courseCohortId, UUID groupId) {
        return staffViewIn(XpScope.ofCourse(courseCohortId), groupId);
    }

    /**
     * Vista del profesor dueño o ADMIN en un ámbito (T-17.3), sin filtro de comisión.
     * @param scope ámbito del XP
     * @return ranking identificado
     */
    public StaffRankingView staffViewIn(XpScope scope) {
        return staffViewIn(scope, null);
    }

    /**
     * Vista del profesor dueño o ADMIN en un ámbito (T-17.3) filtrada por
     * comisión (T-45.8). Si el armado falla, recupera la vista del mismo ámbito
     * y comisión en caché con estado STALE (T-45.7).
     * @param scope ámbito del XP
     * @param groupId comisión consultada o null para todo el ámbito
     * @return ranking identificado
     */
    public StaffRankingView staffViewIn(XpScope scope, UUID groupId) {
        return staffViewIn(scope, groupId, null);
    }

    /**
     * Vista del profesor con la ventana pedida de {@code rows}. Se arma y se cachea
     * la vista completa y después se recorta, así que posición, percentil, zona,
     * cortes y comparación son los de toda la cohorte o comisión, no los de la página.
     * @param scope ámbito del XP
     * @param groupId comisión consultada o null para todo el ámbito
     * @param page ventana pedida, o null para todas las filas
     * @return ranking identificado, completo o de la página
     */
    public StaffRankingView staffViewIn(XpScope scope, UUID groupId, RankingPageRequest page) {
        if (page == null) {
            return completeStaffView(scope, groupId);
        }
        return RankingPaging.staff(pagedBaseView(scope, groupId), page);
    }

    /**
     * Vista completa de la que se recorta una página: la de {@link RankingPageCache}
     * si es reciente, o la recién armada. Los pedidos sin paginar no pasan por acá.
     * @param scope ámbito del XP
     * @param groupId comisión consultada o null para todo el ámbito
     * @return vista completa de la cohorte o comisión
     */
    private StaffRankingView pagedBaseView(XpScope scope, UUID groupId) {
        return pageCache.get(scope, groupId).orElseGet(() -> {
            StaffRankingView view = completeStaffView(scope, groupId);
            pageCache.put(scope, groupId, view);
            return view;
        });
    }

    private StaffRankingView completeStaffView(XpScope scope, UUID groupId) {
        RankingGroupFilter.FilterResult filterResult = groupFilter.forStaff(scope.courseCohortId(), groupId);
        Set<UUID> groupMembers = filterResult.members().orElse(null);
        List<GroupOption> availableGroups = filterResult.availableGroups();
        try {
            Prepared prepared = prepared(scope);
            Remote remote = remoteDataOf(scope, prepared);
            StaffRankingView completeView = withProfiles(snapshot.read(() -> staffViewOf(scope,
                    configOf(scope, prepared), remote, groupMembers, availableGroups)));
            fallbackCache.putStaff(scope, groupId, completeView);
            return completeView;
        } catch (DataAccessException | TransactionException ex) {
            return fallbackCache.getStaff(scope, groupId)
                    .map(cached -> {
                        log.warn("Falla al armar el ranking de staff, sirviendo STALE: {}", ex.getMessage());
                        return cached.withStatus(RankingDataStatus.STALE);
                    })
                    .orElseThrow(() -> {
                        log.warn("Falla al armar el ranking sin respaldo en caché (ranking.unavailable): {}",
                                ex.getMessage());
                        return new ApiException(HttpStatus.SERVICE_UNAVAILABLE, ex, UNAVAILABLE_CODE);
                    });
        }
    }

    private StaffRankingView staffViewOf(XpScope scope, RankingConfig config, Remote fetched, Set<UUID> groupMembers,
                                         List<GroupOption> availableGroups) {
        var rules = rulesOf(scope.courseCohortId());
        CohortXp cohort = xpScopes.cohortXpOf(scope);
        Remote remote = consistent(cohort, fetched);
        List<RankingEntry> ranking = rank(cohort, remote.lost(), groupMembers, config.order(), remote.motorScores(), true, rules);
        List<RowStats> stats = statsOf(cohort, ranking, remote, config.order());
        int total = ranking.size();
        Map<UUID, RankingCelebrations.Celebration> podium = celebrations.of(ranking);
        List<RankingRow> rows = new ArrayList<>(total);
        for (int i = 0; i < total; i++) {
            RankingEntry entry = ranking.get(i);
            rows.add(celebrate(identified(entry, stats.get(i), i + 1), podium.get(entry.studentId())));
        }
        int p90Position = ranking.stream().filter(row -> row.zone() == RankingZone.P90)
                .mapToInt(RankingEntry::position).max().orElse(0);
        StaffCutoffs cutoffs = RankingRules.activeCutoffs(total)
                ? new StaffCutoffs(p90Position, firstRiskOrdinal(ranking))
                : null;
        RankingDataStatus status = remote.degraded() ? RankingDataStatus.DEGRADED : RankingDataStatus.FRESH;
        return new StaffRankingView(rows, cutoffs, total, status, fallbackCache.now(), availableGroups,
                config.order(), config.roadmapId(), comparisons.compare(ranking, null), null, rules);
    }

    private static int firstRiskOrdinal(List<RankingEntry> ranking) {
        for (int i = 0; i < ranking.size(); i++) {
            if (ranking.get(i).zone() == RankingZone.P10) {
                return i + 1;
            }
        }
        return 0;
    }

    private RankingSettings.Rules rulesOf(UUID course) {
        return Objects.requireNonNullElse(courseRankingSettings.rulesOf(course), RankingSettings.Rules.DEFAULT);
    }

    /**
     * Nivel, datos de desempate y criterio por fila (HU-25, CA4, T-45.11).
     * @param cohort XP de la cohorte y roadmaps obligatorios (T-17.3)
     * @param ranking filas ya ordenadas
     * @param remote vidas perdidas y curva de niveles por red
     * @param order criterio de orden (XP o SCORE)
     * @return un bloque de datos por fila
     */
    private List<RowStats> statsOf(CohortXp cohort, List<RankingEntry> ranking, Remote remote, RankingOrder order) {
        List<RankingTiebreakCriterion> criteria = RankingRules.tiebreakCriteria(ranking, order);
        List<ParLevel> curve = remote.curve();
        Map<UUID, Integer> lost = remote.lost();
        List<UUID> roadmapIds = cohort.roadmapIds();
        long mandatoryTotal = roadmapIds.isEmpty() ? 0 : nodes.countMandatoryChallenges(roadmapIds, CHALLENGE_TYPES);
        Map<UUID, Integer> mandatoryDone = roadmapIds.isEmpty() ? Map.of() : countsByStudent(
                completedNodes.countMandatoryCompletedByStudent(roadmapIds, CHALLENGE_TYPES));
        List<RowStats> stats = new ArrayList<>(ranking.size());
        for (int i = 0; i < ranking.size(); i++) {
            RankingEntry row = ranking.get(i);
            int passed = mandatoryDone.getOrDefault(row.studentId(), 0);
            StudentLevel level = curve.isEmpty() ? null : LevelService.resolve(row.totalXp(), curve);
            stats.add(new RowStats(level == null ? null : level.level(), levelProgressPct(level),
                    row.tiebreak().badges(), lost.get(row.studentId()),
                    row.tiebreak().completedExercises(), percent(passed, mandatoryTotal), passed,
                    Math.toIntExact(mandatoryTotal), criteria.get(i), row.avgScore(), row.tiebreak().xpReachedAt(),
                    row.zone() == RankingZone.P90 ? "candidate" : row.zone() == RankingZone.P10 ? "risk" : "none"));
        }
        return stats;
    }

    /**
     * Lee lo que viene de otros servicios antes de abrir la foto de la base:
     * las vidas perdidas de Accounting, la curva de niveles de Backoffice y,
     * si la vista ordena por notas y la fuente es el Motor, sus notas. Las
     * tres degradan si su servicio no responde. Nunca se toma la falta de dato
     * como cero vidas perdidas, y sin notas del Motor se usa la nota local.
     * @param scope ámbito del ranking
     * @param prepared orden de la vista y alcance de las notas, leídos antes; null con la fuente LOCAL
     * @return datos remotos de la consulta con indicador de degradación
     */
    private Remote remoteDataOf(XpScope scope, Prepared prepared) {
        UUID courseCohortId = scope.courseCohortId();
        boolean degraded = false;
        Map<UUID, Integer> lost;
        try {
            // Vidas perdidas de la cohorte según Accounting (T-25.2), o vacío si no
            // responde: el criterio queda neutro y el ranking se ve igual. Nunca se
            // toma la falta de dato como cero vidas perdidas.
            lost = lostLives.lostLivesOf(courseCohortId);
        } catch (LostLivesUnavailableException unavailable) {
            // El cliente ya avisó la falla, una vez por ventana: acá solo se degrada.
            degraded = true;
            lost = Map.of();
        }

        List<ParLevel> curve;
        try {
            // Curva de niveles, o vacía si Backoffice no responde: el ranking se ve
            // igual y el nivel queda sin informar.
            curve = parameters.levelCurve(courseCohortId);
        } catch (ParUnavailableException unavailable) {
            log.warn("Ranking sin niveles: no se pudo leer la curva PAR-09: {}", unavailable.getMessage());
            degraded = true;
            curve = List.of();
        }

        Map<UUID, Double> motor = null;
        ChallengeScope challenges = prepared == null ? null : prepared.challenges();
        if (challenges != null) {
            try {
                motor = motorScores.scoresOf(scope, challenges);
            } catch (MotorGradesUnavailableException unavailable) {
                // Sigue ordenando por notas, con la nota guardada en Roadmap: el orden
                // puede no ser el del Motor, y DEGRADED lo avisa. El lector ya dejó
                // el aviso en el log, una vez por ventana de su caché.
                degraded = true;
            }
        }

        return new Remote(lost, curve, degraded, motor, challenges);
    }

    /**
     * Con la fuente MOTOR, lo que la vista necesita saber antes de salir a la
     * red, en una sola lectura: su orden y, si ordena por notas, el alcance.
     * Así se decide con el orden que usa la vista y no con otro. Con LOCAL no
     * lee nada y la vista resuelve su orden dentro de la foto, como antes.
     * @param scope ámbito del ranking
     * @return orden de la vista y alcance de las notas; null con la fuente LOCAL
     */
    private Prepared prepared(XpScope scope) {
        return prepared(scope, null);
    }

    private Prepared prepared(XpScope scope, RankingOrder previewOrder) {
        boolean motorEnabled = motorScores.enabled();
        if (!motorEnabled && previewOrder == null) {
            return null;
        }
        return snapshot.read(() -> {
            RankingConfig config = resolveRankingConfig(scope);
            if (previewOrder != null) {
                CourseRankingSettingsService.requireApplicableOrder(scope.courseCohortId(), previewOrder,
                        config.roadmapId() != null);
                config = new RankingConfig(previewOrder, config.roadmapId());
            }
            return new Prepared(config, motorEnabled && config.order() == RankingOrder.SCORE
                    ? motorScores.challengeScopeOf(scope, CHALLENGE_TYPES) : null);
        });
    }

    /**
     * Orden de la vista: el leído antes de salir a la red o, sin lectura previa, el del roadmap.
     * @param scope ámbito del ranking
     * @param prepared lectura previa, o null
     * @return orden de la vista y roadmap que lo guarda
     */
    private RankingConfig configOf(XpScope scope, Prepared prepared) {
        return prepared == null ? resolveRankingConfig(scope) : prepared.config();
    }

    /**
     * Comprueba, dentro de la foto del ranking, que el alcance con el que se
     * pidieron las notas sea el que ve la foto. No se lee en la foto misma
     * porque eso retendría la conexión mientras se espera al Motor. Si un nodo
     * cambió entre las dos lecturas, la nota no corresponde a los desafíos de
     * la fila: se descarta y la vista sale DEGRADED. Usa los roadmaps que la
     * foto ya leyó, así que agrega una sola consulta.
     * @param cohort roadmaps del ámbito según la foto
     * @param remote datos remotos ya leídos
     * @return los mismos datos, o sin la nota del Motor si el alcance cambió
     */
    private Remote consistent(CohortXp cohort, Remote remote) {
        if (remote.motorScores() == null
                || motorScores.challengeScopeOf(cohort.roadmapIds(), CHALLENGE_TYPES).equals(remote.challenges())) {
            return remote;
        }
        log.info("Ranking por notas con la nota local: el alcance de la cohorte {} cambió durante el pedido",
                cohort.scope().courseCohortId());
        return new Remote(remote.lost(), remote.curve(), true, null, remote.challenges());
    }

    private static Integer levelProgressPct(StudentLevel level) {
        if (level == null || level.nextLevelXp() == null || level.nextLevelXp() <= level.currentLevelXp()) {
            return null;
        }
        long earned = Math.max(0L, level.totalXp() - level.currentLevelXp());
        return (int) (earned * FULL_PCT / (level.nextLevelXp() - level.currentLevelXp()));
    }

    private static int percent(int done, long total) {
        return total <= 0 ? FULL_PCT : (int) Math.min(FULL_PCT, done * (long) FULL_PCT / total);
    }

    private static int indexOf(List<RankingEntry> ranking, UUID studentId) {
        for (int i = 0; i < ranking.size(); i++) {
            if (ranking.get(i).studentId().equals(studentId)) {
                return i;
            }
        }
        return -1;
    }

    /**
     * Pasa filas {@code [estudiante, cantidad]} a un mapa. El estudiante llega
     * como UUID (JPQL) o como texto (SQL nativo, portable entre H2 y PostgreSQL).
     * @param rows filas de una consulta agrupada por estudiante
     * @return cantidad por estudiante
     */
    private static Map<UUID, Integer> countsByStudent(List<Object[]> rows) {
        Map<UUID, Integer> counts = new HashMap<>();
        for (Object[] row : rows) {
            UUID student = row[0] instanceof UUID id ? id : UUID.fromString(String.valueOf(row[0]));
            counts.put(student, ((Number) row[1]).intValue());
        }
        return counts;
    }

    /**
     * Pasa filas {@code [estudiante, promedio]} a un mapa. El estudiante llega
     * como UUID (JPQL) o como texto (SQL nativo, portable entre H2 y PostgreSQL).
     * @param rows filas de una consulta agrupada por estudiante
     * @return promedio de mejores notas por estudiante
     */
    private static Map<UUID, Double> scoresByStudent(List<Object[]> rows) {
        Map<UUID, Double> scores = new HashMap<>();
        for (Object[] row : rows) {
            UUID student = row[0] instanceof UUID id ? id : UUID.fromString(String.valueOf(row[0]));
            scores.put(student, ((Number) row[1]).doubleValue());
        }
        return scores;
    }

    private static RankingEntry toEntry(CohortXp cohort, StudentCourseEntity enrollment,
                                        Double avgScore, Tiebreak tiebreak) {
        return new RankingEntry(enrollment.getStudentId(), cohort.xpOf(enrollment), avgScore,
                tiebreak, Standing.UNRANKED);
    }

    /**
     * Suma a cada fila su perfil de Users (T-24.3), o el seudónimo si Users no
     * lo tiene, no respondió o se agotó el tope de tiempo. Va fuera de la
     * transacción: es una llamada de red por alumno que no está en caché.
     * Si a alguna fila le falta el perfil, la vista queda DEGRADED.
     * @param view ranking identificado, ya leído de la base
     * @return el mismo ranking, con perfil o seudónimo en cada fila
     */
    private StaffRankingView withProfiles(StaffRankingView view) {
        Map<UUID, UserProfile> known =
                profiles.profilesOf(view.rows().stream().map(RankingRow::studentId).toList());
        List<RankingRow> rows = view.rows().stream()
                .map(row -> forStaff(row, known.get(row.studentId())))
                .toList();
        // El cliente no distingue "Users no lo tiene" de "Users no respondió": en
        // los dos casos la fila sale con seudónimo, así que el dato está incompleto.
        boolean missingProfiles = view.rows().stream().anyMatch(row -> !known.containsKey(row.studentId()));
        RankingDataStatus status = missingProfiles ? RankingDataStatus.DEGRADED : view.dataStatus();
        return new StaffRankingView(rows, view.cutoffs(), view.totalEnrolled(), status, view.generatedAt(),
                view.availableGroups(), view.rankingOrder(), view.roadmapId(), view.comparison(), view.paging(),
                view.rules());
    }

    private static RankingRow forStaff(RankingRow row, UserProfile profile) {
        if (profile == null) {
            return row.withProfile(String.format(PSEUDONYM_FORMAT, row.position()), null);
        }
        return row.withProfile(null,
                new RowProfile(profile.firstNames(), profile.lastNames(), profile.fileNumber(), profile.avatarUrl()));
    }

    private static RankingRow celebrate(RankingRow row, RankingCelebrations.Celebration celebration) {
        return celebration == null ? row : row.withCelebration(celebration.dance(), celebration.look());
    }

    private static RankingRow identified(RankingEntry row, RowStats stats, int displayPosition) {
        return new RankingRow(row.studentId(), null, row.totalXp(), row.standing(), stats)
                .withDisplayPosition(displayPosition);
    }

    /**
     * Alumnos que solo se pueden separar por vidas perdidas o ejercicios.
     * @param totalXp XP en el ámbito (en modo XP)
     * @param avgScore promedio de mejores notas (en modo SCORE)
     * @param badges insignias ganadas
     */
    private record TieGroup(Long totalXp, Double avgScore, int badges) {
    }

    /**
     * Datos que una vista lee de otros servicios antes de consultar la base.
     * @param lost vidas perdidas por alumno; sin entrada = dato desconocido
     * @param curve curva de niveles; vacía si Backoffice no respondió
     * @param degraded true si Accounting, Backoffice o el Motor no respondieron
     * @param motorScores nota del Motor por alumno; null = se usa la nota local
     * @param challenges alcance con el que se pidieron las notas; null si no se pidieron
     */
    private record Remote(Map<UUID, Integer> lost, List<ParLevel> curve, boolean degraded,
                          Map<UUID, Double> motorScores, ChallengeScope challenges) {
    }

    /**
     * Lectura previa de la vista, antes de salir a la red.
     * @param config orden de la vista y roadmap que lo guarda
     * @param challenges alcance de las notas del Motor; null si no se piden
     */
    private record Prepared(RankingConfig config, ChallengeScope challenges) {
    }
}
