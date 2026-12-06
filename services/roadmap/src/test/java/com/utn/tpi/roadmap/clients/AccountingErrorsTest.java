package com.utn.tpi.roadmap.clients;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import static org.assertj.core.api.Assertions.assertThat;

/** Lectura del {@code ErrorApi} de Accounting: código estable y request_id. */
class AccountingErrorsTest {

    /** Cuerpo de error completo, tal como lo responde Accounting. */
    private static final String FORBIDDEN_BODY = """
            {"error":"ACCESS_FORBIDDEN","message":"Falta el scope","path":"/api/accounting/x",
             "request_id":"req-123"}
            """;

    @Test
    @DisplayName("El código estable sale de error")
    void readsTheErrorCode() {
        assertThat(AccountingErrors.errorCode(FORBIDDEN_BODY)).isEqualTo("ACCESS_FORBIDDEN");
    }

    @Test
    @DisplayName("Como tolerancia, el código también se acepta en code")
    void readsTheErrorCodeFromTheCodeAlias() {
        assertThat(AccountingErrors.errorCode("{\"code\":\"INVALID_QUERY\"}")).isEqualTo("INVALID_QUERY");
    }

    @Test
    @DisplayName("El request_id sale del cuerpo para buscar el caso en los logs de Accounting")
    void readsTheRequestId() {
        assertThat(AccountingErrors.requestId(FORBIDDEN_BODY)).isEqualTo("req-123");
    }

    @Test
    @DisplayName("Un cuerpo vacío, nulo o ajeno al contrato no trae código ni request_id")
    void aBodyOutsideTheContractHasNoCodeNorRequestId() {
        assertThat(AccountingErrors.errorCode(null)).isNull();
        assertThat(AccountingErrors.errorCode(" ")).isNull();
        assertThat(AccountingErrors.errorCode("<html>404</html>")).isNull();
        assertThat(AccountingErrors.requestId("{\"error\":\"UNAUTHENTICATED\"}")).isNull();
    }

    @Test
    @DisplayName("Un dato que Accounting no informa se registra con un texto explícito, no como null")
    void aMissingFieldIsReportedExplicitly() {
        assertThat(AccountingErrors.reported(null)).isEqualTo(AccountingErrors.NOT_REPORTED);
        assertThat(AccountingErrors.reported(" ")).isEqualTo(AccountingErrors.NOT_REPORTED);
        assertThat(AccountingErrors.reported("req-123")).isEqualTo("req-123");
    }

    @Test
    @DisplayName("Solo ACCOUNT_NOT_FOUND marca cuenta ausente")
    void onlyTheAccountCodeMarksAMissingAccount() {
        assertThat(AccountingErrors.isAccountNotFound("{\"error\":\"ACCOUNT_NOT_FOUND\"}")).isTrue();
        assertThat(AccountingErrors.isAccountNotFound("{\"code\":\"ACCOUNT_NOT_FOUND\"}")).isTrue();
        assertThat(AccountingErrors.isAccountNotFound("{\"error\":\"ROUTE_NOT_FOUND\"}")).isFalse();
        assertThat(AccountingErrors.isAccountNotFound(null)).isFalse();
    }

    @Test
    @DisplayName("Con error y code presentes, basta que uno marque ACCOUNT_NOT_FOUND")
    void eitherFieldMarksAMissingAccountWhenBothArePresent() {
        assertThat(AccountingErrors.isAccountNotFound(
                "{\"error\":\"NOT_FOUND\",\"code\":\"ACCOUNT_NOT_FOUND\"}")).isTrue();
        assertThat(AccountingErrors.isAccountNotFound(
                "{\"error\":\"ACCOUNT_NOT_FOUND\",\"code\":\"NOT_FOUND\"}")).isTrue();
        assertThat(AccountingErrors.isAccountNotFound(
                "{\"error\":\"NOT_FOUND\",\"code\":\"ROUTE_NOT_FOUND\"}")).isFalse();
    }

    @Test
    @DisplayName("Un 408 o un 429 son transitorios; un 401 o un 403, rechazo de acceso")
    void classifiesTheClientErrorStatus() {
        assertThat(AccountingErrors.isTransient(HttpStatus.REQUEST_TIMEOUT)).isTrue();
        assertThat(AccountingErrors.isTransient(HttpStatus.TOO_MANY_REQUESTS)).isTrue();
        assertThat(AccountingErrors.isTransient(HttpStatus.FORBIDDEN)).isFalse();
        assertThat(AccountingErrors.isAccessRejection(HttpStatus.UNAUTHORIZED)).isTrue();
        assertThat(AccountingErrors.isAccessRejection(HttpStatus.FORBIDDEN)).isTrue();
        assertThat(AccountingErrors.isAccessRejection(HttpStatus.BAD_REQUEST)).isFalse();
    }
}
