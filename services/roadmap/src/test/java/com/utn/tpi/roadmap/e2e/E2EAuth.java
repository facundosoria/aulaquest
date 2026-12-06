package com.utn.tpi.roadmap.e2e;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import tools.jackson.databind.JsonNode;

import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Autenticación de personas para el harness E2E: login en dos fases de Users
 * ({@code POST /api/users/public/auth/login} → código de 6 dígitos →
 * {@code POST /api/users/public/auth/2fa/verify}) y captura de la cookie
 * {@code fu_at}. Con {@code E2E_<ROL>_COOKIE} o {@code E2E_<ROL>_2FA_CODE} se
 * evita el login real (fallbacks de operador).
 *
 * <p>El código 2FA se lee del "dev-mailbox" configurado en
 * {@code E2E_MAILBOX_URL}; si no hay mailbox ni código explícito, el escenario
 * se salta: hoy Users no expone un endpoint para leerlo.
 */
final class E2EAuth {

    /** Código de 6 dígitos, sin dígitos pegados alrededor. */
    private static final Pattern CODE = Pattern.compile("(?<!\\d)(\\d{6})(?!\\d)");

    private E2EAuth() {
    }

    /**
     * Resuelve la cookie de sesión de un rol, con fallback por entorno.
     * @param rest cliente anónimo contra el Gateway
     * @param role {@code PROFESSOR} o {@code STUDENT}
     * @return la cookie {@code fu_at} lista para {@link E2ERest#cookie(String)}
     */
    static String cookieFor(E2ERest rest, String role) {
        String explicit = E2EEnvironment.get("E2E_" + role + "_COOKIE");
        if (explicit != null) {
            return normalizeCookie(explicit);
        }
        String email = E2EEnvironment.required("E2E_" + role + "_EMAIL");
        String password = E2EEnvironment.required("E2E_" + role + "_PASSWORD");
        return login(rest, role, email, password);
    }

    private static String login(E2ERest rest, String role, String email, String password) {
        rest.cookie(null);
        E2ERest.Response login = rest.post("/api/users/public/auth/login",
                E2EJson.stringify(Map.of("email", email, "password", password)));
        assumeTrue(login.status() == 200,
                "Login " + role + " no disponible (HTTP " + login.status() + "); usar E2E_" + role + "_COOKIE");
        JsonNode body = E2EJson.data(E2EJson.parse(login.body()));
        String challengeId = E2EJson.text(body, "challenge_id", "challengeId");
        assumeTrue(challengeId != null, "Login " + role + " sin challenge_id");

        String code = twoFactorCode(rest, role, email, challengeId);
        Map<String, Object> verify = new LinkedHashMap<>();
        verify.put("challenge_id", challengeId);
        verify.put("challengeId", challengeId);
        verify.put("code", code);
        E2ERest.Response response = rest.post("/api/users/public/auth/2fa/verify", E2EJson.stringify(verify));
        assumeTrue(response.status() == 200, "2FA " + role + " rechazado (HTTP " + response.status() + ")");
        String cookie = E2ERest.cookieHeader(response);
        assumeTrue(cookie != null, "2FA " + role + " no devolvió cookie de sesión");
        return cookie;
    }

    private static String twoFactorCode(E2ERest rest, String role, String email, String challengeId) {
        String explicit = E2EEnvironment.get("E2E_" + role + "_2FA_CODE");
        if (explicit != null) {
            return explicit;
        }
        String mailbox = E2EEnvironment.get("E2E_MAILBOX_URL");
        assumeTrue(mailbox != null, "Sin E2E_MAILBOX_URL ni E2E_" + role + "_2FA_CODE: no hay de dónde leer "
                + "el código 2FA (Users no expone endpoint; usar E2E_" + role + "_COOKIE)");
        String path = mailbox
                .replace("{email}", URLEncoder.encode(email, StandardCharsets.UTF_8))
                .replace("{challengeId}", challengeId);
        E2ERest.Response response = rest.get(path);
        assumeTrue(response.status() == 200, "El dev-mailbox respondió HTTP " + response.status());
        Matcher matcher = CODE.matcher(response.body());
        boolean found = matcher.find();
        assumeTrue(found, "No se encontró un código de 6 dígitos en el dev-mailbox");
        return matcher.group(1);
    }

    /**
     * Acepta tanto un header Cookie completo como un JWT suelto.
     * @param value valor de {@code E2E_<ROL>_COOKIE}
     * @return el header {@code Cookie}
     */
    private static String normalizeCookie(String value) {
        String cookie = value.strip();
        return cookie.contains("=") ? cookie : "fu_at=" + cookie;
    }
}
