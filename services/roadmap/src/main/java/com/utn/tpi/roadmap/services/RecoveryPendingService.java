package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.clients.inventory.InventoryAccountNotFoundException;
import com.utn.tpi.roadmap.clients.inventory.InventoryClient;
import com.utn.tpi.roadmap.clients.inventory.InventoryRequestRejectedException;
import com.utn.tpi.roadmap.clients.inventory.InventoryUnavailableException;
import com.utn.tpi.roadmap.clients.inventory.StudentLives;
import com.utn.tpi.roadmap.repositories.StudentCourseRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.UUID;

/**
 * Proyecta {@code recovery_pending} cuando Accounting informa cero vidas totales.
 * Relee el saldo ante cada movimiento y actualiza solo esa columna.
 * Sin matrícula omite la escritura. Ante un error conserva el valor previo.
 * El Gate vuelve a comprobar el saldo al abrir la recuperación (#443).
 */
@RequiredArgsConstructor
@Slf4j
@Service
public class RecoveryPendingService {

    /** Matrículas por cohorte y alumno. */
    private final StudentCourseRepository studentCourses;

    /** Puerto de vidas de Accounting (HT-03): el servicio no conoce HTTP. */
    private final InventoryClient inventory;

    /**
     * Aplica un movimiento de vidas de Accounting sobre la matrícula.
     * @param courseId curso / cohorte (el {@code courseId} de Accounting)
     * @param studentId alumno que movió sus vidas
     */
    public void applyLifeMovement(UUID courseId, UUID studentId) {
        if (!studentCourses.existsByCourseCohortIdAndStudentId(courseId, studentId)) {
            log.debug("Sin matrícula para curso {} y alumno {}: no se proyecta recovery_pending", courseId, studentId);
            return;
        }
        // La caché de vidas puede tener el valor previo al movimiento (el Gate la
        // llenó hace segundos): se descarta antes de releer para no proyectar un
        // estado viejo.
        inventory.invalidateLives(courseId, studentId);
        Boolean pending = resolvePending(courseId, studentId);
        if (pending == null) {
            return;
        }
        studentCourses.updateRecoveryPending(courseId, studentId, pending);
    }

    /**
     * Relee las vidas de Accounting y devuelve el estado de recuperación.
     * @param courseId curso / cohorte consultado
     * @param studentId alumno consultado
     * @return {@code true} si no le quedan vidas libres; {@code null} si
     * Accounting no responde, no conoce la cuenta o rechaza la consulta
     * (conservar el valor previo)
     */
    private Boolean resolvePending(UUID courseId, UUID studentId) {
        try {
            StudentLives lives = inventory.fetchLives(courseId, studentId);
            return lives.currentLives() == 0;
        } catch (InventoryUnavailableException | InventoryAccountNotFoundException ex) {
            log.warn("Accounting no disponible para curso {} y alumno {}: se conserva recovery_pending previo",
                    courseId, studentId, ex);
            return null;
        } catch (InventoryRequestRejectedException ex) {
            // Accounting respondió y rechazó la consulta (4xx): no es una caída ni
            // se arregla reintentando el evento; el cliente ya lo registró en ERROR.
            log.error("Accounting rechazó la consulta de vidas de curso {} y alumno {}: "
                    + "se conserva recovery_pending previo", courseId, studentId, ex);
            return null;
        }
    }
}
