package ar.edu.utn.frc.tup.p4.assessment.robotskin.infrastructure;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * Configuration of the bridge to the robot skins of the Roadmap and the Market. Both services are
 * reached through the gateway with a service token bound to the organization of the attempt.
 *
 * @param roadmapPath gateway path template of the Roadmap skin, with the {@code {studentId}} placeholder
 * @param roadmapAudience service-token audience of the Roadmap
 * @param roadmapReadScope scope that lets Practical read the equipped skin
 * @param roadmapWriteScope scope that lets Practical equip a skin
 * @param marketPath gateway path template of the Market ownership read, with the {@code {studentId}} placeholder
 * @param marketAudience service-token audience of the Market
 * @param marketScope scope that lets Practical read the owned skins
 * @param connectTimeout TCP connection timeout
 * @param readTimeout maximum response time of a peer
 */
@ConfigurationProperties(prefix = "app.assessment.robot-skin")
@SuppressWarnings("PMD.CommentSize")
public record RobotSkinProperties(String roadmapPath, String roadmapAudience, String roadmapReadScope,
        String roadmapWriteScope, String marketPath, String marketAudience, String marketScope,
        Duration connectTimeout, Duration readTimeout) {

    /** Placeholder of the student in the path templates. */
    public static final String STUDENT_PLACEHOLDER = "{studentId}";

    /** Validates every property at startup. */
    public RobotSkinProperties {
        requirePath(roadmapPath, "app.assessment.robot-skin.roadmap-path");
        requireText(roadmapAudience, "app.assessment.robot-skin.roadmap-audience");
        requireText(roadmapReadScope, "app.assessment.robot-skin.roadmap-read-scope");
        requireText(roadmapWriteScope, "app.assessment.robot-skin.roadmap-write-scope");
        requirePath(marketPath, "app.assessment.robot-skin.market-path");
        requireText(marketAudience, "app.assessment.robot-skin.market-audience");
        requireText(marketScope, "app.assessment.robot-skin.market-scope");
        requirePositive(connectTimeout, "app.assessment.robot-skin.connect-timeout");
        requirePositive(readTimeout, "app.assessment.robot-skin.read-timeout");
    }

    private static void requirePath(String value, String property) {
        requireText(value, property);
        if (!value.contains(STUDENT_PLACEHOLDER)) {
            throw new IllegalArgumentException(property + " must carry the student placeholder");
        }
    }

    private static void requireText(String value, String property) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(property + " cannot be blank");
        }
    }

    private static void requirePositive(Duration value, String property) {
        if (value == null || value.isZero() || value.isNegative()) {
            throw new IllegalArgumentException(property + " must be positive");
        }
    }
}
