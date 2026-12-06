package ar.edu.utn.frc.tup.p4.assessment.robotskin.infrastructure;

import ar.edu.utn.frc.tup.p4.assessment.robotskin.application.RobotSkinMarketPort;
import ar.edu.utn.frc.tup.p4.assessment.robotskin.application.RobotSkinUnavailableException;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Reads the owned robot skins from the Market with a service token. Any failure, including a
 * rejected token or a missing scope, is reported as unavailable and is never read as "owns nothing".
 */
@SuppressWarnings("PMD.CommentSize")
@Component
public class HttpRobotSkinMarketAdapter implements RobotSkinMarketPort {

    /** Client pointed at the gateway. */
    private final RestClient http;

    /** Token and retry handling. */
    private final RobotSkinServiceCaller caller;

    /** Endpoint configuration. */
    private final RobotSkinProperties properties;

    /**
     * Creates the adapter.
     * @param robotSkinRestClient timeout-aware gateway client
     * @param serviceCaller token and retry handling
     * @param robotSkinProperties endpoint configuration
     */
    HttpRobotSkinMarketAdapter(@Qualifier(RobotSkinHttpConfiguration.CLIENT_BEAN) RestClient robotSkinRestClient,
            RobotSkinServiceCaller serviceCaller, RobotSkinProperties robotSkinProperties) {
        this.http = robotSkinRestClient;
        this.caller = serviceCaller;
        this.properties = robotSkinProperties;
    }

    /** {@inheritDoc} */
    @Override
    public List<String> owned(String studentId, UUID organizationId) {
        try {
            OwnedResponse response = caller.call(properties.marketAudience(), properties.marketScope(),
                    organizationId, token -> read(studentId, token));
            if (response == null || response.owned() == null) {
                throw new RobotSkinUnavailableException("The Market returned no robot skins", null);
            }
            return response.owned();
        } catch (RestClientException failure) {
            throw new RobotSkinUnavailableException("The Market could not list the robot skins", failure);
        }
    }

    private OwnedResponse read(String studentId, String token) {
        return http.get()
                .uri(properties.marketPath(), Map.of("studentId", studentId))
                .header("Authorization", "Bearer " + token)
                .retrieve()
                .body(OwnedResponse.class);
    }

    /**
     * Wire response of the ownership read.
     * @param owned identifiers of the paid skins the student owns
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    private record OwnedResponse(@JsonProperty("owned") List<String> owned) {
    }
}
