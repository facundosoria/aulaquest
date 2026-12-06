package com.utn.tpi.roadmap.models;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.UUID;

/**
 * Estado de un estudiante en un curso: XP acumulado y vidas vigentes.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class StudentCourse {

    /** Cohorte (Courses, courseCohortId). */
    private UUID courseCohortId;

    /** Estudiante (X-User-Id). */
    private UUID studentId;

    /** Inscripción activa según Courses. */
    private boolean active;

    /** XP acumulado tal cual llega. Sin techo ni reset (RF-NIV-05). */
    private long totalXp;

    /** Vidas vigentes según el último resultado del motor (PAR-12). */
    private int lives;

    /** Vidas perdidas en el curso, histórico (RF-RNK-05/11/12). */
    private int lostLives;

    /**
     * Proyección local de "no tiene vidas libres", escrita por el consumidor de
     * movimientos de vidas de Accounting. INFORMATIVA: nunca decide el Gate ni
     * la elegibilidad, que siguen leyendo las vidas directo de Accounting.
     */
    private boolean recoveryPending;

    /** Racha máxima guardada del alumno en la cohorte (HU-73, T-73.2). */
    private int maxStreak;

    /**
     * Suma solo el XP ganado. Las vidas y vidas perdidas quedan intactas
     * en esta tarea: D-HU3-01 (la tarea de ranking decide la fuente).
     * @param earnedXp XP ganado calculado por el motor
     */
    public void addXp(long earnedXp) {
        totalXp += earnedXp;
    }

    /**
     * Aplica un resultado del motor.
     * Cualquier baja de vidas cuenta como vida perdida.
     * @param earnedXp XP ya calculado por el motor
     * @param currentLives vidas al momento del resultado
     */
    public void applyResult(long earnedXp, int currentLives) {
        totalXp += earnedXp;
        if (currentLives < lives) {
            lostLives += lives - currentLives;
        }
        lives = currentLives;
    }
}
