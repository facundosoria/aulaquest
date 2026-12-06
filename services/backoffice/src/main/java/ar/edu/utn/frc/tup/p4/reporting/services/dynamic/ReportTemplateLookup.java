package ar.edu.utn.frc.tup.p4.reporting.services.dynamic;

import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportConfigDto;

import java.util.Optional;

/**
 * Port the engine reads a saved template through (US-15). The template
 * store implements it; while the context has none, templates cannot run.
 */
public interface ReportTemplateLookup {

    /**
     * Finds the definition of a template, only when the caller owns it.
     *
     * @param templateId identifier of the template
     * @param ownerId user id of the caller
     * @return the saved definition, or empty when missing or not owned
     */
    Optional<ReportConfigDto> findOwnedConfig(long templateId, String ownerId);
}
