package ar.edu.utn.frc.tup.p4.services.storage;

/**
 * What the storage reports about an object that was uploaded.
 *
 * @param size size in bytes, {@code -1} when the storage did not say
 * @param contentType MIME type the object was stored with, empty when absent
 */
public record StoredObject(long size, String contentType) {
}
