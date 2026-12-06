package ar.edu.utn.frc.tup.p4.services.material;

import ar.edu.utn.frc.tup.p4.entities.ActivityType;

import java.time.Instant;
import java.util.UUID;

// One activity or material of a section, ready to be serialized for a service
// consumer. The access URL and its expiry are only set for published material
// that has a downloadable resource. Line comments: a Javadoc would need eight
// @param tags, too long for PMD.
public record CourseMaterialItem(
        // Stable identifier of the activity or file.
        UUID id,
        // Title to show to the consumer.
        String title,
        // Catalog type of the item.
        ActivityType type,
        // Publication state of the item.
        MaterialPublicationStatus publicationStatus,
        // Signed URL to read the resource, or null.
        String accessUrl,
        // Expiration of the signed URL, or null.
        Instant accessUrlExpiresAt,
        // Position of the item inside its section, or null.
        Integer orderIndex,
        // Identifier of the section the item belongs to.
        UUID courseSectionId) {
}
