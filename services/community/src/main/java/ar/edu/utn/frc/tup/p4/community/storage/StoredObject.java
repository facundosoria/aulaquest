package ar.edu.utn.frc.tup.p4.community.storage;

/**
 * Metadatos de un objeto que ya esta en el bucket.
 *
 * @param size tamano en bytes
 * @param contentType tipo MIME con el que se subio
 */
public record StoredObject(long size, String contentType) {
}
