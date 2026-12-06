package ar.edu.utn.frc.tup.p4.entities;

/**
 * What a file content keeps about the object in the storage.
 *
 * @param objectKey key of the object in the storage
 * @param originalName name the uploader gave the file
 * @param contentType MIME type
 * @param sizeBytes size in bytes
 */
public record StoredFileInfo(String objectKey, String originalName, String contentType, long sizeBytes) {
}
