package ar.edu.utn.frc.tup.p4.clients.impl;

import ar.edu.utn.frc.tup.p4.support.UnsignedJwt;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.extension.AfterEachCallback;
import org.junit.jupiter.api.extension.BeforeEachCallback;
import org.junit.jupiter.api.extension.ExtensionContext;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Stand-in for the Gateway in front of users-service and Accounting (US-5193 T09): a JDK {@link HttpServer} on a
 * free local port, registered with {@code @RegisterExtension} on an instance field (started before and stopped
 * after every test). {@code POST /api/users/public/auth/token} records the request body and answers an unsigned JWT
 * that expires in a quarter of an hour; {@code /api/accounting/**} records the path and {@code Authorization} and
 * answers the body registered for the first matching path prefix, or 404. It proves the request shape (audience,
 * scope, Bearer), not that the real Gateway or Accounting accept the token.
 */
public final class FakeAccountingGateway implements BeforeEachCallback, AfterEachCallback {

    /**
     * What Accounting saw of one request.
     *
     * @param path          raw request path
     * @param authorization value of {@code Authorization}, or {@code null} when absent
     */
    public record AccountingRequest(String path, String authorization) {
    }

    /**
     * Token endpoint path behind the Gateway.
     */
    public static final String TOKEN_PATH = "/api/users/public/auth/token";

    private static final String ACCOUNTING_PATH = "/api/accounting/";
    private static final long TOKEN_LIFETIME_SECONDS = 900;
    private static final int OK = 200;
    private static final int NOT_FOUND = 404;

    private final List<String> tokenRequestBodies = new CopyOnWriteArrayList<>();
    private final List<String> issuedTokens = new CopyOnWriteArrayList<>();
    private final List<AccountingRequest> accountingRequests = new CopyOnWriteArrayList<>();
    private final Map<String, String> accountingBodies = new ConcurrentHashMap<>();
    private HttpServer server;

    @Override
    public void beforeEach(ExtensionContext context) throws IOException {
        server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        server.createContext(TOKEN_PATH, this::issueToken);
        server.createContext(ACCOUNTING_PATH, this::answerAccounting);
        server.start();
    }

    @Override
    public void afterEach(ExtensionContext context) {
        server.stop(0);
    }

    /**
     * Base URL to configure as {@code app.gateway-url}.
     *
     * @return {@code http://localhost:<port>}
     */
    public String baseUrl() {
        return "http://localhost:" + server.getAddress().getPort();
    }

    /**
     * Registers the JSON body Accounting answers with 200 for paths starting with the given prefix.
     *
     * @param pathPrefix request path prefix, for example {@code /api/accounting/holds/}
     * @param json       response body
     */
    public void answer(String pathPrefix, String json) {
        accountingBodies.put(pathPrefix, json);
    }

    /**
     * Bodies of the token requests received, in order.
     *
     * @return the raw JSON bodies
     */
    public List<String> tokenRequestBodies() {
        return List.copyOf(tokenRequestBodies);
    }

    /**
     * Tokens issued by the token endpoint, in order.
     *
     * @return the issued JWTs
     */
    public List<String> issuedTokens() {
        return List.copyOf(issuedTokens);
    }

    /**
     * Requests received by Accounting, in order.
     *
     * @return the captured requests
     */
    public List<AccountingRequest> accountingRequests() {
        return List.copyOf(accountingRequests);
    }

    private void issueToken(HttpExchange exchange) throws IOException {
        tokenRequestBodies.add(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
        String token = UnsignedJwt.withPayload("{\"exp\":" + Instant.now().plusSeconds(TOKEN_LIFETIME_SECONDS)
                .getEpochSecond() + ",\"jti\":\"token-" + (issuedTokens.size() + 1) + "\"}");
        issuedTokens.add(token);
        send(exchange, OK, "{\"access_token\":\"" + token + "\"}");
    }

    private void answerAccounting(HttpExchange exchange) throws IOException {
        String path = exchange.getRequestURI().getPath();
        accountingRequests.add(new AccountingRequest(path, exchange.getRequestHeaders().getFirst("Authorization")));
        String body = accountingBodies.entrySet().stream()
                .filter(entry -> path.startsWith(entry.getKey()))
                .map(Map.Entry::getValue)
                .findFirst()
                .orElse(null);
        if (body == null) {
            send(exchange, NOT_FOUND, "{}");
        } else {
            send(exchange, OK, body);
        }
    }

    private static void send(HttpExchange exchange, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(bytes);
        }
    }
}
