package ar.edu.utn.frc.tup.p4.services;

import java.util.Optional;
import java.util.UUID;

/** Stub de Usuarios para pruebas de los servicios que consultan nombres públicos (HU115). */
public final class G01PortStub implements G01Port {

    /** Nombre que el stub devuelve cuando está configurado con una respuesta. */
    private final String displayName;
    /** Indica si Usuarios responde como no disponible. */
    private final boolean unavailable;

    /**
     * Crea un stub del puerto.
     *
     * @param name nombre configurado, o null si no hay perfil
     * @param failure indica que la consulta falla
     */
    public G01PortStub(final String name, final boolean failure) {
        this.displayName = name;
        this.unavailable = failure;
    }

    @Override
    public Optional<String> displayNameOf(final UUID organizationId, final String userId) {
        return unavailable || displayName == null ? Optional.empty() : Optional.of(displayName);
    }
}
