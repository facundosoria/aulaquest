package ar.edu.utn.frc.tup.p4.clients;

import ar.edu.utn.frc.tup.p4.dtos.external.UserDirectoryPageDto;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Asks users-service which accounts of an organization match a name. Same way in as
 * {@link UsersProfileClient}: always through the gateway, with a service token. The search
 * by name only widens a listing, so any failure here answers empty and never stops it.
 */
@SuppressWarnings("PMD.CommentSize")
@Component
public class UsersDirectoryClient {

    /** Logger instance for external client calls. */
    private static final Logger LOGGER = LoggerFactory.getLogger(UsersDirectoryClient.class);

    /** Catalogue scope that allows searching the directory. */
    private static final String DIRECTORY_SCOPE = "users.directory.search";

    /** Shortest term the directory accepts. */
    private static final int MIN_TERM_LENGTH = 2;

    /** Longest term the directory accepts. */
    private static final int MAX_TERM_LENGTH = 100;

    /** Most words the directory accepts in a term. */
    private static final int MAX_TERM_WORDS = 4;

    /** Largest page the directory serves. */
    private static final int PAGE_SIZE = 50;

    /** Pages read per search; a term matching more accounts is cut here. */
    private static final int MAX_PAGES = 4;

    /** Client pointed at the gateway. */
    private final RestClient http;

    /** Service tokens, one per scope. */
    private final ar.edu.utn.frc.tup.p4.authz.ServiceTokenProvider tokens;

    /**
     * Creates the client.
     *
     * @param gatewayRestClient client whose base URL is the gateway
     * @param serviceTokens service token provider
     */
    public UsersDirectoryClient(RestClient gatewayRestClient,
            ar.edu.utn.frc.tup.p4.authz.ServiceTokenProvider serviceTokens) {
        this.http = gatewayRestClient;
        this.tokens = serviceTokens;
    }

    /**
     * Accounts whose name matched a search.
     *
     * @param emails lowercase login emails of the accounts
     * @param userIds ids of the accounts
     */
    public record Matches(List<String> emails, List<UUID> userIds) {

        /** No account matched, or the search did not run. */
        public static final Matches NONE = new Matches(List.of(), List.of());
    }

    /**
     * Lists the emails of the active accounts whose name matches the term.
     *
     * @param term words typed by the caller; each one is matched as the start of a name
     * @param organizationId organization the accounts must belong to
     * @return lowercase emails, empty when the term is not searchable or Users did not answer
     */
    public List<String> searchEmails(String term, UUID organizationId) {
        return search(term, organizationId).emails();
    }

    /**
     * Lists the emails and the ids of the active accounts whose name matches the term.
     *
     * @param term words typed by the caller; each one is matched as the start of a name
     * @param organizationId organization the accounts must belong to
     * @return the matching accounts, none when the term is not searchable or Users did not answer
     */
    public Matches search(String term, UUID organizationId) {
        String query = term == null ? "" : term.trim();
        if (organizationId == null || !isSearchable(query)) {
            return Matches.NONE;
        }
        Set<String> emails = new LinkedHashSet<>();
        Set<UUID> userIds = new LinkedHashSet<>();
        try {
            String token = tokens.token("users-service", List.of(DIRECTORY_SCOPE), null, organizationId);
            for (int page = 0; page < MAX_PAGES; page++) {
                UserDirectoryPageDto result = fetchPage(query, page, organizationId, token);
                if (result == null || result.content() == null) {
                    break;
                }
                collect(result, emails, userIds);
                if (result.totalPages() == null || page + 1 >= result.totalPages()) {
                    break;
                }
            }
        } catch (RuntimeException ex) {
            LOGGER.warn("Directory search unavailable, the name is not searched: {}", ex.getMessage());
        }
        return new Matches(List.copyOf(emails), List.copyOf(userIds));
    }

    private boolean isSearchable(String query) {
        return query.length() >= MIN_TERM_LENGTH
                && query.length() <= MAX_TERM_LENGTH
                && query.split("\\s+").length <= MAX_TERM_WORDS;
    }

    private UserDirectoryPageDto fetchPage(String query, int page, UUID organizationId, String token) {
        return http.get()
                .uri("/api/users/search?q={q}&page={page}&size={size}&organization_id={org}",
                        query, page, PAGE_SIZE, organizationId)
                .header("Authorization", "Bearer " + token)
                .retrieve()
                .body(UserDirectoryPageDto.class);
    }

    private void collect(UserDirectoryPageDto result, Set<String> emails, Set<UUID> userIds) {
        for (UserDirectoryPageDto.Entry entry : result.content()) {
            if (entry == null) {
                continue;
            }
            if (entry.email() != null && !entry.email().isBlank()) {
                emails.add(entry.email().trim().toLowerCase(Locale.ROOT));
            }
            parseId(entry.userId()).ifPresent(userIds::add);
        }
    }

    private static Optional<UUID> parseId(String value) {
        if (value == null || value.isBlank()) {
            return Optional.empty();
        }
        try {
            return Optional.of(UUID.fromString(value.trim()));
        } catch (IllegalArgumentException malformed) {
            return Optional.empty();
        }
    }
}
