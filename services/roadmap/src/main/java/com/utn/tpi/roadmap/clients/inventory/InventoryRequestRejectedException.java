package com.utn.tpi.roadmap.clients.inventory;

import com.utn.tpi.roadmap.clients.AccountingErrors;
import com.utn.tpi.roadmap.common.web.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;

import java.net.URI;

/**
 * Accounting respondió, pero rechazó la consulta de Roadmap con un 4xx que no
 * es cuenta ausente. No es una caída del servicio de vidas ni se resuelve
 * reintentando: un 401/403 es un problema de credenciales o permisos de la
 * llamada de servicio (por ejemplo, el token técnico sin el scope de lectura)
 * y cualquier otro 4xx es una consulta que Accounting no acepta. Se informa
 * como 502 con {@code type} propio: el rechazo es del servicio consultado, no
 * un fallo interno de Roadmap (500) ni una indisponibilidad (503), y nunca
 * {@code no_lives}. El {@code error} y el {@code request_id} de Accounting
 * quedan en el log, no en el mensaje hacia el llamador.
 */
@SuppressWarnings("PMD.CommentSize")
public class InventoryRequestRejectedException extends ApiException {

    /** {@code type} del Problem Details de una consulta rechazada. */
    public static final URI TYPE = URI.create("https://tpi.utn.frc/errors/inventory-request-rejected");

    private static final long serialVersionUID = 1L;

    /**
     * Crea el error de consulta rechazada.
     * @param accountingStatus estado HTTP con el que respondió Accounting
     * @param cause error HTTP original de Accounting
     */
    public InventoryRequestRejectedException(HttpStatusCode accountingStatus, Throwable cause) {
        super(HttpStatus.BAD_GATEWAY, cause, messageCode(accountingStatus));
        getBody().setType(TYPE);
    }

    /**
     * @param accountingStatus estado HTTP con el que respondió Accounting
     * @return clave del mensaje, sin el prefijo {@code error.}
     */
    private static String messageCode(HttpStatusCode accountingStatus) {
        return AccountingErrors.isAccessRejection(accountingStatus) ? "inventory.access-rejected" : "inventory.request-rejected";
    }
}
