package ar.edu.utn.frc.tup.p4.community.shared.exceptions;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.function.Function;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.http.HttpStatus;

class CommunityExceptionTest {

    static Stream<Arguments> factories() {
        return Stream.of(
                of(CommunityException::notFound, ErrorTypes.NOT_FOUND, HttpStatus.NOT_FOUND),
                of(CommunityException::accessDenied, ErrorTypes.ACCESS_DENIED, HttpStatus.FORBIDDEN),
                of(CommunityException::validationFailed, ErrorTypes.VALIDATION_FAILED,
                        HttpStatus.UNPROCESSABLE_CONTENT),
                of(CommunityException::conflict, ErrorTypes.CONFLICT, HttpStatus.CONFLICT),
                of(CommunityException::communityReadOnly, ErrorTypes.COMMUNITY_READ_ONLY, HttpStatus.CONFLICT),
                of(CommunityException::selfVote, ErrorTypes.SELF_VOTE, HttpStatus.UNPROCESSABLE_CONTENT),
                of(CommunityException::attachmentTooLarge, ErrorTypes.ATTACHMENT_TOO_LARGE,
                        HttpStatus.CONTENT_TOO_LARGE),
                of(CommunityException::attachmentTypeNotAllowed, ErrorTypes.ATTACHMENT_TYPE_NOT_ALLOWED,
                        HttpStatus.UNSUPPORTED_MEDIA_TYPE),
                of(CommunityException::challengeNotFound, ErrorTypes.CHALLENGE_NOT_FOUND,
                        HttpStatus.UNPROCESSABLE_CONTENT),
                of(CommunityException::challengeNotPublished, ErrorTypes.CHALLENGE_NOT_PUBLISHED,
                        HttpStatus.UNPROCESSABLE_CONTENT),
                of(CommunityException::resolutionNotAllowedYet, ErrorTypes.RESOLUTION_NOT_ALLOWED_YET,
                        HttpStatus.FORBIDDEN),
                of(detail -> CommunityException.serviceUnavailable(detail, null), ErrorTypes.SERVICE_UNAVAILABLE,
                        HttpStatus.SERVICE_UNAVAILABLE));
    }

    private static Arguments of(final Function<String, CommunityException> factory, final String slug,
            final HttpStatus status) {
        return Arguments.of(factory, slug, status);
    }

    @ParameterizedTest
    @MethodSource("factories")
    void factoryUsesItsSlugAndDefaultStatus(final Function<String, CommunityException> factory,
            final String slug, final HttpStatus status) {
        final CommunityException ex = factory.apply("some detail");

        assertEquals(slug, ex.getType());
        assertEquals(status, ex.getStatus());
        assertEquals("some detail", ex.getMessage());
        assertNull(ex.getRetryAfterSeconds());
    }

    @Test
    void serviceUnavailableKeepsTheRetryHint() {
        assertEquals(30, CommunityException.serviceUnavailable("down", 30).getRetryAfterSeconds());
    }

    @Test
    void typeUriIsTheBaseFollowedByTheSlug() {
        assertEquals("https://tpi.utn.frc/errors/conflict", ErrorTypes.uri(ErrorTypes.CONFLICT));
    }
}
