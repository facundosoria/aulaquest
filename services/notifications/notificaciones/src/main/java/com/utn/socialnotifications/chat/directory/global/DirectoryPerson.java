package com.utn.socialnotifications.chat.directory.global;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.Locale;
import java.util.UUID;

/**
 * Local copy of one person of the global chat directory.
 *
 * <p>tpi-users owns the data: the row is written only from its answers (reconciliation and
 * {@code users.events}). The search and sort columns are derived from the names here, so they never
 * drift from them.</p>
 */
@Entity
@Table(name = "chat_directory_person")
@SuppressWarnings("PMD.CommentSize")
public class DirectoryPerson {

    /** Account state Users reports for an account that can use the platform. */
    public static final String ACTIVE = "ACTIVE";

    /** State this service sets when Users stops reporting the account as active. */
    public static final String INACTIVE = "INACTIVE";

    /** Name column length. */
    private static final int NAME_LENGTH = 200;

    /** Derived text column length: two names and a space. */
    private static final int TEXT_LENGTH = 401;

    /** Role and state column length. */
    private static final int CODE_LENGTH = 30;

    /** User identifier, the same as in Users. */
    @Id
    @Column(name = "user_id", nullable = false, updatable = false)
    private UUID userId;

    /** Given names. */
    @Column(name = "first_names", length = NAME_LENGTH)
    private String firstNames;

    /** Family names. */
    @Column(name = "last_names", length = NAME_LENGTH)
    private String lastNames;

    /** Normalized "first last", matched by the search. */
    @Column(name = "search_text", nullable = false, length = TEXT_LENGTH)
    private String searchText;

    /** Normalized "last first", the list order. */
    @Column(name = "sort_name", nullable = false, length = TEXT_LENGTH)
    private String sortName;

    /** Platform role, upper case. */
    @Column(name = "role", nullable = false, length = CODE_LENGTH)
    private String role;

    /** Account state, upper case. */
    @Column(name = "account_status", nullable = false, length = CODE_LENGTH)
    private String accountStatus;

    /** Last time Users confirmed the row. */
    @Column(name = "synced_at", nullable = false)
    private Instant syncedAt;

    /**
     * Required by JPA.
     */
    protected DirectoryPerson() {
        // Required by JPA.
    }

    /**
     * Creates the row of a person Users just reported.
     *
     * @param id user identifier.
     */
    public DirectoryPerson(final UUID id) {
        this.userId = id;
    }

    /**
     * Copies what Users reports about the person.
     *
     * @param first given names.
     * @param last family names.
     * @param userRole platform role.
     * @param status account state.
     * @param confirmedAt moment Users answered.
     */
    public void apply(final String first, final String last, final String userRole, final String status,
                      final Instant confirmedAt) {
        this.firstNames = trimToNull(first);
        this.lastNames = trimToNull(last);
        this.searchText = SearchText.normalize(join(firstNames, lastNames));
        this.sortName = SearchText.normalize(join(lastNames, firstNames));
        this.role = code(userRole);
        this.accountStatus = code(status);
        this.syncedAt = confirmedAt;
    }

    /**
     * Marks the account as no longer active, keeping the rest of the row.
     *
     * @param at moment the deactivation was learned.
     */
    public void deactivate(final Instant at) {
        this.accountStatus = INACTIVE;
        this.syncedAt = at;
    }

    /**
     * Full name as the directory shows it.
     *
     * @return given and family names, or {@code null} when Users had neither.
     */
    public String fullName() {
        return trimToNull(join(firstNames, lastNames));
    }

    /**
     * Returns the user identifier.
     *
     * @return the user identifier.
     */
    public UUID getUserId() {
        return userId;
    }

    /**
     * Returns the given names.
     *
     * @return the given names, possibly {@code null}.
     */
    public String getFirstNames() {
        return firstNames;
    }

    /**
     * Returns the family names.
     *
     * @return the family names, possibly {@code null}.
     */
    public String getLastNames() {
        return lastNames;
    }

    /**
     * Returns the platform role.
     *
     * @return the role, upper case.
     */
    public String getRole() {
        return role;
    }

    /**
     * Returns the account state.
     *
     * @return the state, upper case.
     */
    public String getAccountStatus() {
        return accountStatus;
    }

    /**
     * Returns the last confirmation.
     *
     * @return when Users last confirmed the row.
     */
    public Instant getSyncedAt() {
        return syncedAt;
    }

    private static String join(final String first, final String second) {
        return (first == null ? "" : first) + " " + (second == null ? "" : second);
    }

    private static String code(final String value) {
        final String trimmed = trimToNull(value);
        return trimmed == null ? "UNKNOWN" : trimmed.toUpperCase(Locale.ROOT);
    }

    private static String trimToNull(final String value) {
        if (value == null) {
            return null;
        }
        final String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
