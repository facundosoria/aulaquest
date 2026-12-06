package ar.edu.utn.frc.tup.p4.community.cohorts.services;

import ar.edu.utn.frc.tup.p4.community.cohorts.dtos.ModeratorAssignmentResponse;
import ar.edu.utn.frc.tup.p4.community.cohorts.dtos.ModeratorListRequest;
import ar.edu.utn.frc.tup.p4.community.moderation.domain.ReportSearchTerm;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Stream;

/**
 * Status filter, search and order of the moderators history. The names it
 * searches are resolved after the query, so it works in memory on the mapped
 * responses, like the reports tray; dates read as the front prints them.
 */
final class ModeratorHistoryFilter {

    private ModeratorHistoryFilter() {
    }

    /**
     * Keeps the assignments that pass the filters, in the requested order.
     *
     * @param history every assignment of the cohort, with its names
     * @param request status, search and order asked for
     * @return the matching assignments, sorted, before the page is cut
     */
    static List<ModeratorAssignmentResponse> apply(final List<ModeratorAssignmentResponse> history,
                                                   final ModeratorListRequest request) {
        final ReportSearchTerm term = ReportSearchTerm.parse(request.searchTerm());
        return history.stream()
                .filter(item -> request.status() == null || statusOf(item) == request.status())
                .filter(item -> matches(item, term))
                .sorted(orderOf(request))
                .toList();
    }

    /**
     * Status of one assignment at the time it was mapped.
     *
     * @param item mapped assignment
     * @return revoked, active or expired
     */
    static ModeratorListRequest.Status statusOf(final ModeratorAssignmentResponse item) {
        if (item.revokedAt() != null) {
            return ModeratorListRequest.Status.REVOKED;
        }
        return item.active() ? ModeratorListRequest.Status.ACTIVE : ModeratorListRequest.Status.EXPIRED;
    }

    // Matches the dates as printed, the names, the reasons and the status.
    private static boolean matches(final ModeratorAssignmentResponse item, final ReportSearchTerm term) {
        if (term.isEmpty() || term.matchesInstant(item.assignedAt()) || term.matchesInstant(item.expiresAt())
                || term.matchesInstant(item.revokedAt())) {
            return true;
        }
        return Stream.of(item.studentName(), item.assignedByName(), item.revokedByName(), item.reason(),
                        item.revocationReason(), statusOf(item).searchWords())
                .filter(Objects::nonNull)
                .anyMatch(field -> field.toLowerCase(Locale.ROOT).contains(term.needle()));
    }

    // The requested column, empty values last either way, then the newest.
    private static Comparator<ModeratorAssignmentResponse> orderOf(final ModeratorListRequest request) {
        final boolean descending = request.direction() == ModeratorListRequest.Direction.DESC;
        final Comparator<ModeratorAssignmentResponse> byColumn = switch (request.sort()) {
            case ASSIGNED_AT -> by(ModeratorAssignmentResponse::assignedAt, descending);
            case STUDENT -> by(item -> lower(item.studentName()), descending);
            case ASSIGNED_BY -> by(item -> lower(item.assignedByName()), descending);
            case STATUS -> by(ModeratorHistoryFilter::statusOf, descending);
            case EXPIRES_AT -> by(ModeratorAssignmentResponse::expiresAt, descending);
            case REASON -> by(item -> lower(item.reason()), descending);
        };
        return byColumn.thenComparing(ModeratorAssignmentResponse::assignedAt, Comparator.reverseOrder());
    }

    private static <T extends Comparable<? super T>> Comparator<ModeratorAssignmentResponse> by(
            final Function<ModeratorAssignmentResponse, T> key, final boolean descending) {
        final Comparator<T> order = descending ? Comparator.reverseOrder() : Comparator.naturalOrder();
        return Comparator.comparing(key, Comparator.nullsLast(order));
    }

    private static String lower(final String text) {
        return text == null || text.isBlank() ? null : text.toLowerCase(Locale.ROOT);
    }
}
