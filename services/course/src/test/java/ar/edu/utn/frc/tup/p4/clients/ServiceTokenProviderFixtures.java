package ar.edu.utn.frc.tup.p4.clients;

import ar.edu.utn.frc.tup.p4.authz.AuthzProperties;
import ar.edu.utn.frc.tup.p4.authz.HttpServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.authz.ServiceTokenProvider;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.springframework.web.client.RestClient;

import java.time.Clock;

final class ServiceTokenProviderFixtures {

    static final String ACCESS_TOKEN = "eyJhbGciOiJub25lIn0.eyJleHAiOjQxMDI0NDQ4MDB9.c2ln";

    private ServiceTokenProviderFixtures() {
    }

    static ServiceTokenProvider http(RestClient client, String tokenUrl) {
        AuthzProperties.ServiceToken properties = new AuthzProperties.ServiceToken();
        properties.setUrl(tokenUrl);
        properties.setClientId("course-service");
        properties.setClientSecret("test-secret");
        return new HttpServiceTokenProvider(client, properties, Clock.systemUTC(), new SimpleMeterRegistry());
    }
}
