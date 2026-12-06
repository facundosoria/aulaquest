package ar.edu.utn.frc.tup.p4.services.content;

import ar.edu.utn.frc.tup.p4.entities.CourseContent;

/**
 * Result of publishing content.
 *
 * @param content the content that was registered
 * @param upload where to upload the bytes; {@code null} for a link or video
 */
public record CreatedContent(CourseContent content, ContentUpload upload) {
}
