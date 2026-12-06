package ar.edu.utn.frc.tup.p4.assessment.retest.application;

import ar.edu.utn.frc.tup.p4.assessment.retest.domain.RetestCandidate;

import java.util.List;

/**
 * One page of the candidates of a challenge.
 *
 * @param content the candidates of the page
 * @param page zero-based page index
 * @param size requested page size
 * @param totalElements candidates that match the filters
 * @param totalPages pages available for the filters
 */
@SuppressWarnings("PMD.CommentSize")
public record RetestCandidatePage(List<RetestCandidate> content, int page, int size, long totalElements,
        int totalPages) {
}
