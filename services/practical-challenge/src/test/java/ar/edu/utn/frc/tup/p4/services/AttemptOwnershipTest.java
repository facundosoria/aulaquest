package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class AttemptOwnershipTest {

    @Test
    void recognizesTheAttemptOwner() {
        assertThat(AttemptOwnership.isOwner(attempt("student-1"), "student-1")).isTrue();
    }

    @Test
    void rejectsADifferentStudent() {
        assertThat(AttemptOwnership.isOwner(attempt("student-1"), "student-2")).isFalse();
    }

    @Test
    void rejectsAMissingCallerIdentity() {
        assertThat(AttemptOwnership.isOwner(attempt("student-1"), null)).isFalse();
    }

    @Test
    void rejectsAnAttemptWithoutAnOwner() {
        assertThat(AttemptOwnership.isOwner(attempt(null), null)).isFalse();
    }

    private AttemptEntity attempt(String studentId) {
        return AttemptEntity.builder().studentId(studentId).build();
    }
}
