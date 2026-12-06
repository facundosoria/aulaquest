package ar.edu.utn.frc.tup.p4.workspace.authoringgit.proxy.web;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Exact teacher Git route matching. */
class TeacherGitRouteValidatorTest {

    private static final String PRIVATE = "/api/practical-challenge";

    private static final String CHALLENGE = "8f1d0c2e-8d0d-4a38-9c2b-71b52c5f0b4a";

    private final TeacherGitRouteValidator validator = new TeacherGitRouteValidator(PRIVATE);

    @Test
    void matchesTheFourCanonicalEndpoints() {
        assertThat(validator.validate(path("/info/refs"), "service=git-upload-pack").service())
                .isEqualTo(TeacherGitService.INFO_REFS_UPLOAD);
        assertThat(validator.validate(path("/info/refs"), "service=git-receive-pack").service())
                .isEqualTo(TeacherGitService.INFO_REFS_RECEIVE);
        assertThat(validator.validate(path("/git-upload-pack"), null).service())
                .isEqualTo(TeacherGitService.UPLOAD_PACK);
        assertThat(validator.validate(path("/git-receive-pack"), null).service())
                .isEqualTo(TeacherGitService.RECEIVE_PACK);
    }

    @Test
    void coversOnlyTheCanonicalRouteFamily() {
        assertThat(validator.covers(path("/info/refs"))).isTrue();
        assertThat(validator.covers(PRIVATE + "/challenges/" + CHALLENGE
                + "/git-local/authorizations")).isFalse();
        assertThat(validator.covers(path("/../info/refs"))).isTrue();
    }

    @Test
    void rejectsTraversalEncodedCharactersAndExtraSegments() {
        for (String bad : new String[]{
                path("/../info/refs"),
                path("/%2e%2e/info/refs"),
                path("/info/refs/"),
                path("//info/refs"),
                path("/info/refs;x"),
                path("/other/info/refs"),
                path("/info/refs\\x")}) {
            assertThatThrownBy(() -> validator.validate(bad, "service=git-upload-pack"))
                    .as(bad)
                    .isInstanceOf(TeacherGitRouteException.class);
        }
    }

    @Test
    void rejectsWrongServiceAndPackQueries() {
        assertThatThrownBy(() -> validator.validate(path("/info/refs"), "service=git-daemon"))
                .isInstanceOf(TeacherGitRouteException.class);
        assertThatThrownBy(() -> validator.validate(path("/info/refs"), "service=git-upload-pack&x=1"))
                .isInstanceOf(TeacherGitRouteException.class);
        assertThatThrownBy(() -> validator.validate(path("/git-receive-pack"), "service=git-receive-pack"))
                .isInstanceOf(TeacherGitRouteException.class);
    }

    @Test
    void rejectsTheAssessmentRepositorySegmentAndUnsafeChallengeIds() {
        assertThatThrownBy(() -> validator.validate(PRIVATE + "/challenges/" + CHALLENGE
                + "/git-local/repo.git/info/refs", "service=git-upload-pack"))
                .isInstanceOf(TeacherGitRouteException.class);
        assertThatThrownBy(() -> validator.validate(PRIVATE + "/challenges/../git-local/repository.git/info/refs",
                "service=git-upload-pack")).isInstanceOf(TeacherGitRouteException.class);
    }

    @Test
    void enforcesTheEndpointsMethod() {
        validator.validateMethod(path("/info/refs"), "service=git-upload-pack", "GET");
        validator.validateMethod(path("/git-receive-pack"), null, "POST");
        assertThatThrownBy(() -> validator.validateMethod(path("/info/refs"), "service=git-upload-pack", "POST"))
                .isInstanceOf(TeacherGitRouteException.class);
        assertThatThrownBy(() -> validator.validateMethod(path("/git-receive-pack"), null, "GET"))
                .isInstanceOf(TeacherGitRouteException.class);
    }

    private String path(String suffix) {
        return PRIVATE + "/challenges/" + CHALLENGE + "/git-local/repository.git" + suffix;
    }
}
