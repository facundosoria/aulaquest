package com.utn.tpi.roadmap.repositories;

import com.utn.tpi.roadmap.entities.StudentAvatarEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

/**
 * Avatares por (alumno, curso) historicos (#203). Ya no son la fuente de
 * verdad: solo se leen para migrar el avatar por curso mas reciente al avatar
 * global en la primera lectura.
 */
public interface StudentAvatarRepository extends JpaRepository<StudentAvatarEntity, UUID> {

    /**
     * Avatar mas reciente del alumno en cualquier curso.
     * @param studentId alumno
     * @return avatar mas reciente si existe
     */
    Optional<StudentAvatarEntity> findFirstByStudentIdOrderByUpdatedAtDesc(UUID studentId);
}
