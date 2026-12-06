package ar.edu.utn.frc.tup.p4.services.storage;

import java.time.Instant;

/**
 * A signed URL the browser can PUT a file to.
 *
 * @param url URL to PUT to
 * @param key object key, to confirm the upload afterwards
 * @param expiresAt when the URL stops being valid
 */
public record PresignedUpload(String url, String key, Instant expiresAt) {
}
