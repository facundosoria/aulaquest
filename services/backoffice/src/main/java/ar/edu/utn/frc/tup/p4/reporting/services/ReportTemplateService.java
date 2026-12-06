package ar.edu.utn.frc.tup.p4.reporting.services;

import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportTemplateDto;

import java.util.List;

// A template is private to its owner, the ADMIN included: every operation is
// bound to the caller, and the template of someone else answers 404 (a
// ResponseStatusException) as if it did not exist. A course the caller may
// not use is denied with an AccessDeniedException (403).
/**
 * Use case of the saved templates of US-15.
 */
public interface ReportTemplateService {

    /**
     * Lists the templates of the caller, favorites first and then by name.
     * A template whose stored definition cannot be read is left out.
     *
     * @param ownerId the caller
     * @return their templates only
     */
    List<ReportTemplateDto> list(String ownerId);

    // The course is authorized before anything is stored. Throws
    // IllegalArgumentException when the template and its configuration name
    // different courses.
    /**
     * Saves a template for the caller, who becomes its owner.
     *
     * @param ownerId the caller
     * @param request the template; its id is ignored
     * @return the saved template, with its id
     */
    ReportTemplateDto create(String ownerId, ReportTemplateDto request);

    // The new course is authorized first, as when saving.
    /**
     * Replaces a template of the caller.
     *
     * @param ownerId the caller
     * @param id template identifier
     * @param request the new definition
     * @return the replaced template
     */
    ReportTemplateDto update(String ownerId, Long id, ReportTemplateDto request);

    // The course is not checked: the owner can clean up the templates of the
    // courses they no longer teach.
    /**
     * Deletes a template of the caller.
     *
     * @param ownerId the caller
     * @param id template identifier
     */
    void delete(String ownerId, Long id);

    /**
     * Marks or unmarks a template of the caller as favorite.
     *
     * @param ownerId the caller
     * @param id template identifier
     * @param favorite the new value of the flag
     * @return the updated template
     */
    ReportTemplateDto updateFavorite(String ownerId, Long id, boolean favorite);
}
