package ar.edu.utn.frc.tup.p4.assessment.robotskin.infrastructure;

import ar.edu.utn.frc.tup.p4.assessment.robotskin.application.RobotSkin;
import ar.edu.utn.frc.tup.p4.assessment.robotskin.application.RobotSkinNotOwnedException;
import ar.edu.utn.frc.tup.p4.assessment.robotskin.application.RobotSkinRoadmapPort;
import ar.edu.utn.frc.tup.p4.assessment.robotskin.application.RobotSkinUnavailableException;
import ar.edu.utn.frc.tup.p4.assessment.robotskin.application.UnknownRobotSkinException;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Reads and changes the equipped robot skin in the Roadmap with a service token. A {@code 403} that
 * carries the {@code ROBOT_SKIN_NOT_OWNED} code is a business answer; every other failure, including
 * a missing scope, is reported as unavailable so a skin is never equipped without verifying it.
 */
@SuppressWarnings("PMD.CommentSize")
@Component
public class HttpRobotSkinRoadmapAdapter implements RobotSkinRoadmapPort {

    /** Codes the Roadmap answers when the student does not own the skin, compared in lower case. */
    private static final List<String> NOT_OWNED_CODES = List.of("robot_skin_not_owned", "robot-skin-not-owned");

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
    HttpRobotSkinRoadmapAdapter(@Qualifier(RobotSkinHttpConfiguration.CLIENT_BEAN) RestClient robotSkinRestClient,
            RobotSkinServiceCaller serviceCaller, RobotSkinProperties robotSkinProperties) {
        this.http = robotSkinRestClient;
        this.caller = serviceCaller;
        this.properties = robotSkinProperties;
    }

    /** {@inheritDoc} */
    @Override
    public String equipped(String studentId, UUID organizationId) {
        try {
            SkinResponse response = caller.call(properties.roadmapAudience(), properties.roadmapReadScope(),
                    organizationId, token -> read(studentId, token));
            String skinId = response == null ? null : response.resolvedSkinId();
            if (skinId == null) {
                throw new RobotSkinUnavailableException("The Roadmap returned no robot skin", null);
            }
            return skinId;
        } catch (RestClientException failure) {
            throw new RobotSkinUnavailableException("The Roadmap could not read the robot skin", failure);
        }
    }

    /** {@inheritDoc} */
    @Override
    public void equip(String studentId, UUID organizationId, RobotSkin skin) {
        try {
            caller.call(properties.roadmapAudience(), properties.roadmapWriteScope(), organizationId,
                    token -> write(studentId, skin, token));
        } catch (HttpClientErrorException.BadRequest badRequest) {
            throw new UnknownRobotSkinException(badRequest);
        } catch (HttpClientErrorException.Forbidden forbidden) {
            if (isNotOwned(forbidden.getResponseBodyAsString())) {
                throw new RobotSkinNotOwnedException(forbidden);
            }
            throw new RobotSkinUnavailableException("The Roadmap refused the service call", forbidden);
        } catch (RestClientException failure) {
            throw new RobotSkinUnavailableException("The Roadmap could not equip the robot skin", failure);
        }
    }

    private static boolean isNotOwned(String body) {
        String lower = body == null ? "" : body.toLowerCase(Locale.ROOT);
        return NOT_OWNED_CODES.stream().anyMatch(lower::contains);
    }

    private SkinResponse read(String studentId, String token) {
        return http.get()
                .uri(properties.roadmapPath(), Map.of("studentId", studentId))
                .header("Authorization", "Bearer " + token)
                .retrieve()
                .body(SkinResponse.class);
    }

    private Boolean write(String studentId, RobotSkin skin, String token) {
        http.put()
                .uri(properties.roadmapPath(), Map.of("studentId", studentId))
                .header("Authorization", "Bearer " + token)
                .body(new EquipRequest(skin.name()))
                .retrieve()
                .toBodilessEntity();
        return Boolean.TRUE;
    }

    /**
     * Wire response of the skin read. The Roadmap wraps it in a {@code data} envelope; an unwrapped body is
     * accepted too. The variant is the Roadmap concern.
     * @param skinId identifier of the equipped skin, when the body is not wrapped
     * @param data the envelope content
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    private record SkinResponse(@JsonProperty("skin_id") String skinId, @JsonProperty("data") SkinResponse data) {

        String resolvedSkinId() {
            return data != null && data.skinId() != null ? data.skinId() : skinId;
        }
    }

    /**
     * Wire body of the equip call.
     * @param skinId identifier of the skin to equip
     */
    private record EquipRequest(@JsonProperty("skin_id") String skinId) {
    }
}
