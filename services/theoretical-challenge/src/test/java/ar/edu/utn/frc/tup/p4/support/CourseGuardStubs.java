package ar.edu.utn.frc.tup.p4.support;

import ar.edu.utn.frc.tup.p4.exceptions.TheoryErrorCode;
import ar.edu.utn.frc.tup.p4.exceptions.TheoryException;
import ar.edu.utn.frc.tup.p4.services.CourseBankGuard;

import java.util.function.Supplier;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;

/** Stubs of a mocked {@link CourseBankGuard} for the tests that give the course membership for granted. */
public final class CourseGuardStubs {

    private CourseGuardStubs() {
    }

    /**
     * Makes the mocked guard treat {@code userId} as a teacher of no course: listing a course is a 403 and a single
     * question is the 404 of a missing one.
     *
     * @param guard  the mocked guard
     * @param userId the user that is not a teacher of the course
     */
    public static void strangerToEveryCourse(final CourseBankGuard guard, final String userId) {
        final org.mockito.stubbing.Answer<Object> hidden = call -> {
            throw ((Supplier<? extends RuntimeException>) call.getArgument(3)).get();
        };
        doAnswer(hidden).when(guard).requireItemReader(any(), any(), eq(userId), any());
        doAnswer(hidden).when(guard).requireItemWriter(any(), any(), eq(userId), any());
        doThrow(new TheoryException(TheoryErrorCode.FORBIDDEN, CourseBankGuard.REJECTION))
                .when(guard).requireReader(any(), any(), eq(userId));
        doThrow(new TheoryException(TheoryErrorCode.FORBIDDEN, CourseBankGuard.REJECTION))
                .when(guard).requireWriter(any(), any(), eq(userId));
    }
}
