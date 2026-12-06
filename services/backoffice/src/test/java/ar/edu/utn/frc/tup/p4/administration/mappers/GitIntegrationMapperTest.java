package ar.edu.utn.frc.tup.p4.administration.mappers;

import ar.edu.utn.frc.tup.p4.administration.dtos.gitintegration.GitIntegrationResponseDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.gitintegration.ResolvedGitIntegrationDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.gitintegration.VerifiedGitInstallationDto;
import ar.edu.utn.frc.tup.p4.administration.entities.GitIntegration;
import ar.edu.utn.frc.tup.p4.administration.entities.GitIntegrationStatus;
import ar.edu.utn.frc.tup.p4.administration.entities.GitProvider;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.modelmapper.ModelMapper;
import org.modelmapper.TypeMap;

import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Field by field proof of the ModelMapper mappings, so a new field cannot be
 * silently skipped by reflection.
 */
@Tag("unit")
@DisplayName("Unit tests for GitIntegrationMapper")
class GitIntegrationMapperTest {

    private static final Instant UPDATED_AT = Instant.parse("2026-10-24T15:00:00Z");
    /** Organization that owns the mapped integration. */
    private static final UUID ORGANIZATION_ID =
            UUID.fromString("11111111-1111-4111-8111-111111111111");

    private GitIntegrationMapper mapper;

    @BeforeEach
    void setUp() {
        mapper = new GitIntegrationMapper(new ModelMapper());
    }

    private GitIntegration integration() {
        return GitIntegration.builder()
                .organizationId(ORGANIZATION_ID)
                .provider(GitProvider.GITHUB)
                .organization("challenge-templates-dev")
                .apiBaseUrl("https://api.github.com")
                .installationId(12345678L)
                .enabled(true)
                .status(GitIntegrationStatus.ACTIVE)
                .updatedAt(UPDATED_AT)
                .build();
    }

    @Test
    @DisplayName("applyVerifiedInstallation copies organization and installation id")
    void applyVerifiedInstallation_verifiedDto_copiesCanonicalFields() {
        // GIVEN
        GitIntegration target = GitIntegration.builder()
                .organizationId(ORGANIZATION_ID)
                .provider(GitProvider.GITHUB)
                .organization("old")
                .apiBaseUrl("https://api.github.com")
                .installationId(1L)
                .enabled(false)
                .status(GitIntegrationStatus.DISABLED)
                .build();

        // WHEN
        mapper.applyVerifiedInstallation(target,
                new VerifiedGitInstallationDto(99L, "new-organization", "Organization"));

        // THEN
        assertEquals(99L, target.getInstallationId());
        assertEquals("new-organization", target.getOrganization());
        assertEquals(GitIntegrationStatus.DISABLED, target.getStatus());
        assertFalse(target.isEnabled());
    }

    @Test
    @DisplayName("A pre-existing type map is reused and still gets the id skip")
    void constructor_preExistingTypeMap_reusesItAndAddsIdSkip() {
        // GIVEN
        ModelMapper shared = new ModelMapper();
        TypeMap<VerifiedGitInstallationDto, GitIntegration> existing =
                shared.createTypeMap(VerifiedGitInstallationDto.class, GitIntegration.class);
        existing.addMappings(mapping -> mapping.skip(GitIntegration::setOrganization));

        // WHEN
        GitIntegrationMapper freshMapper = new GitIntegrationMapper(shared);

        // THEN
        TypeMap<VerifiedGitInstallationDto, GitIntegration> selected =
                shared.getTypeMap(VerifiedGitInstallationDto.class, GitIntegration.class);
        assertSame(existing, selected);
        assertTrue(selected.getMappings().stream()
                .anyMatch(mapping -> mapping.isSkipped()
                        && "id".equals(mapping.getLastDestinationProperty().getName())));
        GitIntegration target = new GitIntegration();
        UUID id = UUID.randomUUID();
        target.setId(id);
        target.setOrganization("old");
        freshMapper.applyVerifiedInstallation(target,
                new VerifiedGitInstallationDto(99L, "new-organization", "Organization"));
        assertEquals(id, target.getId());
        assertEquals(99L, target.getInstallationId());
        assertEquals("old", target.getOrganization());
    }

    @Test
    @DisplayName("Two mapper instances share the type map without losing the id skip")
    void constructor_twiceWithSameModelMapper_reusesTypeMapAndKeepsIdSkip() {
        // GIVEN
        ModelMapper shared = new ModelMapper();
        new GitIntegrationMapper(shared);
        GitIntegrationMapper second = new GitIntegrationMapper(shared);

        // WHEN
        GitIntegration target = new GitIntegration();
        UUID id = UUID.randomUUID();
        target.setId(id);
        second.applyVerifiedInstallation(target,
                new VerifiedGitInstallationDto(99L, "new-organization", "Organization"));

        // THEN
        assertEquals(id, target.getId());
        assertEquals(99L, target.getInstallationId());
        assertEquals("new-organization", target.getOrganization());
    }

    @Test
    @DisplayName("toResponse copies every field of the administrative view")
    void toResponse_integration_copiesEveryField() {
        // WHEN
        GitIntegrationResponseDto response = mapper.toResponse(integration());

        // THEN
        assertEquals(ORGANIZATION_ID, response.getOrganizationId());
        assertEquals("GITHUB", response.getProvider());
        assertEquals("challenge-templates-dev", response.getOrganization());
        assertEquals("https://api.github.com", response.getApiBaseUrl());
        assertEquals(12345678L, response.getInstallationId());
        assertTrue(response.isEnabled());
        assertEquals("ACTIVE", response.getStatus());
        assertEquals(UPDATED_AT, response.getUpdatedAt());
    }

    @Test
    @DisplayName("toResolved copies every field of the technical view")
    void toResolved_integration_copiesEveryField() {
        // WHEN
        ResolvedGitIntegrationDto response = mapper.toResolved(integration());

        // THEN
        assertEquals(ORGANIZATION_ID, response.getOrganizationId());
        assertEquals("GITHUB", response.getProvider());
        assertEquals("challenge-templates-dev", response.getOrganization());
        assertEquals("https://api.github.com", response.getApiBaseUrl());
        assertEquals(12345678L, response.getInstallationId());
    }
}
