package ar.edu.utn.frc.tup.p4.models;

/**
 * The bank operations that leave an audit entry (HU11 CA4).
 */
public enum AuditOperation {

    /** An item was created together with its first version. */
    CREATE,

    /** An item was edited, adding a new version. */
    UPDATE,

    /** An item was logically deleted. */
    DELETE
}
