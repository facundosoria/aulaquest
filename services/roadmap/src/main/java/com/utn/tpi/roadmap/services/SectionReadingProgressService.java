package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.entities.NodeEntity;
import com.utn.tpi.roadmap.entities.SectionEntity;
import com.utn.tpi.roadmap.models.NodeType;
import com.utn.tpi.roadmap.models.SectionReadingProgress;
import com.utn.tpi.roadmap.repositories.ContentReadingRepository;
import com.utn.tpi.roadmap.repositories.SectionRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

/**
 * Único lugar que calcula el avance de lectura obligatoria de una sección
 * (HU-06, T-06.3): agregado obligatorios totales vs. leídos, consumido por
 * el resumen de lecturas obligatorias de la unidad (HU-19).
 * Sin proyección materializada ni job nocturno: se recalcula en cada
 * consulta a partir de {@code content_reading}, en su propia transacción.
 */
@Service
@RequiredArgsConstructor
public class SectionReadingProgressService {

    /** Secciones vigentes, con sus nodos. */
    private final SectionRepository sections;

    /** Lecturas de contenido registradas. */
    private final ContentReadingRepository contentReadings;

    /** Matrícula activa con fallback pull contra Courses (HU-48, T9). */
    private final EnrollmentResolver enrollmentResolver;

    /**
     * Avance de lectura obligatoria de la sección para el estudiante.
     * @param sectionId sección consultada
     * @param studentId estudiante
     * @return el agregado obligatorios totales vs. leídos
     */
    @Transactional(readOnly = true)
    public SectionReadingProgress progressFor(UUID sectionId, UUID studentId) {
        SectionEntity section = sections.findWithNodesById(sectionId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "section.not-found", sectionId));
        return progressOf(section, studentId);
    }

    /**
     * Como {@link #progressFor(UUID, UUID)}, pero valida sección y matrícula (T-19.1).
     * La sección tiene que ser del roadmap de la ruta (T-17.2); si no, 404.
     * @param ref roadmap que resolvió la ruta
     * @param sectionId sección consultada
     * @param studentId alumno autenticado
     * @return el agregado obligatorios totales vs. leídos
     */
    public SectionReadingProgress progressForStudent(RoadmapRef ref, UUID sectionId, UUID studentId) {
        SectionEntity section = sections.findWithNodesById(sectionId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "section.not-found", sectionId));
        if (!ref.contains(section.getRoadmap())) {
            throw new ApiException(HttpStatus.NOT_FOUND, "section.not-found", sectionId);
        }
        enrollmentResolver.requireEnrolled(ref.courseCohortId(), studentId);
        return progressOf(section, studentId);
    }

    private SectionReadingProgress progressOf(SectionEntity section, UUID studentId) {
        List<UUID> mandatoryContentIds = section.getNodes().stream()
                .filter(n -> n.getType() == NodeType.CONTENT && n.isMandatory())
                .map(NodeEntity::getId)
                .toList();
        if (mandatoryContentIds.isEmpty()) {
            return SectionReadingProgress.builder().mandatoryTotal(0).readCount(0).build();
        }
        long readCount = contentReadings.countByStudentIdAndNodeIdIn(studentId, mandatoryContentIds);
        return SectionReadingProgress.builder()
                .mandatoryTotal(mandatoryContentIds.size())
                .readCount((int) readCount)
                .build();
    }
}
