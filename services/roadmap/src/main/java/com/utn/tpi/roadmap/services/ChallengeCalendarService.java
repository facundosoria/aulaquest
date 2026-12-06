package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.dtos.ChallengeCalendarDtos.ChallengeWindowItem;
import com.utn.tpi.roadmap.dtos.GraphDtos.NodeRequest;
import com.utn.tpi.roadmap.dtos.GraphDtos.SectionResponse;
import com.utn.tpi.roadmap.models.AvailabilityWindow;
import com.utn.tpi.roadmap.models.WindowStatus;
import com.utn.tpi.roadmap.services.StudentChallengeWindows.ResolvedChallenge;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Calendario de desafíos del alumno (#447): todos los desafíos con fecha del
 * roadmap que ve, con la misma ventana efectiva que el gate y los próximos
 * desafíos del Home ({@link StudentChallengeWindows}). Se puede filtrar por
 * desafío y por rango del calendario. No evalúa vidas ni prerrequisitos.
 */
@Service
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class ChallengeCalendarService {

    /** Por apertura (sin apertura primero), después por desafío y por nodo. */
    private static final Comparator<ChallengeWindowItem> ORDER = Comparator
            .comparing(ChallengeWindowItem::availableFrom, Comparator.nullsFirst(Comparator.naturalOrder()))
            .thenComparing(ChallengeWindowItem::challengeId)
            .thenComparing(ChallengeWindowItem::nodeId);

    /** Desafíos del alumno con su ventana efectiva. */
    private final StudentChallengeWindows windows;

    /** Reloj de la aplicación. */
    private final Clock clock;

    /**
     * Desafíos con fecha del alumno que cumplen el filtro.
     * @param ref roadmap que resolvió la ruta para el alumno
     * @param courseCohortId cohorte consultada
     * @param studentId alumno autenticado
     * @param groupId comisión elegida; opcional si tiene una sola
     * @param filter filtros del calendario
     * @return los desafíos ordenados por apertura
     * @throws com.utn.tpi.roadmap.common.web.ApiException 503 si Courses no responde
     */
    public List<ChallengeWindowItem> list(RoadmapRef ref, UUID courseCohortId, UUID studentId, UUID groupId,
                                          CalendarFilter filter) {
        List<ResolvedChallenge> candidates = windows.resolve(ref, studentId, groupId).stream()
                .filter(challenge -> filter.matchesChallenge(challenge.node().data().challengeId()))
                .filter(challenge -> isDated(challenge) && !challenge.emptyWindow())
                .filter(challenge -> filter.overlaps(challenge.window()))
                .toList();
        Set<UUID> completed = windows.completedOf(studentId, candidates);
        Instant now = clock.instant();
        return candidates.stream()
                .map(challenge -> item(courseCohortId, challenge,
                        statusOf(challenge.window(), completed.contains(challenge.node().id()), now)))
                .filter(item -> filter.includeClosed() || item.windowStatus() != WindowStatus.CLOSED)
                .sorted(ORDER)
                .toList();
    }

    /**
     * Estado de la ventana para el alumno: completado gana sobre las fechas.
     * @param window ventana efectiva, no vacía
     * @param completed si el alumno ya completó el nodo
     * @param now instante de la consulta
     * @return el estado
     */
    static WindowStatus statusOf(AvailabilityWindow window, boolean completed, Instant now) {
        if (completed) {
            return WindowStatus.COMPLETED;
        }
        if (window.until() != null && !now.isBefore(window.until())) {
            return WindowStatus.CLOSED;
        }
        if (window.from() != null && now.isBefore(window.from())) {
            return WindowStatus.UPCOMING;
        }
        return WindowStatus.OPEN;
    }

    private static boolean isDated(ResolvedChallenge challenge) {
        return challenge.window().from() != null || challenge.window().until() != null;
    }

    private static ChallengeWindowItem item(UUID courseCohortId, ResolvedChallenge challenge, WindowStatus status) {
        SectionResponse section = challenge.section();
        NodeRequest data = challenge.node().data();
        AvailabilityWindow window = challenge.window();
        return new ChallengeWindowItem(challenge.node().id(), data.challengeId(), courseCohortId,
                challenge.roadmapId(), data.name(), data.type(), data.mandatory(), section.id(), section.name(),
                window.from(), window.until(), status);
    }

    /**
     * Filtros del calendario.
     * @param challengeIds desafíos a incluir; null o vacío = todos
     * @param from inicio del rango, inclusivo; null = sin límite
     * @param to fin del rango, exclusivo; null = sin límite
     * @param includeClosed si se incluyen las ventanas ya cerradas
     */
    public record CalendarFilter(Set<UUID> challengeIds, Instant from, Instant to, boolean includeClosed) {

        /**
         * Si el desafío entra en el filtro de desafíos.
         * @param challengeId desafío del nodo
         * @return true si no se filtra por desafío o si está en la lista
         */
        boolean matchesChallenge(UUID challengeId) {
            return challengeIds == null || challengeIds.isEmpty() || challengeIds.contains(challengeId);
        }

        /**
         * Si la ventana se solapa con el rango {@code [from, to)}.
         * @param window ventana efectiva
         * @return true si comparten algún instante
         */
        boolean overlaps(AvailabilityWindow window) {
            boolean endsAfterStart = from == null || window.until() == null || window.until().isAfter(from);
            boolean startsBeforeEnd = to == null || window.from() == null || window.from().isBefore(to);
            return endsAfterStart && startsBeforeEnd;
        }

        /**
         * Si el rango no tiene sentido: empieza cuando ya terminó.
         * @return true si {@code from >= to}
         */
        public boolean invalidRange() {
            return from != null && to != null && !from.isBefore(to);
        }
    }
}
