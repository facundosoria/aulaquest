package ar.edu.utn.frc.tup.p4.administration.services;

import ar.edu.utn.frc.tup.p4.administration.dtos.parameters.ParameterDefinitionRequestDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.parameters.ParameterDefinitionResponseDto;

import java.util.List;

/**
 * Service managing the parameter definitions catalog (SL-02).
 */
public interface ParameterDefinitionService {

    /**
     * Registers a new definition in the catalog and syncs global_parameter.
     *
     * @param request creation request data
     * @param actorId identifier of the administrator registering the definition
     * @return created parameter definition response DTO
     */
    ParameterDefinitionResponseDto createDefinition(ParameterDefinitionRequestDto request, String actorId);

    /**
     * Retrieves all parameter definitions in the catalog.
     *
     * @return list of parameter definitions
     */
    List<ParameterDefinitionResponseDto> getAllDefinitions();

    /**
     * Retrieves a single parameter definition by its key.
     *
     * @param paramKey parameter identifier
     * @return parameter definition response DTO
     */
    ParameterDefinitionResponseDto getDefinitionByKey(String paramKey);
}
