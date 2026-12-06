package ar.edu.utn.frc.tup.p4.tutor.application;

import ar.edu.utn.frc.tup.p4.tutor.infrastructure.TutorInteractionRepository;
import ar.edu.utn.frc.tup.p4.tutor.web.dto.TutorEvidenceItem;
import ar.edu.utn.frc.tup.p4.tutor.web.dto.TutorEvidencePage;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.UUID;
import java.time.Instant;
import java.util.Optional;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorInteractionOutcome;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorEvidenceSelection;
import ar.edu.utn.frc.tup.p4.tutor.infrastructure.TutorInteractionRepository.MetadataWindow;
import ar.edu.utn.frc.tup.p4.tutor.infrastructure.TutorInteractionEntity;

/** Bounded keyset reads; callers must authorize the attempt before querying. */
@Service
@RequiredArgsConstructor
public class TutorEvidenceQueryService {
    /** Largest number of question/response bodies in one response. */
    private static final int MAX_LIMIT = 100;
    /** Repository of local evidence, never the LLM history. */
    private final TutorInteractionRepository interactions;

    /**
     * Reads stable reservation order, with the identifier breaking timestamp ties.
     * @param attemptId authorized attempt
     * @param cursor last returned interaction, or null
     * @param limit page size from 1 to 100
     * @return a bounded evidence page
     */
    @Transactional(readOnly = true)
    public TutorEvidencePage read(String attemptId, UUID cursor, int limit) {
        if (limit < 1 || limit > MAX_LIMIT) {
            throw new IllegalArgumentException("Tutor evidence limit must be between 1 and 100");
        }
        var pageable = PageRequest.of(0, limit);
        var rows = cursor == null ? interactions.readFirstPage(attemptId, pageable)
                : interactions.findByIdAndContextAttemptId(cursor, attemptId).map(anchor ->
                        interactions.readNextPage(attemptId, anchor.getCreatedAt(), anchor.getId(), pageable))
                .orElseThrow(() -> new IllegalArgumentException("Invalid tutor evidence cursor for this attempt"));
        var items = rows.getContent().stream().map(TutorEvidenceItem::from).toList();
        UUID nextCursor = rows.hasNext() ? items.getLast().id() : null;
        return new TutorEvidencePage(items, nextCursor);
    }

    /** Reads interval metadata; literal content remains a separate explicit read.
     * @param attemptId authorized attempt
     * @param cursor last returned interaction
     * @param limit bounded page size
     * @param selection exact range and outcome predicates
     * @return content-free matching metadata
     */
    @Transactional(readOnly = true)
    public TutorEvidencePage readMetadata(String attemptId, UUID cursor, int limit, TutorEvidenceSelection selection) {
        Instant fromTs = selection.fromTs();
        Instant toTs = selection.toTs();
        TutorInteractionOutcome outcome = selection.outcome();
        if (limit < 1 || limit > MAX_LIMIT || (fromTs == null) != (toTs == null)
                || fromTs != null && !fromTs.isBefore(toTs) || fromTs == null && outcome != null) {
            throw new IllegalArgumentException("Invalid tutor evidence selection");
        }
        TutorInteractionEntity anchor = cursor == null ? null
                : interactions.findByIdAndContextAttemptId(cursor, attemptId)
                    .orElseThrow(() -> new IllegalArgumentException("Invalid tutor evidence cursor for this attempt"));
        var pageable = PageRequest.of(0, limit);
        var rows = fromTs != null ? interactions.readFilteredPage(attemptId,
                new MetadataWindow(selection, anchor == null ? null : anchor.getCreatedAt(), cursor), pageable)
                : anchor == null ? interactions.readFirstPage(attemptId, pageable)
                    : interactions.readNextPage(attemptId, anchor.getCreatedAt(), cursor, pageable);
        var items = rows.getContent().stream().map(TutorEvidenceItem::metadata).toList();
        return new TutorEvidencePage(items, rows.hasNext() ? items.getLast().id() : null);
    }

    /** Reads one retained exchange only after its owning attempt has been authorized.
     * @param attemptId authorized attempt
     * @param id interaction identifier
     * @return retained literal exchange or absent when it belongs elsewhere
     */
    @Transactional(readOnly = true)
    public Optional<TutorEvidenceItem> readOne(String attemptId, UUID id) {
        return interactions.findByIdAndContextAttemptId(id, attemptId).map(TutorEvidenceItem::from);
    }
}
