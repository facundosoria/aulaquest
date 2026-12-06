package ar.edu.utn.frc.tup.p4.services.impl;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.HexFormat;

/** TIP-02 / CI-53: una semilla estable cuya permutacion no se deduce de los ids publicos. */
@Slf4j
@Component
public class ShuffleSeed {
    /** Algoritmo estandar para derivar semillas con un secreto del servidor. */
    private static final String ALGORITHM = "HmacSHA256";
    /** Largo de la clave aleatoria de respaldo: el de la salida de HMAC-SHA256. */
    private static final int RANDOM_KEY_BYTES = 32;
    /** Clave privada; no se registra ni se devuelve en el contrato. */
    private final SecretKeySpec key;

    /**
     * @param secret secreto compartido por las replicas del servicio
     */
    public ShuffleSeed(@Value("${app.items.shuffle-secret:}") final String secret) {
        if (secret == null || secret.isBlank()) {
            // Solo fuera de prod: alli ProductionProperties rechaza el arranque sin clave.
            log.warn("app.items.shuffle-secret vacio: se usa una clave aleatoria de esta corrida; "
                    + "la mezcla cambia al reiniciar y no es igual entre replicas");
            final byte[] random = new byte[RANDOM_KEY_BYTES];
            new SecureRandom().nextBytes(random);
            key = new SecretKeySpec(random, ALGORITHM);
            return;
        }
        key = new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), ALGORITHM);
    }

    /**
     * @param context identificadores y proposito de la mezcla, con limites explicitos
     * @return semilla opaca que solo utiliza el presentador
     */
    public String derive(final String context) {
        try {
            final Mac mac = Mac.getInstance(ALGORITHM);
            mac.init(key);
            return HexFormat.of().formatHex(mac.doFinal(context.getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException exception) {
            throw new IllegalStateException("No se pudo derivar la semilla de presentacion", exception);
        }
    }
}
