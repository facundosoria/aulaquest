package ar.edu.utn.frc.tup.p4.services.institution;

import ar.edu.utn.frc.tup.p4.dtos.InstitutionResponseDto;
import ar.edu.utn.frc.tup.p4.entities.Institution;
import ar.edu.utn.frc.tup.p4.repositories.InstitutionRepository;
import ar.edu.utn.frc.tup.p4.services.institution.InstitutionService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class InstitutionServiceTest {

    private static final UUID INSTITUTION_ID = UUID.fromString("00000000-0000-0000-0000-000000000001");

    @Mock
    private InstitutionRepository institutionRepository;

    @Test
    void getsAnActiveInstitutionByTrimmedName() {
        Institution institution = mock(Institution.class);
        when(institution.getId()).thenReturn(INSTITUTION_ID);
        when(institution.getName()).thenReturn("UTN");
        when(institutionRepository.findByNameAndActiveTrue("UTN")).thenReturn(Optional.of(institution));
        InstitutionService institutionService = new InstitutionService(institutionRepository);

        InstitutionResponseDto response = institutionService.getByName("  UTN  ");

        assertEquals(INSTITUTION_ID, response.getId());
        assertEquals("UTN", response.getName());
        verify(institutionRepository).findByNameAndActiveTrue("UTN");
    }

    @Test
    void rejectsABlankNameWithoutAccessingPersistence() {
        InstitutionService institutionService = new InstitutionService(institutionRepository);

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class, () -> institutionService.getByName(" "));

        assertEquals(HttpStatus.BAD_REQUEST, exception.getStatusCode());
        verifyNoInteractions(institutionRepository);
    }

    @Test
    void rejectsAnUnknownOrInactiveInstitution() {
        when(institutionRepository.findByNameAndActiveTrue("UTN")).thenReturn(Optional.empty());
        InstitutionService institutionService = new InstitutionService(institutionRepository);

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class, () -> institutionService.getByName("UTN"));

        assertEquals(HttpStatus.NOT_FOUND, exception.getStatusCode());
    }
}
