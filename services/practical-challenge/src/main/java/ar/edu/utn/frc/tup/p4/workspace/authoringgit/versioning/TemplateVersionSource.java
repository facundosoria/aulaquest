package ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning;

/**
 * Where a template version came from.
 */
@SuppressWarnings("PMD.CommentSize")
public enum TemplateVersionSource {

    /** The first full map observed before the first authored write, or an external drift. */
    BASELINE,

    /** Web authoring through the practical challenge editor. */
    WEB,

    /** Teacher Smart HTTP Git proxy. */
    GIT,

    /** One-off administrative migration of an unpublished composition. */
    MIGRATION
}
