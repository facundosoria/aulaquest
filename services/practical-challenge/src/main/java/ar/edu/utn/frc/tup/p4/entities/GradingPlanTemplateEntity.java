package ar.edu.utn.frc.tup.p4.entities;

import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

/**
 * A professor's private, reusable grading plan document. Nothing references it: applying a template copies
 * its document into the editor, so it can be renamed, rewritten or deleted without touching any plan version.
 */
@Entity
@Table(name = "grading_plan_templates")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@SuppressWarnings("PMD.CommentSize")
public class GradingPlanTemplateEntity {
    /** Longest display name. */
    public static final int NAME_LENGTH = 100;
    /** Longest professor identifier, as in the other professor-owned columns. */
    private static final int OWNER_LENGTH = 255;
    /** Widest language name column. */
    private static final int LANGUAGE_LENGTH = 32;

    /** Stable identity. */
    @Id
    @Column(name = "template_id", updatable = false)
    private UUID id;
    /** Authenticated professor that owns it; nobody else can read or change it. */
    @Column(name = "owner_professor_id", nullable = false, updatable = false, length = OWNER_LENGTH)
    private String ownerProfessorId;
    /** Trimmed display name, unique per professor ignoring case. */
    @Column(name = "name", nullable = false, length = NAME_LENGTH)
    private String name;
    /** Language of the stored document, kept apart to filter without parsing. */
    @Enumerated(EnumType.STRING)
    @Column(name = "language", nullable = false, length = LANGUAGE_LENGTH)
    private ProgrammingLanguage language;
    /** Normalized plan document, as JSON text. */
    @Column(name = "document_content", nullable = false, columnDefinition = "text")
    private String documentContent;
    /** Creation instant. */
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;
    /** Last rename or rewrite instant. */
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    /**
     * Creates a template.
     * @param owner authenticated professor
     * @param displayName trimmed name
     * @param documentLanguage language of the document
     * @param content normalized document JSON
     */
    public GradingPlanTemplateEntity(String owner, String displayName, ProgrammingLanguage documentLanguage,
                                     String content) {
        id = UUID.randomUUID();
        ownerProfessorId = owner;
        name = displayName;
        language = documentLanguage;
        documentContent = content;
        createdAt = Instant.now().truncatedTo(ChronoUnit.MICROS);
        updatedAt = createdAt;
    }

    /**
     * Renames and rewrites the template in place.
     * @param displayName trimmed name
     * @param documentLanguage language of the document
     * @param content normalized document JSON
     */
    public void replace(String displayName, ProgrammingLanguage documentLanguage, String content) {
        name = displayName;
        language = documentLanguage;
        documentContent = content;
        Instant now = Instant.now().truncatedTo(ChronoUnit.MICROS);
        updatedAt = now.isAfter(updatedAt) ? now : updatedAt.plus(1, ChronoUnit.MICROS);
    }
}
