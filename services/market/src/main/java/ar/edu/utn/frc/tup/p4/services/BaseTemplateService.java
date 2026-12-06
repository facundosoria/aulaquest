package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.dtos.templates.BaseTemplateDto;

import java.util.List;

/**
 * Service interface for querying the platform-wide base templates.
 */
public interface BaseTemplateService {

    /**
     * Retrieves the base templates currently offered to professors, with
     * their configurable parameters and a typical configuration.
     *
     * @return list of active base templates
     */
    List<BaseTemplateDto> getActiveTemplates();
}
