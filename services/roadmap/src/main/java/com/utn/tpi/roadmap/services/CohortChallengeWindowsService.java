package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.clients.courses.CourseRestrictionsClient;
import com.utn.tpi.roadmap.clients.courses.CourseRestrictionsProperties;
import com.utn.tpi.roadmap.clients.courses.SectionGroupRestriction;
import com.utn.tpi.roadmap.clients.motor.MotorCatalogClient;
import com.utn.tpi.roadmap.clients.motor.MotorCatalogUnavailableException;
import com.utn.tpi.roadmap.clients.motor.MotorChallenge;
import com.utn.tpi.roadmap.dtos.CohortChallengeWindowsDtos.CohortChallengeWindowItem;
import com.utn.tpi.roadmap.entities.NodeEntity;
import com.utn.tpi.roadmap.entities.SectionEntity;
import com.utn.tpi.roadmap.models.AvailabilityWindow;
import com.utn.tpi.roadmap.repositories.NodeRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Ventanas de todos los desafíos de una cohorte en una sola consulta (#452),
 * para el calendario del inicio docente. Cada ventana es la misma que da
 * {@link ChallengeWindowService} para ese nodo: unidad ∩ nodo ∩ condiciones
 * DATE de Courses para toda la cohorte. En vez de una llamada del front por
 * desafío hace una consulta a la base, una llamada por lote al Motor y una
 * a Courses por cada unidad vinculada: {@code HttpCourseRestrictionsClient}
 * no tiene un endpoint por lote en Courses y pide las unidades de a una.
 */
@Slf4j
@Service
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class CohortChallengeWindowsService {

    /** Primero los que cierran antes; sin cierre, al final. Empates por apertura, desafío y nodo. */
    private static final Comparator<CohortChallengeWindowItem> BY_CLOSING = Comparator
            .comparing(CohortChallengeWindowItem::until, Comparator.nullsLast(Comparator.naturalOrder()))
            .thenComparing(CohortChallengeWindowItem::from, Comparator.nullsFirst(Comparator.naturalOrder()))
            .thenComparing(CohortChallengeWindowItem::challengeId)
            .thenComparing(CohortChallengeWindowItem::nodeId);

    /** Nodos de la cohorte. */
    private final NodeRepository nodes;

    /** Condiciones de las unidades en Courses. */
    private final CourseRestrictionsClient restrictions;

    /** Zona horaria de las condiciones DATE. */
    private final CourseRestrictionsProperties restrictionProperties;

    /** Catálogo de desafíos del Motor, para los títulos. */
    private final MotorCatalogClient motor;

    /**
     * Desafíos con fecha de la cohorte cuya ventana se solapa con el rango.
     *
     * @param courseCohortId cohorte (Courses, courseCohortId)
     * @param range rango del calendario; sus extremos nulos no limitan
     * @return un item por nodo, ordenados por cierre
     * @throws com.utn.tpi.roadmap.clients.courses.RestrictionsUnavailableException si Courses no responde
     */
    public List<CohortChallengeWindowItem> list(UUID courseCohortId, WindowRange range) {
        // Sin @Transactional a propósito: las llamadas a Courses y al Motor no
        // tienen que retener una conexión. La consulta ya trae unidad y roadmap.
        List<NodeEntity> candidates = nodes.findCalendarChallengeNodesByCohort(courseCohortId);
        if (candidates.isEmpty()) {
            return List.of();
        }
        Map<UUID, SectionGroupRestriction> byCourseSection = restrictionsOf(candidates);
        List<DatedNode> dated = candidates.stream()
                .map(node -> new DatedNode(node, windowOf(node, byCourseSection)))
                .filter(DatedNode::calendarRelevant)
                .filter(candidate -> range.overlaps(candidate.window()))
                .toList();
        if (dated.isEmpty()) {
            return List.of();
        }
        Optional<Map<UUID, String>> titles = titlesOf(courseCohortId, dated);
        return dated.stream()
                .filter(candidate -> titles.map(known -> known.containsKey(candidate.challengeId())).orElse(true))
                .map(candidate -> item(courseCohortId, candidate,
                        titles.map(known -> known.get(candidate.challengeId())).orElse(null)))
                .sorted(BY_CLOSING)
                .toList();
    }

    /**
     * Condiciones de todas las unidades de Courses involucradas. Se piden
     * juntas para que, si Courses suma un endpoint por lote, alcance con
     * cambiar el cliente; hoy el cliente HTTP hace un request por unidad.
     *
     * @param candidates nodos de la cohorte
     * @return condiciones por id de sección de Courses
     */
    private Map<UUID, SectionGroupRestriction> restrictionsOf(List<NodeEntity> candidates) {
        Set<UUID> courseSectionIds = candidates.stream()
                .map(node -> node.getSection().getCourseSectionId())
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        return courseSectionIds.isEmpty() ? Map.of() : restrictions.restrictionsOf(courseSectionIds);
    }

    /**
     * Misma regla que la ventana de a uno: si Courses no informa la unidad, no limita.
     *
     * @param node nodo del desafío
     * @param byCourseSection condiciones de Courses por sección
     * @return la ventana efectiva para toda la cohorte
     */
    private AvailabilityWindow windowOf(NodeEntity node, Map<UUID, SectionGroupRestriction> byCourseSection) {
        SectionEntity section = node.getSection();
        AvailabilityWindow roadmap = AvailabilityWindow.of(section.getAvailableFrom(), section.getAvailableUntil(),
                node.getAvailableFrom(), node.getAvailableUntil());
        UUID courseSectionId = section.getCourseSectionId();
        AvailabilityWindow courses = courseSectionId == null ? null
                : CourseDateWindows.cohortWindow(byCourseSection.get(courseSectionId), restrictionProperties.zone());
        return courses == null ? roadmap
                : AvailabilityWindow.of(courses.from(), courses.until(), roadmap.from(), roadmap.until());
    }

    /**
     * Títulos de los desafíos publicados. Vacío si el Motor no responde: el
     * calendario del profesor sigue mostrando las fechas, sin título.
     *
     * @param courseCohortId cohorte, para el log
     * @param dated nodos que van a la respuesta
     * @return títulos por desafío, o vacío si el Motor no respondió
     */
    private Optional<Map<UUID, String>> titlesOf(UUID courseCohortId, List<DatedNode> dated) {
        List<UUID> ids = dated.stream().map(DatedNode::challengeId).distinct().toList();
        try {
            // HashMap y no toMap: el Motor puede mandar un título nulo.
            Map<UUID, String> titles = new HashMap<>();
            for (MotorChallenge challenge : motor.lookupChallenges(ids)) {
                titles.putIfAbsent(challenge.id(), challenge.title());
            }
            return Optional.of(titles);
        } catch (MotorCatalogUnavailableException e) {
            log.warn("Motor no responde; el calendario de la cohorte {} sale sin títulos: {}",
                    courseCohortId, e.getMessage());
            return Optional.empty();
        }
    }

    private static CohortChallengeWindowItem item(UUID courseCohortId, DatedNode candidate, String title) {
        return new CohortChallengeWindowItem(candidate.challengeId(), candidate.node().getId(), courseCohortId,
                title, toOffset(candidate.window().from()), toOffset(candidate.window().until()));
    }

    private static OffsetDateTime toOffset(Instant instant) {
        return instant == null ? null : OffsetDateTime.ofInstant(instant, ZoneOffset.UTC);
    }

    /**
     * Nodo con su ventana efectiva ya resuelta.
     *
     * @param node nodo del desafío
     * @param window ventana efectiva para la cohorte
     */
    private record DatedNode(NodeEntity node, AvailabilityWindow window) {

        UUID challengeId() {
            return node.getChallengeId();
        }

        /**
         * Va al calendario si tiene alguna fecha y puede abrirse alguna vez.
         *
         * @return false sin fechas o si abre cuando ya cerró
         */
        boolean calendarRelevant() {
            if (window.from() == null && window.until() == null) {
                return false;
            }
            return window.from() == null || window.until() == null || window.from().isBefore(window.until());
        }
    }

    /**
     * Rango del calendario: {@code from} inclusivo y {@code to} exclusivo.
     *
     * @param from inicio del rango, o null
     * @param to fin del rango, o null
     */
    public record WindowRange(Instant from, Instant to) {

        /** Rango sin límites: devuelve todas las ventanas. */
        public static final WindowRange ANY = new WindowRange(null, null);

        /**
         * Si el rango empieza cuando ya terminó.
         *
         * @return true si {@code from >= to}
         */
        public boolean invalid() {
            return from != null && to != null && !from.isBefore(to);
        }

        /**
         * Si la ventana comparte algún instante con el rango.
         *
         * @param window ventana efectiva
         * @return true si se solapan
         */
        boolean overlaps(AvailabilityWindow window) {
            boolean endsAfterStart = from == null || window.until() == null || window.until().isAfter(from);
            boolean startsBeforeEnd = to == null || window.from() == null || window.from().isBefore(to);
            return endsAfterStart && startsBeforeEnd;
        }
    }
}
