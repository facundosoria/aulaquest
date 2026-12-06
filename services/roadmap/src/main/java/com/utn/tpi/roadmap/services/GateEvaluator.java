package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.clients.inventory.StudentLives;
import com.utn.tpi.roadmap.dtos.GateDtos.AttemptType;
import com.utn.tpi.roadmap.dtos.GateDtos.GateEvaluation;
import com.utn.tpi.roadmap.dtos.GateDtos.StudentException;
import com.utn.tpi.roadmap.entities.NodeEntity;
import com.utn.tpi.roadmap.entities.StudentNodeExceptionEntity;
import com.utn.tpi.roadmap.models.GateReason;
import com.utn.tpi.roadmap.models.LivesPolicy;
import com.utn.tpi.roadmap.models.NodeBlockReason;
import com.utn.tpi.roadmap.models.NodeType;
import com.utn.tpi.roadmap.rules.RuleGap;
import com.utn.tpi.roadmap.services.groups.UnitAccess;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * Única fuente de las reglas del gate de HU-15: el gate y el progreso lo
 * comparten para que el motivo coincida (HU-14, T-14.1). Nunca lanza.
 * Orden: archivado, no matriculado, ventana, comisión, unidad requisito,
 * prerrequisito y vidas (sin vidas para un desafío común, con vidas para una
 * recuperación, y sin vidas para un examen: se rinde siempre).
 * La disponibilidad la decide el llamador.
 */
@Component
@RequiredArgsConstructor
public class GateEvaluator {
    /** Reglas de prerrequisitos AND/OR (D-01). */
    private final PrerequisiteService prerequisites;

    /** Requisitos de unidad: entrar exige las unidades requisito completas. */
    private final SectionPrerequisiteService sectionPrerequisites;

    /**
     * Hechos ya cargados para evaluar el progreso de todos los nodos en lote:
     * nodos con resultado del alumno y resultado de la regla de cada unidad.
     * @param resultNodeIds nodos con resultado (superado, leído o intento cerrado)
     * @param sectionsSatisfied si la regla de cada unidad ya se cumple
     * @param sectionGaps faltante de la regla de cada unidad, cargado a demanda
     */
    public record ProgressFacts(Set<UUID> resultNodeIds, Map<UUID, Boolean> sectionsSatisfied,
                                Map<UUID, Optional<RuleGap>> sectionGaps) {
    }

    /**
     * Datos que no cambian de un nodo a otro para el mismo alumno. Se arma
     * una vez por consulta: así recorrer todos los nodos no repite la
     * matrícula ni la llamada a Inventario.
     */
    public static final class Context {

        /** El roadmap del curso está archivado. */
        private final boolean archived;

        /** El alumno tiene matrícula activa. */
        private final boolean enrolled;

        /** Origen de las vidas; solo se consulta si algún nodo las exige. */
        private final Supplier<StudentLives> lives;

        /** Vidas ya consultadas, para no repetir la llamada. */
        private StudentLives fetchedLives;

        /** Acceso a la unidad del nodo (T-44.3); por defecto no restringe. */
        private final Function<NodeEntity, UnitAccess> unitAccess;

        /** Instante de evaluación, compartido por todos los nodos de la consulta. */
        private final Instant now;

        /** Si el próximo intento del nodo no arriesga una vida (#438); por defecto, nunca. */
        private final Predicate<NodeEntity> nextAttemptFree;

        /** Excepción viva del alumno en este nodo; null si no tiene. */
        private final Function<NodeEntity, StudentNodeExceptionEntity> studentExceptions;

        /**
         * Arma el contexto de una consulta.
         * @param isArchived si el roadmap está archivado
         * @param isEnrolled si el alumno tiene matrícula activa
         * @param livesSource origen de las vidas, invocado como mucho una vez
         */
        public Context(boolean isArchived, boolean isEnrolled, Supplier<StudentLives> livesSource) {
            this(isArchived, isEnrolled, livesSource, node -> UnitAccess.ALLOWED);
        }

        /**
         * Arma el contexto de una consulta que además controla las comisiones.
         * @param isArchived si el roadmap está archivado
         * @param isEnrolled si el alumno tiene matrícula activa
         * @param livesSource origen de las vidas, invocado como mucho una vez
         * @param unitAccessSource acceso a la unidad de un nodo
         */
        public Context(boolean isArchived, boolean isEnrolled, Supplier<StudentLives> livesSource,
                       Function<NodeEntity, UnitAccess> unitAccessSource) {
            this(isArchived, isEnrolled, livesSource, unitAccessSource, Instant.now());
        }

        /**
         * Arma el contexto con un instante de evaluación explícito.
         * @param isArchived si el roadmap está archivado
         * @param isEnrolled si el alumno tiene matrícula activa
         * @param livesSource origen de las vidas, invocado como mucho una vez
         * @param unitAccessSource acceso a la unidad de un nodo
         * @param evaluatedAt instante con el que se evalúan las ventanas
         */
        public Context(boolean isArchived, boolean isEnrolled, Supplier<StudentLives> livesSource,
                       Function<NodeEntity, UnitAccess> unitAccessSource, Instant evaluatedAt) {
            this(isArchived, isEnrolled, livesSource, unitAccessSource, evaluatedAt, node -> false, node -> null);
        }

        private Context(boolean isArchived, boolean isEnrolled, Supplier<StudentLives> livesSource,
                        Function<NodeEntity, UnitAccess> unitAccessSource, Instant evaluatedAt,
                        Predicate<NodeEntity> nextAttemptFreeSource,
                        Function<NodeEntity, StudentNodeExceptionEntity> exceptionSource) {
            archived = isArchived;
            enrolled = isEnrolled;
            lives = livesSource;
            unitAccess = unitAccessSource;
            now = evaluatedAt;
            nextAttemptFree = nextAttemptFreeSource;
            studentExceptions = exceptionSource;
        }

        /**
         * Copia el contexto con la consulta de si el próximo intento
         * arriesga una vida (#438), solo para un nodo común sin vidas libres.
         * @param nextAttemptFreeSource si el próximo intento del nodo no arriesga una vida
         * @return un contexto nuevo, sin las vidas ya consultadas
         */
        public Context withNextAttemptFree(Predicate<NodeEntity> nextAttemptFreeSource) {
            return new Context(archived, enrolled, lives, unitAccess, now, nextAttemptFreeSource, studentExceptions);
        }

        /**
         * Copia el contexto con la excepción viva del alumno en el nodo evaluado.
         * @param exception excepción del alumno; null si no tiene
         * @return un contexto nuevo, con el resto igual
         */
        public Context withStudentException(StudentNodeExceptionEntity exception) {
            return new Context(archived, enrolled, lives, unitAccess, now, nextAttemptFree, node -> exception);
        }

        /**
         * Usa las excepciones locales precargadas para un lote del alumno.
         * @param exceptionsByNode excepciones vivas por nodo
         * @return contexto que conserva el instante y los demás criterios
         */
        public Context withStudentExceptions(Map<UUID, StudentNodeExceptionEntity> exceptionsByNode) {
            return new Context(archived, enrolled, lives, unitAccess, now, nextAttemptFree,
                    node -> exceptionsByNode.get(node.getId()));
        }

        /**
         * Excepción del alumno tal como la ve el gate.
         * @param node nodo evaluado
         * @return la excepción, o null si no tiene
         */
        public StudentException studentExceptionView(NodeEntity node) {
            return StudentExceptionWindow.viewOf(studentExceptions.apply(node));
        }

        /**
         * Fin efectivo de la ventana del alumno en el nodo.
         * @param node nodo evaluado
         * @return el fin de la ventana, o null si no tiene cierre
         */
        public Instant effectiveUntil(NodeEntity node) {
            return StudentExceptionWindow.of(node, studentExceptions.apply(node)).until();
        }

        private UnitAccess unitAccessOf(NodeEntity node) {
            return unitAccess.apply(node);
        }

        /**
         * Indica si el nodo cae dentro de la ventana efectiva de su sección y de sí mismo.
         * @param node nodo evaluado
         * @return true si la ventana está abierta en el instante de la consulta
         */
        public boolean withinAvailabilityWindow(NodeEntity node) {
            return StudentExceptionWindow.of(node, studentExceptions.apply(node)).isOpenAt(now);
        }

        private boolean hasLives() {
            return studentLives().hasLives();
        }

        private StudentLives studentLives() {
            if (fetchedLives == null) {
                fetchedLives = lives.get();
            }
            return fetchedLives;
        }

    }

    /**
     * Decide si el alumno puede iniciar un intento en el nodo.
     * @param node nodo ya cargado
     * @param studentId alumno consultado
     * @param context datos compartidos de la consulta
     * @return decisión funcional, sin excepciones
     */
    public GateEvaluation evaluate(NodeEntity node, UUID studentId, Context context) {
        return conclude(node, ruleBlock(node, studentId, context), context);
    }

    /**
     * Reglas locales, separadas para consultar las vidas fuera de su transacción.
     * @param node nodo ya cargado
     * @param studentId alumno consultado
     * @param context datos compartidos de la consulta
     * @return el motivo del bloqueo, o vacío si solo faltan las vidas
     */
    public Optional<GateReason> ruleBlock(NodeEntity node, UUID studentId, Context context) {
        return Optional.ofNullable(commonBlockReason(node, context)).or(() -> unlockBlock(node, studentId));
    }

    /**
     * Variante para el progreso en lote, sin repetir consultas por nodo.
     * @param node nodo ya cargado
     * @param studentId alumno consultado
     * @param context datos compartidos de la consulta
     * @param facts nodos con resultado y reglas de unidad ya resueltas
     * @return decisión funcional, sin excepciones
     */
    public GateEvaluation evaluateForProgress(NodeEntity node, UUID studentId, Context context,
                                              ProgressFacts facts) {
        Optional<GateReason> ruleBlock = Optional.ofNullable(commonBlockReason(node, context))
                .or(() -> unlockBlock(node, studentId, facts));
        return conclude(node, ruleBlock, context);
    }

    /**
     * Cierra la decisión: un bloqueo de reglas gana y, si no hay, deciden las vidas.
     * @param node nodo ya cargado
     * @param ruleBlock resultado de {@link #ruleBlock}
     * @param context datos compartidos de la consulta
     * @return decisión funcional
     */
    public GateEvaluation conclude(NodeEntity node, Optional<GateReason> ruleBlock, Context context) {
        UUID challengeId = node.getChallengeId();
        AttemptType attemptType = AttemptType.of(node.getType(), node.getLivesPolicy());
        boolean mandatory = node.isMandatory();
        boolean isExam = node.getType() == NodeType.EXAM;
        UUID courseCohortId = courseCohortIdOf(node);
        return ruleBlock.or(() -> livesBlock(node, context))
                .map(reason -> GateEvaluation.blocked(reason, challengeId, attemptType, mandatory,
                        courseCohortId, isExam))
                .orElseGet(() -> GateEvaluation.allowed(challengeId, attemptType, mandatory,
                        courseCohortId, isExam))
                .withCourseSectionId(node.getSection().getCourseSectionId())
                .withStudentWindow(context.studentExceptionView(node), context.effectiveUntil(node));
    }

    private Optional<GateReason> livesBlock(NodeEntity node, Context context) {
        boolean isExam = node.getType() == NodeType.EXAM;
        LivesPolicy livesPolicy = node.getLivesPolicy();
        // El examen se rinde siempre: el Motor no le reserva vidas, así que
        // nunca se bloquea por falta de vidas (acta v1.13). Un intento que
        // todavía entra en los reintentos tampoco arriesga una vida (#438).
        if (!isExam && !livesPolicy.exemptFromLivesCheck() && !context.hasLives()
                && !context.nextAttemptFree.test(node)) {
            return Optional.of(GateReason.NO_LIVES);
        }
        // La recuperación exige 0 vidas actuales, incluidas las reservadas (#443):
        // Accounting ya no lo valida al liquidar, así que el control es este.
        if (livesPolicy.offeredOnlyWithoutLives() && context.studentLives().currentLives() != 0) {
            return Optional.of(GateReason.LIVES_AVAILABLE);
        }
        return Optional.empty();
    }

    /**
     * Variante para leer contenido: sin lectura ni vidas, respeta la unidad.
     * @param node nodo de contenido ya cargado
     * @param studentId alumno consultado
     * @param context datos compartidos de la consulta
     * @return decisión funcional, sin excepciones
     */
    public GateEvaluation evaluateForReading(NodeEntity node, UUID studentId, Context context) {
        return decideForReading(node, studentId, context, null)
                .withCourseSectionId(node.getSection().getCourseSectionId());
    }

    /**
     * Variante de lectura para el progreso en lote.
     * @param node nodo de contenido ya cargado
     * @param studentId alumno consultado
     * @param context datos compartidos de la consulta
     * @param facts nodos con resultado y reglas de unidad ya resueltas
     * @return decisión funcional, sin excepciones
     */
    public GateEvaluation evaluateForReadingProgress(NodeEntity node, UUID studentId, Context context,
                                                     ProgressFacts facts) {
        return decideForReading(node, studentId, context, facts)
                .withCourseSectionId(node.getSection().getCourseSectionId());
    }

    private GateEvaluation decideForReading(NodeEntity node, UUID studentId, Context context,
                                            ProgressFacts facts) {
        // Solo aplican las reglas que también exige markAsRead: archivado,
        // matrícula, comisión, fecha, unidad requisito y prerrequisito propio.
        // Exigir la lectura de la sección bloquearía al contenido por sí
        // mismo, y no consume vidas.
        UUID challengeId = node.getChallengeId();
        AttemptType attemptType = AttemptType.of(node.getType(), node.getLivesPolicy());
        boolean mandatory = node.isMandatory();
        boolean isExam = node.getType() == NodeType.EXAM;
        UUID courseCohortId = courseCohortIdOf(node);
        GateReason common = commonBlockReason(node, context);
        if (common != null) {
            return GateEvaluation.blocked(common, challengeId, attemptType, mandatory, courseCohortId, isExam);
        }
        return unlockBlock(node, studentId, facts)
                .map(reason -> GateEvaluation.blocked(reason, challengeId, attemptType, mandatory,
                        courseCohortId, isExam))
                .orElseGet(() -> GateEvaluation.allowed(challengeId, attemptType, mandatory,
                        courseCohortId, isExam));
    }

    private GateReason commonBlockReason(NodeEntity node, Context context) {
        if (context.archived) {
            return GateReason.COURSE_ARCHIVED;
        }
        if (!context.enrolled) {
            return GateReason.NOT_ENROLLED;
        }
        if (!context.withinAvailabilityWindow(node)) {
            return GateReason.DATE_RESTRICTED;
        }
        UnitAccess unitAccess = context.unitAccessOf(node);
        if (unitAccess == UnitAccess.GROUP_RESTRICTED) {
            return GateReason.GROUP_RESTRICTED;
        }
        if (unitAccess == UnitAccess.DATE_RESTRICTED) {
            return GateReason.DATE_RESTRICTED;
        }
        return null;
    }

    private UUID courseCohortIdOf(NodeEntity node) {
        if (node != null && node.getSection() != null && node.getSection().getRoadmap() != null) {
            return node.getSection().getRoadmap().getCourseCohortId();
        }
        return null;
    }

    /**
     * Reglas de desbloqueo del nodo: unidad requisito y prerrequisito propio,
     * en ese orden. Lo comparten el gate, el avance, el detalle del nodo, el
     * material de la unidad y la marca de lectura, para que coincidan.
     * @param node nodo ya cargado
     * @param studentId alumno consultado
     * @return el motivo del bloqueo, o vacío si está desbloqueado
     */
    public Optional<GateReason> unlockBlock(NodeEntity node, UUID studentId) {
        return unlockBlock(node, studentId, null);
    }

    private Optional<GateReason> unlockBlock(NodeEntity node, UUID studentId, ProgressFacts facts) {
        if (!sectionSatisfied(node.getSection().getId(), studentId, facts)
                && !crossUnitPrerequisiteSatisfied(node, studentId)) {
            return Optional.of(GateReason.UNIT_PREREQUISITE_PENDING);
        }
        if (!nodeSatisfied(node.getId(), studentId, facts)) {
            return Optional.of(GateReason.PREREQUISITE_PENDING);
        }
        return Optional.empty();
    }

    private boolean crossUnitPrerequisiteSatisfied(NodeEntity node, UUID studentId) {
        Optional<UUID> leaf = prerequisites.soleCrossUnitNodeLeaf(node.getId());
        return leaf.isPresent() && prerequisites.isNodeSatisfied(leaf.orElseThrow(), studentId);
    }

    /**
     * Regla de una unidad, para que el progreso la consulte una sola vez por unidad.
     * @param sectionId unidad consultada
     * @param studentId alumno consultado
     * @return true si la unidad requisito está cumplida
     */
    public boolean sectionSatisfied(UUID sectionId, UUID studentId) {
        return sectionPrerequisites.isSatisfied(sectionId, studentId);
    }

    /**
     * Faltante de la regla de una unidad, para el progreso en lote.
     * @param sectionId unidad consultada
     * @param studentId alumno consultado
     * @return lo que falta, o vacío si se cumple
     */
    public Optional<RuleGap> sectionGap(UUID sectionId, UUID studentId) {
        return sectionPrerequisites.gapOf(sectionId, studentId);
    }

    private boolean sectionSatisfied(UUID sectionId, UUID studentId, ProgressFacts facts) {
        if (facts == null) {
            return sectionPrerequisites.isSatisfied(sectionId, studentId);
        }
        return facts.sectionsSatisfied().getOrDefault(sectionId, false);
    }

    private boolean nodeSatisfied(UUID nodeId, UUID studentId, ProgressFacts facts) {
        if (facts == null) {
            return prerequisites.isSatisfied(nodeId, studentId);
        }
        return prerequisites.isSatisfied(nodeId, studentId, facts.resultNodeIds().contains(nodeId));
    }

    /**
     * Lo que falta de la regla que bloquea, con las mismas reglas del gate.
     * @param node nodo ya cargado
     * @param studentId alumno consultado
     * @param reason motivo del bloqueo ya decidido
     * @return el faltante de la regla; vacío si el motivo no es una regla
     */
    public Optional<RuleGap> missingOf(NodeEntity node, UUID studentId, NodeBlockReason reason) {
        return missingOf(node, studentId, reason, null);
    }

    /**
     * Variante para el progreso en lote: reutiliza unidad y resultado por nodo.
     * @param node nodo ya cargado
     * @param studentId alumno consultado
     * @param reason motivo del bloqueo ya decidido
     * @param facts hechos cargados en lote
     * @return el faltante de la regla; vacío si el motivo no es una regla
     */
    public Optional<RuleGap> missingOf(NodeEntity node, UUID studentId, NodeBlockReason reason,
                                       ProgressFacts facts) {
        return switch (reason) {
            case UNIT_PREREQUISITE_PENDING -> facts == null
                    ? sectionPrerequisites.gapOf(node.getSection().getId(), studentId)
                    : facts.sectionGaps().computeIfAbsent(node.getSection().getId(),
                            id -> sectionPrerequisites.gapOf(id, studentId));
            case PREREQUISITE_PENDING -> facts == null
                    ? prerequisites.gapOf(node.getId(), studentId)
                    : prerequisites.gapOf(node.getId(), studentId,
                            facts.resultNodeIds().contains(node.getId()));
            default -> Optional.empty();
        };
    }

}
