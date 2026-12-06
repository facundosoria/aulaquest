package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.dtos.GraphDtos.NodeRequest;
import com.utn.tpi.roadmap.dtos.GraphDtos.SectionResponse;
import com.utn.tpi.roadmap.dtos.UpcomingChallengeDtos.UpcomingChallengeItem;
import com.utn.tpi.roadmap.models.AvailabilityWindow;
import com.utn.tpi.roadmap.models.WindowStatus;
import com.utn.tpi.roadmap.services.StudentChallengeWindows.ResolvedChallenge;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Próximos desafíos del alumno para el widget del Home. Parte de los desafíos
 * que ve el alumno con su ventana efectiva ({@link StudentChallengeWindows},
 * misma regla que el gate) y se queda con los que abren dentro del horizonte o
 * están abiertos con cierre. No evalúa vidas ni prerrequisitos: eso lo sigue
 * decidiendo el gate.
 */
@Service
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class UpcomingChallengesService {

    /** Cantidad por defecto de desafíos devueltos. */
    public static final int DEFAULT_LIMIT = 5;

    /** Tope de desafíos devueltos. */
    public static final int MAX_LIMIT = 50;

    /** Horizonte por defecto, en días. */
    public static final int DEFAULT_DAYS = 30;

    /** Tope del horizonte, en días. */
    public static final int MAX_DAYS = 180;

    /** Abiertos primero por cierre; después los que abren, por apertura. */
    private static final Comparator<UpcomingChallengeItem> ORDER = Comparator
            .comparing((UpcomingChallengeItem item) -> item.windowStatus() != WindowStatus.OPEN)
            .thenComparing(item -> item.windowStatus() == WindowStatus.OPEN ? item.availableUntil()
                    : item.availableFrom());

    /** Desafíos del alumno con su ventana efectiva. */
    private final StudentChallengeWindows windows;

    /** Reloj de la aplicación. */
    private final Clock clock;

    /**
     * Desafíos que abren dentro del horizonte o están abiertos con cierre conocido.
     * @param ref roadmap que resolvió la ruta para el alumno
     * @param studentId alumno autenticado
     * @param groupId comisión elegida; opcional si tiene una sola
     * @param limit cantidad máxima
     * @param withinDays horizonte en días para los que todavía no abrieron
     * @return los desafíos ordenados
     * @throws com.utn.tpi.roadmap.common.web.ApiException 503 si Courses no responde
     */
    public List<UpcomingChallengeItem> list(RoadmapRef ref, UUID studentId, UUID groupId,
                                            int limit, int withinDays) {
        Instant now = clock.instant();
        Instant horizon = now.plus(Duration.ofDays(withinDays));
        List<ResolvedChallenge> candidates = new ArrayList<>();
        List<UpcomingChallengeItem> items = new ArrayList<>();
        for (ResolvedChallenge challenge : windows.resolve(ref, studentId, groupId)) {
            statusOf(challenge.window(), now, horizon).ifPresent(status -> {
                candidates.add(challenge);
                items.add(item(challenge, status));
            });
        }
        Set<UUID> completed = windows.completedOf(studentId, candidates);
        return items.stream()
                .filter(item -> !completed.contains(item.nodeId()))
                .sorted(ORDER)
                .limit(limit)
                .toList();
    }

    /**
     * Estado de una ventana en el instante dado, o vacío si no corresponde
     * mostrarla: vacía (abre cuando ya cerró), sin fechas, ya cerrada, abierta
     * sin cierre o más allá del horizonte.
     * @param window ventana efectiva
     * @param now instante de la consulta
     * @param horizon límite para las que todavía no abrieron
     * @return el estado, si entra en la lista
     */
    static Optional<WindowStatus> statusOf(AvailabilityWindow window, Instant now, Instant horizon) {
        if (window.from() != null && window.until() != null && !window.from().isBefore(window.until())) {
            return Optional.empty();
        }
        if (window.until() != null && !now.isBefore(window.until())) {
            return Optional.empty();
        }
        if (window.from() != null && now.isBefore(window.from())) {
            return window.from().isAfter(horizon) ? Optional.empty() : Optional.of(WindowStatus.UPCOMING);
        }
        return window.until() == null ? Optional.empty() : Optional.of(WindowStatus.OPEN);
    }

    private static UpcomingChallengeItem item(ResolvedChallenge challenge, WindowStatus status) {
        SectionResponse section = challenge.section();
        NodeRequest data = challenge.node().data();
        AvailabilityWindow window = challenge.window();
        return new UpcomingChallengeItem(challenge.node().id(), data.challengeId(), challenge.roadmapId(),
                data.name(), data.type(), data.difficulty(), data.description(), data.mandatory(),
                data.livesPolicy(), data.timeLimitMinutes(), data.allowedRetries(), section.id(), section.name(),
                window.from(), window.until(), status);
    }
}
