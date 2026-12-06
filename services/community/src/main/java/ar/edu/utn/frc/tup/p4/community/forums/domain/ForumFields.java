package ar.edu.utn.frc.tup.p4.community.forums.domain;

/**
 * Validated, editable forum columns as they will be written.
 * @param title title of 1 to 150 characters
 * @param description description, or null when absent
 * @param displayOrder non-negative position
 * @param archived whether the forum is read-only for participation
 */
public record ForumFields(String title, String description, int displayOrder, boolean archived) {
}
