package ar.edu.utn.frc.tup.p4.community.storage;

import java.time.Instant;

/**
 * Representa una URL prefirmada con fecha de expiracion.
 *
 * @param url la direccion URL prefirmada
 * @param expiresAt el instante en que expira la validez
 */
public record PresignedUrlDto(String url, Instant expiresAt) {
}
