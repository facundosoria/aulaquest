package ar.edu.utn.frc.tup.p4.administration.services.impl;

import ar.edu.utn.frc.tup.p4.reporting.services.ExportNameResolver;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** Verifies the audit reuses the existing organization-scoped directory port. */
@Tag("unit")
@ExtendWith(MockitoExtension.class)
class AuditActorNameLookupTest {

    @Mock
    private ExportNameResolver nameResolver;

    @InjectMocks
    private AuditActorNameLookup lookup;

    @Test
    @DisplayName("Distinct actors are delegated once with the requested organization")
    void namesOf_repeatedAndBlankActors_reusesDirectoryPort() {
        // GIVEN
        UUID organizationId = UUID.randomUUID();
        Map<String, String> names = Map.of("actor", "A Person");
        when(nameResolver.studentNames(List.of("actor"), organizationId)).thenReturn(names);
        // WHEN
        Map<String, String> result = lookup.namesOf(Arrays.asList("actor", "actor", " ", null), organizationId);
        // THEN
        assertThat(result).isSameAs(names);
        verify(nameResolver).studentNames(List.of("actor"), organizationId);
    }

    @Test
    @DisplayName("No actors skip the directory lookup")
    void namesOf_emptyActors_skipsDirectory() {
        // GIVEN / WHEN
        Map<String, String> names = lookup.namesOf(List.of(), UUID.randomUUID());
        // THEN
        assertThat(names).isEmpty();
        verifyNoInteractions(nameResolver);
    }

    @Test
    @DisplayName("Disabled or unavailable directory names remain unresolved without fabricating names")
    void namesOf_noDirectoryNames_returnsEmptyNames() {
        // GIVEN
        UUID organizationId = UUID.randomUUID();
        when(nameResolver.studentNames(List.of("actor"), organizationId)).thenReturn(Map.of());
        // WHEN
        Map<String, String> names = lookup.namesOf(List.of("actor"), organizationId);
        // THEN
        assertThat(names).isEmpty();
    }
}
