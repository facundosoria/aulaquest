package ar.edu.utn.frc.tup.p4.workspace.infrastructure.git;

import java.util.Optional;

/**
 * Reads secret material from a configured store. A secret never lives in the
 * domain: only its reference travels, and this port turns that reference into
 * the secret value at the infrastructure boundary.
 */
public interface SecretStore {

    /**
     * Reads the secret referenced by the given reference.
     * @param reference the store specific reference of the secret
     * @return the secret value, or empty when the reference cannot be resolved
     */
    Optional<String> read(String reference);
}
