package ar.edu.utn.frc.tup.p4.assessment.evidence.application;

import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.ConfidenceProjection;
import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.TimelineFlag;
import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.TimelineItem;
import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.TimelinePage;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.AssessmentEventReadRepository;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.EvidenceProperties;

import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Reads a page of the attempt timeline by opaque cursor (CON-502, TML-025). It never
 * uses OFFSET, and it advances the cursor by the rows it scanned, not by the rows it
 * returned, so a read-time confidence filter cannot drop or duplicate an item. Every
 * item carries the projected confidence label (CON-500) and the codes of the flags
 * that reference its event. Run registrations are hidden by default; an explicit
 * envelope or source read can expose them without treating them as executions (TML-003).
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public class AssessmentTimelineQueryService {

    /** Read access to the stored events. */
    private final AssessmentEventReadRepository events;

    /** Cursor codec. */
    private final EvidenceCursorCodec cursorCodec;

    /** One-line summary derivation. */
    private final TimelineSummaryDerivation summaryDerivation;

    /** Bounded identity derivation, for the list. */
    private final TimelinePreviewDerivation previewDerivation;

    /** Read limits. */
    private final EvidenceProperties properties;

    /** Flag evaluation, for the flag codes of each item. */
    private final FlagEvaluator flagEvaluator;

    /** Read-time confidence projection (CON-500). */
    private final ConfidenceProjectionService confidenceProjection;

    /**
     * Creates the timeline service.
     * @param eventReadRepository read access to events
     * @param evidenceCursorCodec cursor codec
     * @param timelineSummaryDerivation summary derivation
     * @param timelinePreviewDerivation bounded identity derivation
     * @param evidenceProperties read limits
     * @param flags flag evaluation
     * @param confidenceProjectionService read-time confidence projection
     */
    public AssessmentTimelineQueryService(AssessmentEventReadRepository eventReadRepository,
            EvidenceCursorCodec evidenceCursorCodec, TimelineSummaryDerivation timelineSummaryDerivation,
            TimelinePreviewDerivation timelinePreviewDerivation, EvidenceProperties evidenceProperties,
            FlagEvaluator flags, ConfidenceProjectionService confidenceProjectionService) {
        this.events = eventReadRepository;
        this.cursorCodec = evidenceCursorCodec;
        this.summaryDerivation = timelineSummaryDerivation;
        this.previewDerivation = timelinePreviewDerivation;
        this.properties = evidenceProperties;
        this.flagEvaluator = flags;
        this.confidenceProjection = confidenceProjectionService;
    }

    /**
     * Reads a page of the timeline.
     * @param attemptId the attempt
     * @param query the cursor, limit and filters of the page
     * @return the page
     */
    @SuppressWarnings("PMD.AvoidInstantiatingObjectsInLoops")
    public TimelinePage read(UUID attemptId, TimelineQuery query) {
        int limit = clamp(query.limit());
        CursorPosition cursor = cursorCodec.decode(query.cursor());
        int scanBudget = Math.max(limit, properties.maxLimit());
        FlagEvaluator.FlagEvaluation evaluation = flagEvaluator.evaluateWithCorroboration(attemptId.toString());
        Map<UUID, List<String>> flagCodes = flagCodesByEvent(evaluation.flags());
        List<TimelineItem> items = new ArrayList<>();
        CursorPosition lastScanned = cursor;
        int scanned = 0;
        boolean exhausted = false;
        while (items.size() < limit && scanned < scanBudget && !exhausted) {
            int fetch = Math.min(limit, scanBudget - scanned);
            List<AssessmentEventReadRepository.StoredEvent> rows = readPage(attemptId, query, cursor, fetch);
            if (rows.isEmpty()) {
                exhausted = true;
                break;
            }
            Map<UUID, ConfidenceProjection> projections = confidenceProjection.projectAll(
                    rows.stream().map(row -> factOf(attemptId, row)).toList(), evaluation.corroborations());
            for (AssessmentEventReadRepository.StoredEvent row : rows) {
                lastScanned = new CursorPosition(row.serverTs(), row.seq(), row.stream(), row.eventId());
                scanned++;
                TimelineItem item = toItem(row, flagCodes, projections.get(row.eventId()));
                if ((query.includeRegistrations() || query.filter().origin() != null
                        || !RunObservationService.isRegistration(row.stream(), row.source()))
                        && matchesConfidence(item, query.confidence())) {
                    items.add(item);
                }
            }
            cursor = lastScanned;
            if (rows.size() < fetch) {
                exhausted = true;
            }
        }
        String nextCursor = exhausted ? null : cursorCodec.encode(lastScanned);
        return new TimelinePage(List.copyOf(items), nextCursor);
    }

    private List<AssessmentEventReadRepository.StoredEvent> readPage(UUID attemptId, TimelineQuery query,
            CursorPosition cursor, int fetch) {
        if (!EvidenceReadFilter.NONE.equals(query.filter()) || query.type() != null && query.type().contains(",")) {
            return events.findFilteredPage(attemptId.toString(), query.type(), cursor, fetch, query.filter());
        }
        return cursor == null ? events.findFirstPage(attemptId.toString(), query.type(), fetch)
                : events.findNextPage(attemptId.toString(), query.type(), cursor, fetch);
    }

    @SuppressWarnings("PMD.AvoidInstantiatingObjectsInLoops")
    private Map<UUID, List<String>> flagCodesByEvent(List<TimelineFlag> flags) {
        Map<UUID, List<String>> codes = new LinkedHashMap<>();
        for (TimelineFlag flag : flags) {
            for (UUID eventId : flag.evidenceEventIds()) {
                codes.computeIfAbsent(eventId, key -> new ArrayList<>()).add(flag.code());
            }
        }
        return codes;
    }

    /**
     * Matches the projected confidence rather than the stored label.
     * @param item the projected item
     * @param confidence the requested label filter, or null
     * @return whether the projected label matches
     */
    private boolean matchesConfidence(TimelineItem item, String confidence) {
        // CON-500: the filter matches the projected label, since CORROBORATED is never stored. It runs
        // after paging; the cursor advanced by the scanned rows, so no item is lost or duplicated even
        // when a page returns fewer than `limit`.
        return confidence == null || confidence.isBlank() || confidence.equals(item.confidence());
    }

    private TimelineItem toItem(AssessmentEventReadRepository.StoredEvent row, Map<UUID, List<String>> flagCodes,
            ConfidenceProjection projected) {
        boolean erased = summaryDerivation.erasureEventId(row.payload()) != null;
        return new TimelineItem(row.eventId(), row.sessionId(), row.type(), row.serverTs(), row.clientTs(),
                projected.label(), projected.explanation(), projected.references(), row.source(),
                summaryDerivation.summarize(row.type(), row.payload()), !erased && row.payload() != null, erased,
                flagCodes.getOrDefault(row.eventId(), List.of()),
                previewDerivation.preview(row.type(), erased ? null : row.payload()));
    }

    private CorroborationPort.EvidenceFact factOf(UUID attemptId,
            AssessmentEventReadRepository.StoredEvent row) {
        return new CorroborationPort.EvidenceFact(row.eventId(), attemptId.toString(), row.sessionId(),
                row.serverTs(), row.stream(), row.type(), row.source(), row.confidence());
    }

    private int clamp(Integer requestedLimit) {
        if (requestedLimit == null) {
            return properties.defaultLimit();
        }
        return Math.min(Math.max(requestedLimit, 1), properties.maxLimit());
    }

    /**
     * The cursor, limit and filters of a timeline page (CON-502).
     *
     * @param cursor the opaque cursor, or null for the first page
     * @param limit the page size asked for, clamped to the configured bounds
     * @param type one event type or a comma-separated union, or null
     * @param confidence the confidence label filter, or null
     * @param filter exact additional chart predicates
     * @param includeRegistrations expose registration records without counting them as executions
     */
    public record TimelineQuery(String cursor, Integer limit, String type, String confidence, EvidenceReadFilter filter,
            boolean includeRegistrations) {
        /** Validates type selection before any database reads and preserves the unfiltered default. */
        public TimelineQuery {
            type = EvidenceReadFilter.normalizeTypes(type);
            filter = Objects.requireNonNullElse(filter, EvidenceReadFilter.NONE);
        }

        /** Preserves chart callers without changing the legacy default.
         * @param cursorValue opaque position
         * @param limitValue page size
         * @param typeValue exact event type
         * @param confidenceValue projected confidence
         * @param filterValue exact predicates
         */
        public TimelineQuery(String cursorValue, Integer limitValue, String typeValue, String confidenceValue,
                EvidenceReadFilter filterValue) {
            this(cursorValue, limitValue, typeValue, confidenceValue, filterValue, false);
        }
        /** Retains the existing unfiltered application call contract.
         * @param cursorValue opaque position
         * @param limitValue bounded page size
         * @param typeValue exact type
         * @param confidenceValue projected confidence
         */
        public TimelineQuery(String cursorValue, Integer limitValue, String typeValue, String confidenceValue) {
            this(cursorValue, limitValue, typeValue, confidenceValue, EvidenceReadFilter.NONE);
        }
    }
}
