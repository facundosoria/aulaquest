package ar.edu.utn.frc.tup.p4.challenges.model;

import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeDifficulty;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.VersionedField;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.XpSemantics;
import ar.edu.utn.frc.tup.p4.shared.error.ValidationException;
import com.fasterxml.jackson.annotation.JsonIgnore;
import java.time.LocalDateTime;
import java.util.EnumSet;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Immutable academic values compared when editing a challenge. The deadline
 * caps every attempt; obligatoriness arrives per attempt from Roadmap.
 * @param title challenge title
 * @param description statement, including historical absent values
 * @param difficulty academic difficulty
 * @param retries allowed retries
 * @param approvalThreshold minimum passing grade
 * @param contentReference material reference, absent before confirmation
 * @param dueDate optional deadline that caps every attempt
 * @param settings configurable behavior of the version, normalized (G09-HU37)
 * @param xpSemantics how this version interprets its configured experience; historical versions read FLAT
 */
@SuppressWarnings("PMD.CommentSize") // Checkstyle requires a tag for each record component.
public record AcademicDefinition(
        String title,
        String description,
        ChallengeDifficulty difficulty,
        Integer retries,
        Integer approvalThreshold,
        String contentReference,
        LocalDateTime dueDate,
        ChallengeSettings settings,
        XpSemantics xpSemantics) {

    /** Any tag in a title: a title is read as text and never rendered as markup. */
    private static final Pattern TITLE_TAG = Pattern.compile("<[^>]*>");

    /** A script or style block: its inner text is code, so it goes away with its tags. */
    private static final Pattern SCRIPT_STYLE_BLOCK =
            Pattern.compile("<(script|style)[^>]*>.*?</\\1>", Pattern.CASE_INSENSITIVE | Pattern.DOTALL);

    /** Replaces only the material reference.
     * @param reference confirmed material reference
     * @return definition retaining all other academic fields
     */
    public AcademicDefinition withContentReference(String reference) {
        return new AcademicDefinition(title, description, difficulty, retries, approvalThreshold, reference,
                dueDate, settings, xpSemantics);
    }

    /** Identifies definitions still awaiting material or a title: neither may be missing on a
     * published challenge, so the copy of a legacy title that was only markup waits for a
     * retitle before it can be published.
     * Derived, so snapshots keep only the record components and round-trip cleanly.
     * @return whether the material reference or the title is absent or blank
     */
    @JsonIgnore
    public boolean isIncomplete() {
        return contentReference == null || contentReference.isBlank()
                || title == null || title.isBlank();
    }

    /** Computes academic changes without normalizing stored values.
     * @param previous definition before this edit
     * @return changed fields; blank optional text compares equal to absence
     */
    public Set<VersionedField> changesFrom(AcademicDefinition previous) {
        Set<VersionedField> changed = EnumSet.noneOf(VersionedField.class);
        recordChange(changed, VersionedField.TITLE, previous.title(), title);
        recordChange(changed, VersionedField.DESCRIPTION, optionalText(previous.description()), optionalText(description));
        recordChange(changed, VersionedField.DIFFICULTY, previous.difficulty(), difficulty);
        recordChange(changed, VersionedField.RETRIES, previous.retries(), retries);
        recordChange(changed, VersionedField.APPROVAL_THRESHOLD, previous.approvalThreshold(), approvalThreshold);
        recordChange(changed, VersionedField.DUE_DATE, previous.dueDate(), dueDate);
        recordChange(changed, VersionedField.CONTENT_REFERENCE,
                optionalText(previous.contentReference()), optionalText(contentReference));
        recordChange(changed, VersionedField.XP_SEMANTICS,
                XpSemantics.fromStored(previous.xpSemantics()), XpSemantics.fromStored(xpSemantics));
        settings.collectChanges(previous.settings(), changed);
        return changed;
    }

    private static void recordChange(Set<VersionedField> changed, VersionedField field, Object before, Object after) {
        if (!Objects.equals(before, after)) {
            changed.add(field);
        }
    }

    private static String optionalText(String value) {
        return value == null || value.isBlank() ? null : value;
    }

    /**
     * Plain title of a proposal: markup typed into a title is dropped before it reaches the
     * catalog, the marketplace or an export, none of which render it. Script and style blocks
     * go with their content, each tag leaves a space so adjacent words never join, and
     * repeated whitespace collapses; a title that was only markup is rejected instead of
     * being stored empty.
     *
     * @param raw title as the client sent it
     * @return the title without markup
     */
    public static String plainTitle(String raw) {
        String plain = raw == null ? "" : withoutMarkup(raw);
        if (plain.isBlank()) {
            throw ValidationException.required("title must contain non-markup text", "title");
        }
        return plain;
    }

    /**
     * Copy-time counterpart of {@link #plainTitle(String)}: the same stripping, without
     * rejecting anything — a copy carries content from the catalog, it does not re-validate
     * it, and a legacy title must never break the copy. A title that ends up blank is kept
     * blank so the professor can retitle the draft.
     *
     * @param raw title of the published version being copied
     * @return the title without markup, or the blank title as it is
     */
    public static String plainTitleForCopy(String raw) {
        return raw == null ? null : withoutMarkup(raw);
    }

    private static String withoutMarkup(String raw) {
        String withoutBlocks = SCRIPT_STYLE_BLOCK.matcher(raw).replaceAll(" ");
        return TITLE_TAG.matcher(withoutBlocks).replaceAll(" ")
                .replaceAll("\\s+", " ").trim();
    }
}
