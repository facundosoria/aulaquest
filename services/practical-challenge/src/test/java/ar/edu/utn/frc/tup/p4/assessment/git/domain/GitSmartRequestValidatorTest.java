package ar.edu.utn.frc.tup.p4.assessment.git.domain;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Strict Smart HTTP path and query matching (GIT-001). */
class GitSmartRequestValidatorTest {

    private static final String PRIVATE_PATH = "/api/practical-challenge";

    private static final String PREFIX = PRIVATE_PATH + "/assessment/git/";

    private final GitSmartRequestValidator validator = new GitSmartRequestValidator(PRIVATE_PATH);

    private final UUID session = UUID.randomUUID();

    private String path(String suffix) {
        return PREFIX + session + "/repo.git" + suffix;
    }

    @Test
    void matchesTheTwoRefAdvertisements() {
        GitSmartRequest upload = validator.validate(path("/info/refs"), "service=git-upload-pack");
        GitSmartRequest receive = validator.validate(path("/info/refs"), "service=git-receive-pack");

        assertThat(upload.sessionId()).isEqualTo(session);
        assertThat(upload.service()).isEqualTo(GitService.INFO_REFS_UPLOAD);
        assertThat(receive.service()).isEqualTo(GitService.INFO_REFS_RECEIVE);
    }

    @Test
    void matchesTheTwoPackEndpoints() {
        assertThat(validator.validate(path("/git-upload-pack"), null).service()).isEqualTo(GitService.UPLOAD_PACK);
        assertThat(validator.validate(path("/git-receive-pack"), null).service()).isEqualTo(GitService.RECEIVE_PACK);
    }

    @Test
    void validatesOnlyTheLegalMethodAndEndpointPairs() {
        validator.validateMethod(path("/info/refs"), "service=git-upload-pack", "GET");
        validator.validateMethod(path("/git-upload-pack"), null, "POST");
        validator.validateMethod(path("/git-receive-pack"), null, "POST");
        assertThatThrownBy(() -> validator.validateMethod(path("/info/refs"), "service=git-upload-pack", "POST"))
                .isInstanceOf(GitProxyException.class);
        assertThatThrownBy(() -> validator.validateMethod(path("/git-upload-pack"), null, "GET"))
                .isInstanceOf(GitProxyException.class);
    }

    @Test
    void coversOnlyTheProxyFamily() {
        assertThat(validator.covers(path("/info/refs"))).isTrue();
        assertThat(validator.covers(PRIVATE_PATH + "/assessment/sessions/" + session + "/git/challenge")).isFalse();
        assertThat(validator.covers(null)).isFalse();
    }

    @Test
    void rejectsEncodedAndLiteralTraversal() {
        assertThatThrownBy(() -> validator.validate(PREFIX + session + "/%2e%2e/repo.git/info/refs", null))
                .isInstanceOf(GitProxyException.class);
        assertThatThrownBy(() -> validator.validate(PREFIX + session + "/../repo.git/info/refs", null))
                .isInstanceOf(GitProxyException.class);
        assertThatThrownBy(() -> validator.validate(PREFIX + session + "/./repo.git/info/refs", null))
                .isInstanceOf(GitProxyException.class);
        assertThatThrownBy(() -> validator.validate(PREFIX + session + "%2f/repo.git/info/refs", null))
                .isInstanceOf(GitProxyException.class);
        assertThatThrownBy(() -> validator.validate(PREFIX + session + "\\repo.git/info/refs", null))
                .isInstanceOf(GitProxyException.class);
        assertThatThrownBy(() -> validator.validate(PREFIX + session + "//repo.git/info/refs", null))
                .isInstanceOf(GitProxyException.class);
    }

    @Test
    void rejectsAnyOtherPath() {
        assertThatThrownBy(() -> validator.validate(path("/other"), null)).isInstanceOf(GitProxyException.class);
        assertThatThrownBy(() -> validator.validate(PREFIX + session + "/repo2.git/info/refs", null))
                .isInstanceOf(GitProxyException.class);
        assertThatThrownBy(() -> validator.validate(PREFIX + session + "/repo.git/info/refs/extra", null))
                .isInstanceOf(GitProxyException.class);
        assertThatThrownBy(() -> validator.validate("/api/practical-challenge/private/x/info/refs", null))
                .isInstanceOf(GitProxyException.class);
        assertThatThrownBy(() -> validator.validate(PREFIX + "not-a-uuid/repo.git/info/refs", null))
                .isInstanceOf(GitProxyException.class);
    }

    @Test
    void rejectsUnknownQueries() {
        assertThatThrownBy(() -> validator.validate(path("/info/refs"), "service=git-upload-pack&x=1"))
                .isInstanceOf(GitProxyException.class);
        assertThatThrownBy(() -> validator.validate(path("/info/refs"), "service=git-upload-pack&service=git-receive-pack"))
                .isInstanceOf(GitProxyException.class);
        assertThatThrownBy(() -> validator.validate(path("/info/refs"), "service=other"))
                .isInstanceOf(GitProxyException.class);
        assertThatThrownBy(() -> validator.validate(path("/info/refs"), "other=git-upload-pack"))
                .isInstanceOf(GitProxyException.class);
        assertThatThrownBy(() -> validator.validate(path("/info/refs"), "service=git-upload-pack+"))
                .isInstanceOf(GitProxyException.class);
        assertThatThrownBy(() -> validator.validate(path("/info/refs"), null))
                .isInstanceOf(GitProxyException.class);
        assertThatThrownBy(() -> validator.validate(path("/git-upload-pack"), "service=git-upload-pack"))
                .isInstanceOf(GitProxyException.class);
    }

    @Test
    void reportsTheNotFoundSlug() {
        GitProxyException failure = org.assertj.core.api.Assertions.catchThrowableOfType(
                () -> validator.validate(path("/other"), null), GitProxyException.class);
        assertThat(failure.failure()).isEqualTo(GitProxyFailure.PATH_NOT_FOUND);
    }
}
