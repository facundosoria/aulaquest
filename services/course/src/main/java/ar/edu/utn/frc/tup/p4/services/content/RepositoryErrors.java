package ar.edu.utn.frc.tup.p4.services.content;

import ar.edu.utn.frc.tup.p4.clients.GitHubRepositoryException;
import ar.edu.utn.frc.tup.p4.dtos.CourseErrorCodeDto;
import ar.edu.utn.frc.tup.p4.exceptions.CourseException;
import org.springframework.http.HttpStatus;

import java.util.Map;

/** The stable errors of GITHUB_REPO content, so every caller answers the same. */
final class RepositoryErrors {

    private RepositoryErrors() {
        // Static helper.
    }

    /**
     * @param failure what GitHub answered while resolving a repository
     * @return the error the client receives, with the failure kept as its cause
     */
    static CourseException fromGitHub(GitHubRepositoryException failure) {
        return switch (failure.getReason()) {
            case NOT_FOUND -> new CourseException(HttpStatus.UNPROCESSABLE_ENTITY,
                    CourseErrorCodeDto.COURSE_REPOSITORY_NOT_FOUND, Map.of(),
                    "The GitHub repository does not exist or is not public.", failure);
            case REF_NOT_FOUND -> new CourseException(HttpStatus.UNPROCESSABLE_ENTITY,
                    CourseErrorCodeDto.COURSE_REPOSITORY_REF_NOT_FOUND, Map.of(),
                    "The branch, tag or commit does not exist in the repository, or it has no commits.", failure);
            case RATE_LIMITED -> new CourseException(HttpStatus.SERVICE_UNAVAILABLE,
                    CourseErrorCodeDto.COURSE_GITHUB_RATE_LIMITED,
                    failure.getRetryAfterSeconds() == null ? Map.of()
                            : Map.of("retry_after_seconds", failure.getRetryAfterSeconds()),
                    "GitHub is limiting the requests of this service; retry later.", failure);
            case UNAVAILABLE -> new CourseException(HttpStatus.SERVICE_UNAVAILABLE,
                    CourseErrorCodeDto.COURSE_GITHUB_UNAVAILABLE, Map.of(),
                    "GitHub is not available; retry later.", failure);
            case TOKEN_REJECTED -> new CourseException(HttpStatus.UNPROCESSABLE_ENTITY,
                    CourseErrorCodeDto.COURSE_REPOSITORY_TOKEN_REJECTED, Map.of(),
                    "GitHub rejected the token: it is wrong, expired or cannot read this repository.", failure);
            case TOO_LARGE -> new CourseException(HttpStatus.UNPROCESSABLE_ENTITY,
                    CourseErrorCodeDto.COURSE_REPOSITORY_TOO_LARGE, Map.of(),
                    "The private repository is larger than what can be published.", failure);
        };
    }

    /**
     * @param failure what GitHub answered while reading a saved file
     * @return 404 SOURCE_GONE when GitHub lost the file, else as fromGitHub
     */
    static CourseException fromRawFile(GitHubRepositoryException failure) {
        if (failure.getReason() != GitHubRepositoryException.Reason.NOT_FOUND) {
            return fromGitHub(failure);
        }
        return new CourseException(HttpStatus.NOT_FOUND, CourseErrorCodeDto.COURSE_REPOSITORY_SOURCE_GONE,
                Map.of(), "GitHub no longer has this file: the repository was deleted or made private.", failure);
    }

    /**
     * @param retryAfterSeconds seconds until the content can be refreshed again
     * @return 429 for a refresh inside the cooldown of the content
     */
    static CourseException refreshTooSoon(long retryAfterSeconds) {
        return new CourseException(HttpStatus.TOO_MANY_REQUESTS,
                CourseErrorCodeDto.COURSE_REPOSITORY_REFRESH_TOO_SOON,
                Map.of("retry_after_seconds", retryAfterSeconds),
                "The repository was refreshed a moment ago; retry later.");
    }

    /**
     * @return 400 for a repository_token that is not a GitHub token
     */
    static CourseException tokenInvalid() {
        return new CourseException(HttpStatus.BAD_REQUEST, CourseErrorCodeDto.COURSE_REPOSITORY_TOKEN_INVALID,
                "The repository_token is not a GitHub personal access token.");
    }

    /**
     * @return 400 for selection rules that are not paths of a repository
     */
    static CourseException selectionInvalid() {
        return new CourseException(HttpStatus.BAD_REQUEST, CourseErrorCodeDto.COURSE_REPOSITORY_SELECTION_INVALID,
                "Each selected path must be a file or folder of the repository, at most "
                        + RepositorySelection.MAX_RULES + " of each kind.");
    }

    /**
     * @return 422 for a selection that leaves no file of the repository
     */
    static CourseException selectionEmpty() {
        return new CourseException(HttpStatus.UNPROCESSABLE_ENTITY,
                CourseErrorCodeDto.COURSE_REPOSITORY_SELECTION_EMPTY,
                "The selection leaves no file of the repository to publish.");
    }

    /**
     * @return 422 for a refresh of a private repository without a token
     */
    static CourseException tokenRequired() {
        return new CourseException(HttpStatus.UNPROCESSABLE_ENTITY,
                CourseErrorCodeDto.COURSE_REPOSITORY_TOKEN_REQUIRED,
                "The repository is private: refreshing it needs a token that can read it.");
    }

    /**
     * @return 404 for a file of a private repository that is not in the storage
     */
    static CourseException privateFileMissing() {
        return new CourseException(HttpStatus.NOT_FOUND,
                CourseErrorCodeDto.COURSE_REPOSITORY_PRIVATE_FILE_UNAVAILABLE,
                "This file of the private repository is not stored; refresh the repository with a token.");
    }

    /**
     * @return 404 for a path the saved tree does not have, or of the wrong kind
     */
    static CourseException pathNotFound() {
        return new CourseException(HttpStatus.NOT_FOUND, CourseErrorCodeDto.COURSE_REPOSITORY_PATH_NOT_FOUND,
                "The repository has no such file or folder.");
    }
}
