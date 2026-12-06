package ar.edu.utn.frc.tup.p4.platform.job.dto;

import java.util.List;

/** Immutable snapshot of the JWKS verification status.
 * @param result result description
 * @param keyCount number of detected keys
 * @param kids list of key IDs
 * @param updatedAt ISO timestamp of last probe
 */
public record JwksStatus(String result, int keyCount, List<String> kids, String updatedAt) {
}
