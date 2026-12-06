package ar.edu.utn.frc.tup.p4.progress.service;

import ar.edu.utn.frc.tup.p4.progress.model.AttemptHistoryChallengeState;
import ar.edu.utn.frc.tup.p4.progress.model.AttemptHistoryQuery;
import ar.edu.utn.frc.tup.p4.progress.model.ChallengeGrade;
import ar.edu.utn.frc.tup.p4.shared.api.progress.AttemptHistoryFocusResponse;
import ar.edu.utn.frc.tup.p4.shared.api.progress.AttemptHistoryPaginationResponse;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeVersionEntity;
import java.text.Normalizer;
import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Pure functions for filtering, sorting and slicing candidate challenges in attempt history queries.
 */
@SuppressWarnings("PMD.CommentSize")
public final class AttemptHistoryPaging {

    /** Pattern matching unicode combining marks (accents and diacritics). */
    private static final Pattern COMBINING_MARKS = Pattern.compile("\\p{M}");

    /** Sorts candidate challenges newest first, using activity timestamp with nulls last and challenge id tie breaker. */
    private static final Comparator<CandidateChallenge> NEWEST_FIRST = Comparator
            .comparing(CandidateChallenge::activityKey, Comparator.nullsLast(Comparator.reverseOrder()))
            .thenComparing(CandidateChallenge::challengeId);

    private AttemptHistoryPaging() {
    }

    /**
     * Evaluated candidate challenge for attempt history pagination.
     *
     * @param challengeId challenge identifier
     * @param grade evaluated grade for this challenge
     * @param challenge challenge definition
     * @param version current academic version
     * @param attempts stored attempts for this challenge
     * @param state evaluated per-challenge state
     * @param activityKey latest activity timestamp across attempts
     */
    public record CandidateChallenge(
            UUID challengeId,
            ChallengeGrade grade,
            ChallengeEntity challenge,
            ChallengeVersionEntity version,
            List<AttemptEntity> attempts,
            AttemptHistoryChallengeState state,
            LocalDateTime activityKey) {
    }

    /**
     * Result of slicing candidates into a page with pagination and optional focus metadata.
     *
     * @param items candidate items on the served page
     * @param pagination pagination metadata
     * @param focus focus resolution metadata when deep link was requested
     * @param <T> candidate item type
     */
    public record PagedSelection<T>(
            List<T> items,
            AttemptHistoryPaginationResponse pagination,
            AttemptHistoryFocusResponse focus) {
    }

    /**
     * Builds a candidate challenge from its parts, resolving state and activity timestamp.
     *
     * @param challengeId challenge identifier
     * @param grade challenge grade
     * @param challenge challenge entity
     * @param version current version
     * @param attempts student's stored attempts for this challenge
     * @return candidate challenge record
     */
    public static CandidateChallenge buildCandidate(
            UUID challengeId,
            ChallengeGrade grade,
            ChallengeEntity challenge,
            ChallengeVersionEntity version,
            List<AttemptEntity> attempts) {
        return new CandidateChallenge(
                challengeId,
                grade,
                challenge,
                version,
                attempts,
                AttemptHistoryChallengeState.evaluate(grade),
                resolveActivityKey(attempts));
    }

    /**
     * Filters candidate challenges according to search, state and type, and sorts them newest first.
     *
     * @param candidates candidate list
     * @param query query parameters
     * @return filtered and sorted candidate challenges
     */
    public static List<CandidateChallenge> filterAndSort(
            List<CandidateChallenge> candidates, AttemptHistoryQuery query) {
        return candidates.stream()
                .filter(candidate -> matches(candidate, query))
                .sorted(NEWEST_FIRST)
                .toList();
    }

    /**
     * Slices the sorted candidates according to pagination parameters and deep link target.
     *
     * @param sortedCandidates filtered and sorted candidates
     * @param requestedPage zero-based requested page number
     * @param pageSize page size
     * @param focusChallengeId optional focus target challenge id
     * @return paged selection result
     */
    public static PagedSelection<CandidateChallenge> slice(
            List<CandidateChallenge> sortedCandidates,
            int requestedPage,
            int pageSize,
            UUID focusChallengeId) {
        int totalItems = sortedCandidates.size();
        int totalPages = totalItems == 0 ? 0 : (int) (((long) totalItems + pageSize - 1) / pageSize);

        if (focusChallengeId != null) {
            int targetIndex = -1;
            for (int i = 0; i < sortedCandidates.size(); i++) {
                if (focusChallengeId.equals(sortedCandidates.get(i).challengeId())) {
                    targetIndex = i;
                    break;
                }
            }
            if (targetIndex >= 0) {
                int targetPage = targetIndex / pageSize;
                int indexInPage = targetIndex % pageSize;
                AttemptHistoryFocusResponse focus = new AttemptHistoryFocusResponse(true, targetPage, indexInPage);
                AttemptHistoryPaginationResponse pagination = new AttemptHistoryPaginationResponse(
                        targetPage, pageSize, totalItems, totalPages);
                List<CandidateChallenge> pageItems = sliceList(sortedCandidates, targetPage, pageSize);
                return new PagedSelection<>(pageItems, pagination, focus);
            } else {
                AttemptHistoryFocusResponse focus = new AttemptHistoryFocusResponse(false, requestedPage, -1);
                AttemptHistoryPaginationResponse pagination = new AttemptHistoryPaginationResponse(
                        requestedPage, pageSize, totalItems, totalPages);
                List<CandidateChallenge> pageItems = sliceList(sortedCandidates, requestedPage, pageSize);
                return new PagedSelection<>(pageItems, pagination, focus);
            }
        } else {
            AttemptHistoryPaginationResponse pagination = new AttemptHistoryPaginationResponse(
                    requestedPage, pageSize, totalItems, totalPages);
            List<CandidateChallenge> pageItems = sliceList(sortedCandidates, requestedPage, pageSize);
            return new PagedSelection<>(pageItems, pagination, null);
        }
    }

    /**
     * Resolves the latest timestamp among startedAt, submittedAt, completedAt for an attempt.
     *
     * @param attempt attempt entity
     * @return latest activity timestamp, or null when none exists
     */
    public static LocalDateTime resolveAttemptTime(AttemptEntity attempt) {
        if (attempt.getStartedAt() != null) {
            return attempt.getStartedAt();
        }
        if (attempt.getSubmittedAt() != null) {
            return attempt.getSubmittedAt();
        }
        return attempt.getCompletedAt();
    }

    /**
     * Resolves the latest activity timestamp across all attempts of a challenge.
     *
     * @param attempts attempt list
     * @return latest timestamp, or null when none exists
     */
    public static LocalDateTime resolveActivityKey(List<AttemptEntity> attempts) {
        return attempts.stream()
                .map(AttemptHistoryPaging::resolveAttemptTime)
                .filter(Objects::nonNull)
                .max(LocalDateTime::compareTo)
                .orElse(null);
    }

    /**
     * Normalizes text by decomposing unicode characters, removing combining marks, and converting to lowercase.
     *
     * @param text input text
     * @return normalized text, or empty string when input is null
     */
    public static String normalize(String text) {
        if (text == null) {
            return "";
        }
        String nfd = Normalizer.normalize(text, Normalizer.Form.NFD);
        return COMBINING_MARKS.matcher(nfd).replaceAll("").toLowerCase(Locale.ROOT);
    }

    private static boolean matches(CandidateChallenge candidate, AttemptHistoryQuery query) {
        if (!matchesSearch(candidate.version(), query.search())) {
            return false;
        }
        if (!candidate.state().matches(query.state())) {
            return false;
        }
        return query.type() == null
                || candidate.challenge() != null && candidate.challenge().getType() == query.type();
    }

    private static boolean matchesSearch(ChallengeVersionEntity version, String search) {
        if (search == null || search.isBlank()) {
            return true;
        }
        if (version == null || version.getTitle() == null) {
            return false;
        }
        return normalize(version.getTitle()).contains(normalize(search.trim()));
    }

    private static <T> List<T> sliceList(List<T> list, int page, int pageSize) {
        int total = list.size();
        long start = (long) page * pageSize;
        if (start >= total || start < 0) {
            return List.of();
        }
        int end = (int) Math.min(start + pageSize, (long) total);
        return list.subList((int) start, end);
    }
}
