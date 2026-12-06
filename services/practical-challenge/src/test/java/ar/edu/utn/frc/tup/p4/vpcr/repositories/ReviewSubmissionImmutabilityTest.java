package ar.edu.utn.frc.tup.p4.vpcr.repositories;

import ar.edu.utn.frc.tup.p4.vpcr.entities.ReviewCommentEntity;
import ar.edu.utn.frc.tup.p4.vpcr.entities.ReviewSubmissionEntity;
import org.hibernate.annotations.Immutable;
import org.junit.jupiter.api.Test;
import org.springframework.data.jpa.repository.JpaRepository;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ReviewSubmissionImmutabilityTest {
    @Test
    void submissionEntitiesAreImmutableAndExposeNoPublicSetters() {
        assertTrue(ReviewSubmissionEntity.class.isAnnotationPresent(Immutable.class));
        assertTrue(ReviewCommentEntity.class.isAnnotationPresent(Immutable.class));
        assertFalse(hasPublicSetter(ReviewSubmissionEntity.class));
        assertFalse(hasPublicSetter(ReviewCommentEntity.class));
        ReviewSubmissionEntity submission = ReviewSubmissionEntity.builder()
                .comments(new ArrayList<>()).build();
        assertThrows(UnsupportedOperationException.class, () -> submission.getComments().clear());
    }

    @Test
    void repositoriesExposePersistenceAndReadOperationsWithoutDeleteMethods() {
        assertFalse(JpaRepository.class.isAssignableFrom(ReviewSubmissionJpaRepository.class));
        assertFalse(JpaRepository.class.isAssignableFrom(ReviewCommentJpaRepository.class));
        assertFalse(hasPublicMethodNamed(ReviewSubmissionJpaRepository.class, "delete"));
        assertFalse(hasPublicMethodNamed(ReviewCommentJpaRepository.class, "delete"));
    }

    private boolean hasPublicSetter(Class<?> type) {
        return Arrays.stream(type.getMethods())
                .anyMatch(method -> Modifier.isPublic(method.getModifiers())
                        && method.getName().startsWith("set")
                        && method.getParameterCount() == 1);
    }

    private boolean hasPublicMethodNamed(Class<?> type, String name) {
        return Arrays.stream(type.getMethods()).map(Method::getName).anyMatch(name::equals);
    }
}
