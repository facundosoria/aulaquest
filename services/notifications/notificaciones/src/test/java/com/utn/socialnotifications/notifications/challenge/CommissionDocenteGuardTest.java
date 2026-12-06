package com.utn.socialnotifications.notifications.challenge;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.utn.socialnotifications.common.web.ApiException;
import com.utn.socialnotifications.notifications.iagovernance.model.CourseIaCalibration;
import com.utn.socialnotifications.notifications.iagovernance.repository.CourseIaCalibrationRepository;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class CommissionDocenteGuardTest {

    private final CourseIaCalibrationRepository calibrations = mock(CourseIaCalibrationRepository.class);
    private final CommissionDocenteGuard guard = new CommissionDocenteGuard(calibrations);

    @Test
    void missingProjectionIsNotTheSameErrorAsTheWrongDocente() {
        UUID comisionId = UUID.randomUUID();
        UUID docenteId = UUID.randomUUID();
        when(calibrations.findById(comisionId)).thenReturn(Optional.empty());

        ApiException missing = assertThrows(ApiException.class, () -> guard.requireTitular(comisionId, docenteId));
        assertEquals("This comisión is not in the course projection, so its titular docente cannot be verified.",
                missing.getMessage());

        CourseIaCalibration course = mock(CourseIaCalibration.class);
        when(course.getTitularDocenteId()).thenReturn(UUID.randomUUID());
        when(calibrations.findById(comisionId)).thenReturn(Optional.of(course));

        ApiException wrongDocente = assertThrows(ApiException.class, () -> guard.requireTitular(comisionId, docenteId));
        assertEquals("Only the docente in the request may publish this desafío.", wrongDocente.getMessage());
    }
}
