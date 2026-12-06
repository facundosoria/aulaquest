package ar.edu.utn.frc.tup.p4.services.content;

import java.time.Instant;

/**
 * A short-lived URL to read a file.
 *
 * @param url signed URL to read the file from
 * @param expiresAt when the URL stops being valid
 */
public record FileDownloadLink(String url, Instant expiresAt) {
}
