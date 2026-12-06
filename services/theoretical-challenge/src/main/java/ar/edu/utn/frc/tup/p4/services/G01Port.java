package ar.edu.utn.frc.tup.p4.services;

import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** HU115: puerto para consultar el nombre publico de una persona al Grupo 01, Usuarios. */
public interface G01Port {

    /**
     * Busca el nombre publico del usuario.
     *
     * @param organizationId organization of the persisted evaluation
     * @param userId identificador interno para consultar el perfil
     * @return el nombre publico, o vacio si Usuarios no puede responderlo
     */
    Optional<String> displayNameOf(UUID organizationId, String userId);

    /**
     * Busca los nombres de varias personas de una organizacion.
     *
     * <p>Por defecto pide de a uno; el cliente real lo hace en un solo pedido.</p>
     *
     * @param organizationId la organizacion de las personas
     * @param userIds        las personas, con repetidos o no
     * @return nombre por persona; falta la que Usuarios no encuentra o no responde
     */
    default Map<String, String> displayNamesOf(final UUID organizationId, final Collection<String> userIds) {
        final Map<String, String> names = new HashMap<>();
        for (final String userId : new LinkedHashSet<>(userIds)) {
            displayNameOf(organizationId, userId).ifPresent(name -> names.put(userId, name));
        }
        return names;
    }
}
