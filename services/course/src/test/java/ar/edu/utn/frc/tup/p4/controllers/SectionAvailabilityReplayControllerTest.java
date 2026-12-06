package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.dtos.SectionAvailabilityReplayResponseDto;
import ar.edu.utn.frc.tup.p4.services.restrictions.SectionAvailabilityReplayService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.ResponseEntity;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SectionAvailabilityReplayControllerTest {

    @Mock
    private SectionAvailabilityReplayService service;

    private SectionAvailabilityReplayController controller;

    @BeforeEach
    void setUp() {
        controller = new SectionAvailabilityReplayController(service);
    }

    @Test
    void replayAllReturnsCount() {
        when(service.replayActiveSectionAvailabilities()).thenReturn(5);

        ResponseEntity<SectionAvailabilityReplayResponseDto> response = controller.replay(null);

        assertThat(response.getStatusCode().value()).isEqualTo(200);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().replayedSections()).isEqualTo(5);
        verify(service).replayActiveSectionAvailabilities();
    }

    @Test
    void replaySpecificCohortReturnsCount() {
        UUID cohortId = UUID.randomUUID();
        when(service.replayForCohort(cohortId)).thenReturn(2);

        ResponseEntity<SectionAvailabilityReplayResponseDto> response = controller.replay(cohortId);

        assertThat(response.getStatusCode().value()).isEqualTo(200);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().replayedSections()).isEqualTo(2);
        verify(service).replayForCohort(cohortId);
    }
}
