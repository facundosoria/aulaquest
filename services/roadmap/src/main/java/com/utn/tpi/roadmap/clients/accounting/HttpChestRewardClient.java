package com.utn.tpi.roadmap.clients.accounting;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.utn.tpi.roadmap.clients.AccountingErrors;
import com.utn.tpi.roadmap.clients.auth.TechnicalTokenProvider;
import com.utn.tpi.roadmap.clients.auth.TechnicalTokenUnavailableException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.math.BigDecimal;
import java.util.Set;
import java.util.UUID;

/**
 * Cliente HTTP del crédito del cofre, por el Gateway y con token técnico. El token
 * de servicio no lleva organización: viaja en {@code organization_id}. No reintenta:
 * el reintento vive en el job de premios pendientes, con el mismo {@code attempt_id}.
 */
@SuppressWarnings("PMD.CommentSize")
@Slf4j
public final class HttpChestRewardClient implements ChestRewardClient {

    /** Códigos de un 404 o 409 que no se resuelven reintentando. */
    private static final Set<String> FINAL_CODES = Set.of(
            "ACCOUNTING_ACCOUNT_NOT_FOUND", "ACCOUNTING_ACCOUNT_INACTIVE", "ACCOUNTING_CHEST_ATTEMPT_CONFLICT");

    /** Cliente REST ya configurado. */
    private final RestClient restClient;

    /** Configuración del cliente. */
    private final ChestRewardProperties properties;

    /** Proveedor desacoplado del token técnico de Roadmap. */
    private final TechnicalTokenProvider tokenProvider;

    /**
     * Crea el cliente.
     * @param client cliente REST con timeout y breaker
     * @param chestRewardProperties configuración externa
     * @param technicalTokenProvider proveedor del token técnico
     */
    public HttpChestRewardClient(RestClient client, ChestRewardProperties chestRewardProperties,
                                 TechnicalTokenProvider technicalTokenProvider) {
        this.restClient = client;
        this.properties = chestRewardProperties;
        this.tokenProvider = technicalTokenProvider;
    }

    @Override
    public ChestRewardReceipt credit(ChestRewardCredit credit) {
        String accessToken = technicalToken();
        try {
            CreditResponse response = restClient.post()
                    .uri(properties.baseUrl() + properties.path() + "?organization_id={organizationId}",
                            credit.courseCohortId(), credit.organizationId())
                    .contentType(MediaType.APPLICATION_JSON)
                    .accept(MediaType.APPLICATION_JSON)
                    .headers(headers -> headers.setBearerAuth(accessToken))
                    .body(new CreditRequest(credit.studentId().toString(), credit.attemptId(), credit.amount()))
                    .retrieve()
                    .body(CreditResponse.class);
            return receiptOf(response, credit.attemptId());
        } catch (HttpClientErrorException clientError) {
            throw translate(clientError, credit.attemptId());
        } catch (RestClientException failure) {
            throw new ChestRewardUnavailableException("Accounting no confirmó el crédito del intento "
                    + credit.attemptId() + ": " + failure.getMessage(), failure);
        }
    }

    private String technicalToken() {
        try {
            return tokenProvider.requireToken(properties.token().audience(), properties.token().scope());
        } catch (TechnicalTokenUnavailableException failure) {
            throw new ChestRewardUnavailableException("No se pudo obtener el token técnico para Accounting", failure);
        }
    }

    /**
     * Una respuesta incompleta no confirma el crédito: se reintenta y Accounting devuelve el asiento.
     * @param response cuerpo recibido
     * @param attemptId intento
     * @return el comprobante
     */
    private static ChestRewardReceipt receiptOf(CreditResponse response, UUID attemptId) {
        if (response == null || response.ledgerEntryId() == null || response.amount() == null
                || response.balanceAfter() == null) {
            throw new ChestRewardUnavailableException(
                    "Accounting devolvió una respuesta incompleta para el intento " + attemptId, null);
        }
        return new ChestRewardReceipt(response.ledgerEntryId(), response.amount(), response.balanceAfter());
    }

    private static RuntimeException translate(HttpClientErrorException clientError, UUID attemptId) {
        String body = clientError.getResponseBodyAsString();
        String code = AccountingErrors.errorCode(body);
        String detail = "Accounting respondió " + clientError.getStatusCode().value() + " al crédito del intento "
                + attemptId + ": error=" + AccountingErrors.reported(code)
                + ", request_id=" + AccountingErrors.reported(AccountingErrors.requestId(body));
        if (isFinal(clientError, code)) {
            return new ChestRewardRejectedException(detail, code, clientError);
        }
        log.warn("{}; el premio queda pendiente", detail);
        return new ChestRewardUnavailableException(detail, clientError);
    }

    /**
     * Un 404 sin código propio puede venir del Gateway; 401, 403, 408 y 429 no son rechazos del premio.
     * @param clientError respuesta 4xx
     * @param code código informado por Accounting, posiblemente nulo
     * @return true si reintentar no cambiaría el resultado
     */
    private static boolean isFinal(HttpClientErrorException clientError, String code) {
        if (AccountingErrors.isAccessRejection(clientError.getStatusCode())
                || AccountingErrors.isTransient(clientError.getStatusCode())) {
            return false;
        }
        return clientError.getStatusCode().isSameCodeAs(HttpStatus.BAD_REQUEST)
                || code != null && FINAL_CODES.contains(code);
    }

    /**
     * Cuerpo del crédito.
     * @param studentId alumno
     * @param attemptId intento
     * @param amount monedas
     */
    private record CreditRequest(@JsonProperty("student_id") String studentId,
                                 @JsonProperty("attempt_id") UUID attemptId,
                                 BigDecimal amount) {
    }

    /**
     * Campos de la respuesta que usa Roadmap.
     * @param ledgerEntryId asiento
     * @param amount monedas acreditadas
     * @param balanceAfter saldo que dejó el asiento
     */
    private record CreditResponse(@JsonProperty("ledger_entry_id") String ledgerEntryId,
                                  BigDecimal amount,
                                  @JsonProperty("balance_after") BigDecimal balanceAfter) {
    }
}
