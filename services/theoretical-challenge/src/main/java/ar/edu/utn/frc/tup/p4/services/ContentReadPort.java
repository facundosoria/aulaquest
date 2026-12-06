package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.models.ReadableContent;
import java.util.UUID;

/** HU15 y CI-53: lectura de las versiones exactas referenciadas por HU14. */
public interface ContentReadPort {

    /**
     * Resuelve preguntas y versiones sin modificar la composicion.
     * @param contentId contenido solicitado
     * @return proyeccion interna; rechaza si no existe
     */
    ReadableContent read(UUID contentId);
}
