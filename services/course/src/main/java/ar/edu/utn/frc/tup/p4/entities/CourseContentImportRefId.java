package ar.edu.utn.frc.tup.p4.entities;

import java.io.Serializable;
import java.util.UUID;

/**
 * Composite key of {@link CourseContentImportRef}.
 *
 * @param importId course import identifier
 * @param materialRef material reference
 */
public record CourseContentImportRefId(UUID importId, String materialRef) implements Serializable {
}
