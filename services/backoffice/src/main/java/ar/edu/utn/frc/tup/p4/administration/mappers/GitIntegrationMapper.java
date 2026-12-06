package ar.edu.utn.frc.tup.p4.administration.mappers;

import ar.edu.utn.frc.tup.p4.administration.dtos.gitintegration.GitIntegrationResponseDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.gitintegration.ResolvedGitIntegrationDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.gitintegration.VerifiedGitInstallationDto;
import ar.edu.utn.frc.tup.p4.administration.entities.GitIntegration;
import org.modelmapper.ModelMapper;
import org.modelmapper.TypeMap;
import org.springframework.stereotype.Component;

/**
 * Maps the organization integration and the verified installation with the single
 * ModelMapper bean of the application. Enum to wire string conversions are
 * declared explicitly so a new field cannot be silently skipped.
 */
@Component
public class GitIntegrationMapper {

    /** Shared mapper. */
    private final ModelMapper modelMapper;

    /**
     * Creates the mapper and registers its explicit conversions.
     * @param sharedModelMapper shared ModelMapper bean
     */
    public GitIntegrationMapper(ModelMapper sharedModelMapper) {
        this.modelMapper = sharedModelMapper;
        TypeMap<VerifiedGitInstallationDto, GitIntegration> typeMap =
                sharedModelMapper.getTypeMap(VerifiedGitInstallationDto.class, GitIntegration.class);
        if (typeMap == null) {
            typeMap = sharedModelMapper.createTypeMap(VerifiedGitInstallationDto.class, GitIntegration.class);
        }
        boolean idAlreadySkipped = typeMap.getMappings().stream()
                .anyMatch(mapping -> mapping.isSkipped()
                        && "id".equals(mapping.getLastDestinationProperty().getName()));
        if (!idAlreadySkipped) {
            typeMap.addMappings(mapping -> mapping.skip(GitIntegration::setId));
        }
    }

    /**
     * Copies the verified organization and installation id into the entity.
     * @param target integration to update
     * @param source verified installation
     */
    public void applyVerifiedInstallation(GitIntegration target, VerifiedGitInstallationDto source) {
        modelMapper.map(source, target);
    }

    /**
     * Maps the administrative view.
     * @param source integration
     * @return administrative DTO
     */
    public GitIntegrationResponseDto toResponse(GitIntegration source) {
        GitIntegrationResponseDto response = modelMapper.map(source, GitIntegrationResponseDto.class);
        response.setProvider(source.getProvider().name());
        response.setStatus(source.getStatus().name());
        return response;
    }

    /**
     * Maps the technical view for Practicos.
     * @param source integration
     * @return resolved DTO
     */
    public ResolvedGitIntegrationDto toResolved(GitIntegration source) {
        ResolvedGitIntegrationDto response = modelMapper.map(source, ResolvedGitIntegrationDto.class);
        response.setProvider(source.getProvider().name());
        return response;
    }
}
