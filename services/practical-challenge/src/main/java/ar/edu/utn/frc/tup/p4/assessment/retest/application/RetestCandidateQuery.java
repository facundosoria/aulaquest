package ar.edu.utn.frc.tup.p4.assessment.retest.application;

import ar.edu.utn.frc.tup.p4.assessment.regrade.domain.exception.RegradeValidationException;
import ar.edu.utn.frc.tup.p4.assessment.retest.domain.RetestCandidate;
import ar.edu.utn.frc.tup.p4.assessment.review.domain.exception.FieldIssue;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * What a client asks of the list of candidates: a page, an order and two filters. Without any of them the list
 * is the whole one in its natural order, as it always was, so a client that does not know them keeps working.
 *
 * @param page zero-based page index, or null when the list is not paged
 * @param size page size, or null when the list is not paged
 * @param order the order, or null for the natural one
 * @param outdated keeps only the candidates whose outdated flag has this value, or null for both
 * @param search keeps only the candidates whose student or attempt contains this text, or null for all
 */
@SuppressWarnings("PMD.CommentSize")
public record RetestCandidateQuery(Integer page, Integer size, RetestCandidateOrder order, Boolean outdated,
        String search) {

    /** Page size when only the page is asked. */
    public static final int DEFAULT_SIZE = 20;

    /** Largest page size. */
    public static final int MAX_SIZE = 100;

    /** Longest search text. */
    public static final int MAX_SEARCH = 100;

    /**
     * Validates what the client sent.
     * @param page zero-based page index, or null
     * @param size page size, or null
     * @param sort wire value of the order, or null
     * @param outdated filter by outdated, or null
     * @param search text to look for, or null or blank for none
     * @return the query, with the defaults of a paged list filled in
     * @throws RegradeValidationException listing every rejected parameter
     */
    public static RetestCandidateQuery of(Integer page, Integer size, String sort, Boolean outdated,
            String search) {
        List<FieldIssue> issues = new ArrayList<>();
        checkPaging(page, size, issues);
        RetestCandidateOrder order = orderOf(sort, issues);
        String text = textOf(search, issues);
        if (!issues.isEmpty()) {
            throw new RegradeValidationException(issues);
        }
        boolean paged = page != null || size != null;
        return new RetestCandidateQuery(paged ? (page == null ? 0 : page) : null,
                paged ? (size == null ? DEFAULT_SIZE : size) : null, order, outdated, text);
    }

    /**
     * Whether the client asked for anything, so the list is not the whole one in its natural order.
     * @return true when there is a page, an order or a filter
     */
    public boolean restricts() {
        return page != null || order != null || outdated != null || search != null;
    }

    /**
     * Whether the list is cut into pages.
     * @return true when a page was asked
     */
    public boolean paged() {
        return page != null;
    }

    /**
     * Applies the query to the candidates of a challenge.
     * @param candidates the candidates in their natural order
     * @return the page asked, or all the matching candidates as a single page when the list is not paged
     */
    public RetestCandidatePage pageOf(List<RetestCandidate> candidates) {
        List<RetestCandidate> found = matching(candidates);
        if (!paged()) {
            return new RetestCandidatePage(found, 0, found.size(), found.size(), found.isEmpty() ? 0 : 1);
        }
        int from = (int) Math.min(Math.multiplyFull(page, size), found.size());
        int to = Math.min(from + size, found.size());
        int pages = (int) ((found.size() + size - 1L) / size);
        return new RetestCandidatePage(found.subList(from, to), page, size, found.size(), pages);
    }

    private static void checkPaging(Integer page, Integer size, List<FieldIssue> issues) {
        if (page != null && page < 0) {
            issues.add(new FieldIssue("page", PracticalErrorCode.VALIDATION_OUT_OF_RANGE, Map.of("min", 0)));
        }
        if (size != null && (size < 1 || size > MAX_SIZE)) {
            issues.add(new FieldIssue("size", PracticalErrorCode.VALIDATION_OUT_OF_RANGE,
                    Map.of("min", 1, "max", MAX_SIZE)));
        }
    }

    private static RetestCandidateOrder orderOf(String sort, List<FieldIssue> issues) {
        if (sort == null) {
            return null;
        }
        Optional<RetestCandidateOrder> order = RetestCandidateOrder.fromWire(sort);
        if (order.isEmpty()) {
            issues.add(new FieldIssue("sort", PracticalErrorCode.VALIDATION_INVALID_VALUE, Map.of()));
        }
        return order.orElse(null);
    }

    private static String textOf(String search, List<FieldIssue> issues) {
        String text = search == null || search.isBlank() ? null : search.strip();
        if (text != null && text.length() > MAX_SEARCH) {
            issues.add(new FieldIssue("search", PracticalErrorCode.VALIDATION_TOO_LONG, Map.of("max", MAX_SEARCH)));
        }
        return text;
    }

    private List<RetestCandidate> matching(List<RetestCandidate> candidates) {
        String needle = search == null ? null : search.toLowerCase(Locale.ROOT);
        var stream = candidates.stream()
                .filter(candidate -> outdated == null || candidate.outdated() == outdated)
                .filter(candidate -> needle == null || contains(candidate.studentId(), needle)
                        || contains(candidate.attemptId(), needle));
        return (order == null ? stream : stream.sorted(order.comparator())).toList();
    }

    private static boolean contains(String value, String needle) {
        return value != null && value.toLowerCase(Locale.ROOT).contains(needle);
    }
}
