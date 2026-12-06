package ar.edu.utn.frc.tup.p4.models;

import java.util.UUID;

/**
 * Etapa 1 de la audiencia: un grupo de una cohorte, tal como lo devuelve Cursos (Tema 02).
 *
 * @param id   el grupo en Cursos
 * @param name el nombre que ve el profesor
 */
public record CohortGroup(UUID id, String name) {
}
