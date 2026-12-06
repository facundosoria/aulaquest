package ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.persistence;

import lombok.AllArgsConstructor;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.util.UUID;

/**
 * Composite identity of an immutable version ref, change or candidate row.
 */
@Getter
@NoArgsConstructor
@AllArgsConstructor
@EqualsAndHashCode
public final class TemplateVersionRefKey implements Serializable {
    /** Serialization version of the composite key. */
    private static final long serialVersionUID = 1L;
    /** Version that owns the row. */
    private UUID versionId;
    /** Bounded digest of the complete ref name. */
    private String refKey;
}
