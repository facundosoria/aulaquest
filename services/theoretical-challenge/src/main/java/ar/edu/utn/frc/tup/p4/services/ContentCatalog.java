package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.dtos.contents.ContentPageResponse;
import java.util.UUID;

/** HU60 CA1: contrato de lectura del listado propio, independiente de la implementacion. */
public interface ContentCatalog {

    /**
     * Lista los contenidos propios del profesor, del mas nuevo al mas viejo.
     * @param organizationId HU112: the caller's organization, from the validated gateway context
     * @param teacherId identidad del profesor que llama
     * @param page      la pagina pedida, desde 0
     * @param size      el tamano de pagina pedido
     * @return la pagina de contenidos propios
     */
    ContentPageResponse listOwn(UUID organizationId, String teacherId, int page, int size);

    /**
     * Lista los cuestionarios del curso autorizado.
     * @param organizationId HU112: organizacion de quien consulta
     * @param userId identidad del gateway
     * @param cohortId curso
     * @param page pagina
     * @param size tamanio
     * @return pagina de contenidos
     */
    ContentPageResponse listCourse(UUID organizationId, String userId, UUID cohortId, int page, int size);
}
