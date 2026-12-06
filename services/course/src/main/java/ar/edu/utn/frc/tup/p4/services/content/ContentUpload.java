package ar.edu.utn.frc.tup.p4.services.content;

import java.time.Instant;

/**
 * What the browser needs to upload a file: where to PUT and with which type.
 *
 * @param uploadUrl signed URL to PUT the bytes to
 * @param contentType the exact Content-Type the PUT must send
 * @param expiresAt when the URL stops being valid
 */
public record ContentUpload(String uploadUrl, String contentType, Instant expiresAt) {
}
