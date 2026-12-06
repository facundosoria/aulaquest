package com.utn.socialnotifications.notifications.integration.profile;

import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Service;

/**
 * In-memory stub implementation of {@link PerfilStatusProvider}.
 * Used for dev and testing until REST/Event integration is defined.
 */
@Service
@SuppressWarnings({"PMD.CommentSize", "PMD.AtLeastOneConstructor"})
public class InMemoryPerfilStatusProvider implements PerfilStatusProvider {

    /** List of students to return. */
    private final List<StudentAccountStatus> stubbedStudents = new ArrayList<>();

    /** Flag to simulate errors. */
    private boolean failNextCall;

    @Override
    public final List<StudentAccountStatus> findActiveStudentsStatus() {
        if (failNextCall) {
            failNextCall = false;
            throw new IllegalStateException("Simulated external source failure");
        }
        return new ArrayList<>(stubbedStudents);
    }

    /**
     * Configures the stub with a specific list of students.
     *
     * @param students list of students to return in subsequent calls.
     */
    public final void configure(final List<StudentAccountStatus> students) {
        this.stubbedStudents.clear();
        if (students != null) {
            this.stubbedStudents.addAll(students);
        }
    }

    /**
     * Clears the current stub configuration.
     */
    public final void clear() {
        this.stubbedStudents.clear();
        this.failNextCall = false;
    }

    /**
     * Instructs the stub to simulate an integration failure on the next call.
     * Useful for testing BR-03 (explicit error propagation).
     */
    public final void simulateFailureOnNextCall() {
        this.failNextCall = true;
    }
}
