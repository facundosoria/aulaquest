package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.dtos.contents.StudentContentResponse;
import ar.edu.utn.frc.tup.p4.dtos.contents.TeacherContentResponse;
import java.util.UUID;

/** HU15: contrato de lectura del que depende el controller, independiente de la implementacion. */
public interface ContentReader {

    /**
     * HU65: lee las preguntas del intento que abrio el motor, si es del alumno.
     * @param studentId identidad del alumno
     * @param attemptId intento abierto por el motor
     * @return vista sin claves de correccion
     */
    StudentContentResponse studentView(String studentId, UUID attemptId);

    /**
     * Lee el intento del alumno: fija las versiones presentadas (HU65, CI-53) y devuelve las preguntas
     * en su orden, sin claves, con su borrador. Es la lectura comun de la vista del alumno y del
     * cuestionario del mago (HU79), sin la regla de cual de los dos caminos le corresponde al intento.
     *
     * @param studentId identidad del alumno
     * @param attemptId intento abierto por el motor
     * @return las preguntas en el orden del alumno y su borrador
     */
    StudentContentResponse presentAttempt(String studentId, UUID attemptId);

    /**
     * Lee el contenido propio del profesor sin respuestas de alumnos.
     * @param teacherId identidad del profesor
     * @param contentId contenido solicitado
     * @return vista con claves de correccion
     */
    TeacherContentResponse teacher(String teacherId, UUID contentId);
}
