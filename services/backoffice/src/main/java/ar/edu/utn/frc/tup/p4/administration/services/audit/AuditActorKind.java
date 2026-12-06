package ar.edu.utn.frc.tup.p4.administration.services.audit;

import org.springframework.util.StringUtils;

/** Identifies the origin of an administrative action. */
public enum AuditActorKind {

    /** An identified person. */
    PERSON,

    /** An explicitly identified service principal. */
    SERVICE,

    /** A background action without a person. */
    SYSTEM;

    /** Classifies a legacy identifier; services must be classified explicitly.
     * @param actorId legacy identifier, or the SYSTEM marker
     * @return SYSTEM for missing or system identifiers, otherwise PERSON
     */
    public static AuditActorKind fromActorId(String actorId) {
        if (!StringUtils.hasText(actorId) || SYSTEM.name().equalsIgnoreCase(actorId.trim())) {
            return SYSTEM;
        }
        return PERSON;
    }
}
