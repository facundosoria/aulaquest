package com.utn.tpi.roadmap.clients.users;

/**
 * Users no respondió un perfil o rechazó la llamada (HU-24, T-24.3). Existe
 * para distinguir la caída de "el usuario no existe": quien arma el ranking
 * la atrapa y muestra la fila sin nombre, nunca la propaga al cliente.
 */
public class UserProfilesUnavailableException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    /**
     * Crea el error de indisponibilidad.
     * @param message qué falló
     * @param cause fallo de transporte, token o respuesta de error
     */
    public UserProfilesUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}
