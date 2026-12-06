package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.entities.StudentCourseEntity;
import com.utn.tpi.roadmap.parameters.DynamicParameterCache;
import com.utn.tpi.roadmap.parameters.ParameterCatalog;
import com.utn.tpi.roadmap.parameters.ParameterDiagnostics;
import com.utn.tpi.roadmap.repositories.StudentCourseRepository;
import com.fasterxml.jackson.databind.node.IntNode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Pruebas unitarias del recálculo por lotes keyset (#252): una baja entre lotes
 * no desplaza filas ni saltea alumnos.
 */
@ExtendWith(MockitoExtension.class)
class MandatoryAvailabilityRecalculatorTest {

    @Mock
    private MandatoryAvailabilityService availabilityService;

    @Mock
    private StudentCourseRepository studentCourses;

    private MandatoryAvailabilityRecalculator recalculator;

    private final DynamicParameterCache parameters = new DynamicParameterCache(new ParameterCatalog(),
            org.mockito.Mockito.mock(ParameterDiagnostics.class));

    @BeforeEach
    void setUp() {
        recalculator = new MandatoryAvailabilityRecalculator(parameters, availabilityService, studentCourses);
    }

    @Test
    @DisplayName("Un alumno que falla no corta el recálculo de los demás")
    void recalculateAllActive_continuesWhenOneStudentFails() {
        UUID cohortId = UUID.randomUUID();
        StudentCourseEntity failing = enrollment(cohortId, UUID.randomUUID());
        StudentCourseEntity healthy = enrollment(cohortId, UUID.randomUUID());
        when(studentCourses.findActiveBatch(any(Pageable.class))).thenReturn(List.of(failing, healthy));
        when(studentCourses.findActiveBatchAfter(eq(healthy.getId()), any(Pageable.class))).thenReturn(List.of());
        doThrow(new RuntimeException("Courses no responde"))
                .when(availabilityService).checkAndEmit(cohortId, failing.getStudentId());

        recalculator.recalculateAllActive();

        verify(availabilityService).checkAndEmit(cohortId, healthy.getStudentId());
    }

    @Test
    @DisplayName("Recorre todos los lotes keyset hasta que no quedan matrículas activas")
    void recalculateAllActive_processesEveryBatch() {
        UUID cohortId = UUID.randomUUID();
        StudentCourseEntity first = enrollment(cohortId, UUID.randomUUID());
        StudentCourseEntity second = enrollment(cohortId, UUID.randomUUID());
        when(studentCourses.findActiveBatch(any(Pageable.class))).thenReturn(List.of(first));
        when(studentCourses.findActiveBatchAfter(eq(first.getId()), any(Pageable.class))).thenReturn(List.of(second));
        when(studentCourses.findActiveBatchAfter(eq(second.getId()), any(Pageable.class))).thenReturn(List.of());

        recalculator.recalculateAllActive();

        verify(availabilityService).checkAndEmit(cohortId, first.getStudentId());
        verify(availabilityService).checkAndEmit(cohortId, second.getStudentId());
    }

    @Test
    @DisplayName("Usa el id del último procesado, no un offset, al pedir el lote siguiente")
    void recalculateAllActive_usesKeysetWhenARowIsDeactivatedBetweenBatches() {
        UUID cohortId = UUID.randomUUID();
        StudentCourseEntity first = enrollment(cohortId, UUID.randomUUID());
        StudentCourseEntity second = enrollment(cohortId, UUID.randomUUID());
        StudentCourseEntity third = enrollment(cohortId, UUID.randomUUID());
        when(studentCourses.findActiveBatch(any(Pageable.class))).thenReturn(List.of(first, second));
        when(studentCourses.findActiveBatchAfter(eq(second.getId()), any(Pageable.class)))
                .thenReturn(List.of(third));
        when(studentCourses.findActiveBatchAfter(eq(third.getId()), any(Pageable.class))).thenReturn(List.of());

        recalculator.recalculateAllActive();

        verify(studentCourses).findActiveBatchAfter(eq(second.getId()), any(Pageable.class));
        verify(availabilityService).checkAndEmit(cohortId, first.getStudentId());
        verify(availabilityService).checkAndEmit(cohortId, second.getStudentId());
        verify(availabilityService).checkAndEmit(cohortId, third.getStudentId());
    }

    @Test
    void freezesPageSizeForOneRunAndAdoptsAChangeOnTheNextRun() {
        parameters.apply(ParameterCatalog.BATCH_SIZE, IntNode.valueOf(2), 1, true);
        StudentCourseEntity first = enrollment(UUID.randomUUID(), UUID.randomUUID());
        List<Pageable> requested = new ArrayList<>();
        when(studentCourses.findActiveBatch(any(Pageable.class))).thenAnswer(invocation -> {
            Pageable page = invocation.getArgument(0);
            requested.add(page);
            if (requested.size() == 1) {
                parameters.apply(ParameterCatalog.BATCH_SIZE, IntNode.valueOf(3), 2, true);
                return List.of(first);
            }
            return List.of();
        });
        when(studentCourses.findActiveBatchAfter(any(), any(Pageable.class))).thenAnswer(invocation -> {
            requested.add(invocation.getArgument(1));
            return List.of();
        });

        recalculator.recalculateAllActive();
        recalculator.recalculateAllActive();

        assertThat(requested).extracting(Pageable::getPageSize).containsExactly(2, 2, 3);
        verify(availabilityService).checkAndEmit(first.getCourseCohortId(), first.getStudentId());
    }

    private static StudentCourseEntity enrollment(UUID cohortId, UUID studentId) {
        StudentCourseEntity entity = new StudentCourseEntity();
        entity.setCourseCohortId(cohortId);
        entity.setStudentId(studentId);
        entity.setActive(true);
        ReflectionTestUtils.setField(entity, "id", UUID.randomUUID());
        return entity;
    }
}
