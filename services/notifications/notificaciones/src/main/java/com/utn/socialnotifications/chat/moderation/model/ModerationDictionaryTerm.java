package com.utn.socialnotifications.chat.moderation.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import java.time.OffsetDateTime;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * JPA Entity representing a term or regex pattern in the moderation dictionary.
 */
@Entity
@Table(name = "chat_moderation_dictionary")
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ModerationDictionaryTerm {

    /**
     * Unique identifier for the dictionary term.
     */
    @Id
    @Column(name = "term_id", updatable = false, nullable = false)
    private UUID termId;

    /**
     * The prohibited term or regex string.
     */
    @Column(name = "term", nullable = false, unique = true)
    private String term;

    /**
     * Category of the term (EXPLICIT or SUSPECT).
     */
    @Enumerated(EnumType.STRING)
    @Column(name = "category", nullable = false)
    private TermCategory category;

    /**
     * Flag indicating if the term is a regular expression.
     */
    @Column(name = "is_regex", nullable = false)
    private boolean isRegex;

    /**
     * Version of the pattern catalog.
     */
    @Column(name = "pattern_version", nullable = false)
    private String patternVersion;

    /**
     * Creation timestamp in UTC.
     */
    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    /**
     * Last update timestamp in UTC.
     */
    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt;

    /**
     * Lifecycle callback executed before entity persistence.
     */
    @PrePersist
    protected final void onCreate() {
        if (termId == null) {
            termId = UUID.randomUUID();
        }
        if (patternVersion == null) {
            patternVersion = "v1.0.0";
        }
        createdAt = OffsetDateTime.now();
        updatedAt = createdAt;
    }

    /**
     * Lifecycle callback executed before entity update.
     */
    @PreUpdate
    protected final void onUpdate() {
        updatedAt = OffsetDateTime.now();
    }
}
