package ar.edu.utn.frc.tup.p4.mappers;

import ar.edu.utn.frc.tup.p4.dtos.CourseCohortGitConfigResponseDto;
import ar.edu.utn.frc.tup.p4.entities.CohortStatus;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.entities.CourseIntegration;
import lombok.NoArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * Mapper to transform {@link CourseIntegration} entities and configurations
 * into {@link CourseCohortGitConfigResponseDto} response objects.
 */
@Component
@NoArgsConstructor
public class CourseGitConfigMapper {

    /**
     * Maps an integration and cohort to the Git config response DTO.
     *
     * @param cohort cohort entity
     * @param integration integration entity
     * @param apiBaseUrl resolved API base URL
     * @return response DTO
     */
    public CourseCohortGitConfigResponseDto toDto(
            CourseCohort cohort, CourseIntegration integration, String apiBaseUrl) {
        if (integration == null) {
            return null;
        }
        boolean hasOrg = StringUtils.hasText(integration.getOrganizationName());
        boolean configured = integration.isActive() && hasOrg;
        boolean enabled = cohort != null && cohort.isActive()
                && cohort.getStatus() != CohortStatus.ARCHIVED && configured;

        return new CourseCohortGitConfigResponseDto()
                .provider(integration.getProviderType())
                .organization(hasOrg ? integration.getOrganizationName() : null)
                .configured(configured)
                .enabled(enabled)
                .apiBaseUrl(apiBaseUrl);
    }
}
