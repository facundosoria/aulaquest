package ar.edu.utn.frc.tup.p4.reporting.dtos.ingestion;

/**
 * Whether an ingested event belongs to one course or to the whole platform
 * (HU21, S3-19). The front names PLATFORM "Plataforma / Global".
 */
public enum IngestionScope {

    /** The event carries the course (cohort) it happened in. */
    COURSE,

    /** The event carries no course: it is about the platform as a whole. */
    PLATFORM
}
