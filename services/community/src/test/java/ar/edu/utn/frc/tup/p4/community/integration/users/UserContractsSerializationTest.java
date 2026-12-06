package ar.edu.utn.frc.tup.p4.community.integration.users;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Unit tests verifying JSON serialization and deserialization contracts for users-service responses.
 */
class UserContractsSerializationTest {

    private ObjectMapper objectMapper;

    @BeforeEach
    void setUp() {
        objectMapper = new ObjectMapper();
        objectMapper.configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, true);
    }

    @Test
    @DisplayName("UserByIdResponse deserializes active found account with snake_case properties")
    void userByIdResponseDeserializesActiveAccount() throws Exception {
        final UUID userId = UUID.randomUUID();
        final String json = String.format("""
                {
                  "user_id": "%s",
                  "found": true,
                  "first_names": "Alan",
                  "last_names": "Turing",
                  "account_status": "ACTIVE",
                  "extra_ignored_field": "some-value"
                }
                """, userId);

        final UserByIdResponse response = objectMapper.readValue(json, UserByIdResponse.class);

        assertThat(response.userId()).isEqualTo(userId);
        assertThat(response.found()).isTrue();
        assertThat(response.firstNames()).isEqualTo("Alan");
        assertThat(response.lastNames()).isEqualTo("Turing");
        assertThat(response.accountStatus()).isEqualTo("ACTIVE");
    }

    @Test
    @DisplayName("UserByIdResponse deserializes missing account with found false")
    void userByIdResponseDeserializesMissingAccount() throws Exception {
        final UUID userId = UUID.randomUUID();
        final String json = String.format("""
                {
                  "user_id": "%s",
                  "found": false
                }
                """, userId);

        final UserByIdResponse response = objectMapper.readValue(json, UserByIdResponse.class);

        assertThat(response.userId()).isEqualTo(userId);
        assertThat(response.found()).isFalse();
        assertThat(response.firstNames()).isNull();
        assertThat(response.lastNames()).isNull();
        assertThat(response.accountStatus()).isNull();
    }

    @Test
    @DisplayName("MiniProfileByIdRow deserializes profile with avatar and github username")
    void miniProfileByIdRowDeserializesProfile() throws Exception {
        final UUID userId = UUID.randomUUID();
        final String json = String.format("""
                {
                  "id": "%s",
                  "found": true,
                  "first_names": "Grace",
                  "last_names": "Hopper",
                  "github_username": "ghopper",
                  "avatar_url": "https://s3.local/hopper.png",
                  "unknown_column": "ignored"
                }
                """, userId);

        final MiniProfileByIdRow row = objectMapper.readValue(json, MiniProfileByIdRow.class);

        assertThat(row.id()).isEqualTo(userId);
        assertThat(row.found()).isTrue();
        assertThat(row.firstNames()).isEqualTo("Grace");
        assertThat(row.lastNames()).isEqualTo("Hopper");
        assertThat(row.githubUsername()).isEqualTo("ghopper");
        assertThat(row.avatarUrl()).isEqualTo("https://s3.local/hopper.png");
    }

    @Test
    @DisplayName("MiniProfileByIdRow deserializes not found profile gracefully")
    void miniProfileByIdRowDeserializesNotFound() throws Exception {
        final UUID userId = UUID.randomUUID();
        final String json = String.format("""
                {
                  "id": "%s",
                  "found": false
                }
                """, userId);

        final MiniProfileByIdRow row = objectMapper.readValue(json, MiniProfileByIdRow.class);

        assertThat(row.id()).isEqualTo(userId);
        assertThat(row.found()).isFalse();
        assertThat(row.firstNames()).isNull();
        assertThat(row.githubUsername()).isNull();
    }

    @Test
    @DisplayName("AuthorSummary named factory creates summary without avatar")
    void authorSummaryFactoryAndFallback() {
        final AuthorSummary summary = AuthorSummary.named("Linus Torvalds");
        assertThat(summary.displayName()).isEqualTo("Linus Torvalds");
        assertThat(summary.avatarUrl()).isNull();

        final AuthorSummary withAvatar = new AuthorSummary("Linus Torvalds", "https://avatar.png");
        assertThat(withAvatar.displayName()).isEqualTo("Linus Torvalds");
        assertThat(withAvatar.avatarUrl()).isEqualTo("https://avatar.png");

        final AuthorSummary fallback = AuthorSummary.named(UserDisplayNames.FALLBACK);
        assertThat(fallback.displayName()).isEqualTo(UserDisplayNames.FALLBACK);
    }

    @Test
    @DisplayName("UserMiniProfile deserializes and serializes wire contract in snake_case")
    void userMiniProfileDeserializesAndSerializesSnakeCaseContract() throws Exception {
        final UUID id = UUID.fromString("11111111-2222-3333-4444-555555555555");
        final String json = """
                {
                  "id": "11111111-2222-3333-4444-555555555555",
                  "first_names": "Margaret",
                  "last_names": "Hamilton",
                  "github_username": "mhamilton",
                  "avatar_url": "https://s3.local/avatar.png",
                  "banner_url": "https://s3.local/banner.png",
                  "description": "Lead Apollo software engineer",
                  "extra_profile_metadata": "ignored"
                }
                """;

        final UserMiniProfile profile = objectMapper.readValue(json, UserMiniProfile.class);

        assertThat(profile.id()).isEqualTo(id);
        assertThat(profile.firstNames()).isEqualTo("Margaret");
        assertThat(profile.lastNames()).isEqualTo("Hamilton");
        assertThat(profile.githubUsername()).isEqualTo("mhamilton");
        assertThat(profile.avatarUrl()).isEqualTo("https://s3.local/avatar.png");
        assertThat(profile.bannerUrl()).isEqualTo("https://s3.local/banner.png");
        assertThat(profile.description()).isEqualTo("Lead Apollo software engineer");

        final String serialized = objectMapper.writeValueAsString(profile);
        assertThat(serialized)
                .contains("\"id\":\"11111111-2222-3333-4444-555555555555\"")
                .contains("\"first_names\":\"Margaret\"")
                .contains("\"last_names\":\"Hamilton\"")
                .contains("\"github_username\":\"mhamilton\"")
                .contains("\"avatar_url\":\"https://s3.local/avatar.png\"")
                .contains("\"banner_url\":\"https://s3.local/banner.png\"")
                .contains("\"description\":\"Lead Apollo software engineer\"");
    }
}
