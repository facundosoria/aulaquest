package ar.edu.utn.frc.tup.p4.sql.remote;

import ar.edu.utn.frc.tup.p4.config.ServiceTokenClient;
import ar.edu.utn.frc.tup.p4.engine.kafka.SandboxClientProperties;
import ar.edu.utn.frc.tup.p4.sql.application.SqlUnavailableException;
import ar.edu.utn.frc.tup.p4.sqlcontract.SqlJson;
import org.springframework.http.HttpMethod;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;
import java.util.UUID;

/** Bounded peer transport that never reflects private diagnostics. */
final class SqlSandboxTransport {
    /** Existing gateway transport. */
    private final RestClient gateway;
    /** Existing M2M identity provider. */
    private final ServiceTokenClient tokens;
    /** Existing peer audience and scope. */
    private final SandboxClientProperties peer;

    SqlSandboxTransport(RestClient client, ServiceTokenClient credentials, SandboxClientProperties identity) {
        gateway = client;
        tokens = credentials;
        peer = identity;
    }
    JsonNode send(HttpMethod method, String path, byte[] body, UUID organizationId) {
        if (organizationId == null && !path.endsWith("/capability")) {
            throw new IllegalArgumentException("Tenant Sandbox operations require a persisted organization");
        }
        var request = gateway.method(method).uri(uriBuilder -> {
            uriBuilder.path(path);
            if (organizationId != null) {
                uriBuilder.queryParam("organization_id", organizationId);
            }
            return uriBuilder.build();
        }).headers(headers -> {
            String token = organizationId == null
                    ? tokens.tokenForServiceOrgless(peer.getAudience(), peer.getScope())
                    : tokens.tokenForGatewayPeer(peer.getAudience(), peer.getScope(), organizationId);
            headers.setBearerAuth(token);
            headers.setContentType(org.springframework.http.MediaType.APPLICATION_JSON);
        });
        if (body != null) {
            request.body(body);
        }
        return request.exchange((sent, response) -> {
            if (!response.getStatusCode().is2xxSuccessful()) {
                throw new SqlUnavailableException("Remote SQL transport is unavailable");
            }
            byte[] bytes = response.getBody().readNBytes(SqlJson.MAX_REPORT_BYTES + 1);
            if (bytes.length > SqlJson.MAX_REPORT_BYTES) {
                throw new SqlUnavailableException("Remote SQL transport is unavailable");
            }
            return bytes.length == 0 ? SqlJson.MAPPER.createObjectNode() : SqlJson.MAPPER.readTree(bytes);
        });
    }

}
