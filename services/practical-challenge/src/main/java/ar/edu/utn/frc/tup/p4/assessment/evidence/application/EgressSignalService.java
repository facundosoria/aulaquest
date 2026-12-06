package ar.edu.utn.frc.tup.p4.assessment.evidence.application;

import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.FlagCode;
import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.TimelineFlag;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.AssessmentEventReadRepository;

import org.springframework.stereotype.Component;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * One flag per destination host the app was stopped from reaching (TML-018). A host on the configured list of AI
 * assistants and code-sharing sites is a review signal; any other stays a technical note. A blocked attempt is not a
 * completed one: it shows the app tried to reach the site, never that anything was sent or received.
 */
@Component
@SuppressWarnings({"PMD.CommentSize", "PMD.AvoidInstantiatingObjectsInLoops"})
public class EgressSignalService {

    /** Read access to the stored evidence. */
    private final AssessmentEventReadRepository events;

    /** AI and code-sharing hosts whose blocked egress is a review signal. */
    private final EgressWatchlist watchlist;

    /**
     * Creates the service.
     * @param eventReadRepository read access to the stored evidence
     * @param egressWatchlist hosts whose blocked egress is a review signal
     */
    public EgressSignalService(AssessmentEventReadRepository eventReadRepository, EgressWatchlist egressWatchlist) {
        this.events = eventReadRepository;
        this.watchlist = egressWatchlist;
    }

    /**
     * Evaluates the blocked egress of an attempt.
     * @param attemptId the attempt
     * @return one flag per destination host, with its events
     */
    public List<TimelineFlag> analyze(String attemptId) {
        Map<String, List<UUID>> byHost = new LinkedHashMap<>();
        for (AssessmentEventReadRepository.EgressEvent event : events.findEgressBlockedEvents(attemptId)) {
            String host = event.host() == null ? "unknown" : event.host();
            byHost.computeIfAbsent(host, key -> new ArrayList<>()).add(event.eventId());
        }
        List<TimelineFlag> flags = new ArrayList<>();
        byHost.forEach((host, eventIds) -> {
            ObjectNode detail = JsonNodeFactory.instance.objectNode().put("host", host).put("count", eventIds.size());
            FlagCode code = watchlist.watches(host) ? FlagCode.EGRESS_TO_WATCHED_HOST : FlagCode.EGRESS_BLOCKED;
            flags.add(TimelineFlag.of(code, eventIds, detail));
        });
        return flags;
    }
}
