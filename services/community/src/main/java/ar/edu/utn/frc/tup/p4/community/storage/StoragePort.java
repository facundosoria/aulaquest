package ar.edu.utn.frc.tup.p4.community.storage;

import java.time.Duration;
import java.util.Optional;

/**
 * Puerto para interactuar con el almacenamiento de objetos S3.
 */
@SuppressWarnings("PMD.CommentSize")
public interface StoragePort {

    /**
     * Genera una URL prefirmada para descarga mediante GET.
     *
     * @param objectKey clave del objeto dentro del bucket
     * @param duration tiempo de validez de la URL prefirmada
     * @return DTO con la URL y fecha de expiracion
     */
    default PresignedUrlDto presignGet(String objectKey, Duration duration) {
        return presignGet(objectKey, duration, null);
    }

    /**
     * Genera una URL prefirmada para descarga mediante GET.
     * Permite especificar el nombre de descarga en Content-Disposition.
     *
     * @param objectKey clave del objeto dentro del bucket
     * @param duration tiempo de validez de la URL prefirmada
     * @param filename nombre original del archivo para Content-Disposition
     * @return DTO con la URL y fecha de expiracion
     */
    PresignedUrlDto presignGet(String objectKey, Duration duration, String filename);

    /**
     * Genera una URL prefirmada para visualizacion inline mediante GET.
     * Permite especificar el nombre del archivo y el tipo MIME en la respuesta.
     *
     * @param objectKey clave del objeto dentro del bucket
     * @param duration tiempo de validez de la URL prefirmada
     * @param filename nombre original del archivo para Content-Disposition
     * @param contentType tipo MIME que devolvera la respuesta
     * @return DTO con la URL y fecha de expiracion
     */
    default PresignedUrlDto presignGetInline(String objectKey, Duration duration, String filename, String contentType) {
        return presignGet(objectKey, duration, filename);
    }

    /**
     * Genera una URL prefirmada para subir un objeto mediante PUT.
     * El tipo y el tamano quedan firmados: el cliente debe enviarlos tal cual.
     *
     * @param objectKey clave del objeto dentro del bucket
     * @param contentType tipo MIME que debe enviar el cliente
     * @param size tamano exacto en bytes que debe enviar el cliente
     * @param duration tiempo de validez de la URL prefirmada
     * @return DTO con la URL y fecha de expiracion
     */
    PresignedUrlDto presignPut(String objectKey, String contentType, long size, Duration duration);

    /**
     * Lee los metadatos de un objeto sin descargarlo.
     *
     * @param objectKey clave del objeto dentro del bucket
     * @return los metadatos, o vacio si el objeto no existe
     */
    Optional<StoredObject> head(String objectKey);

    /**
     * Mueve un objeto a otra clave: lo copia y borra el original.
     *
     * @param sourceKey clave actual del objeto
     * @param targetKey clave de destino
     */
    void move(String sourceKey, String targetKey);

    /**
     * Promueve un objeto pendiente a su clave definitiva:
     * lo copia y borra el pendiente.
     *
     * @param pendingKey clave actual del objeto en pending/
     * @param finalKey clave definitiva de destino
     */
    default void promote(String pendingKey, String finalKey) {
        move(pendingKey, finalKey);
    }

    /**
     * Elimina fisicamente un objeto del almacenamiento.
     *
     * @param objectKey clave del objeto a eliminar
     */
    void delete(String objectKey);
}
