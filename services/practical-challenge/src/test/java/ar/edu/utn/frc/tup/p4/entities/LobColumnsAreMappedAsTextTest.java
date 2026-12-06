package ar.edu.utn.frc.tup.p4.entities;

import jakarta.persistence.EntityManagerFactory;

import org.hibernate.engine.spi.SessionFactoryImplementor;
import org.hibernate.persister.entity.EntityPersister;
import org.hibernate.type.BasicType;
import org.hibernate.type.SqlTypes;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;

import java.sql.Types;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

/**
 * Guards the mapping of the columns the baseline declared as PostgreSQL large
 * objects: they must be text, never a large object. PostgreSQL refuses to read
 * a large object outside a transaction, and the read paths of this module run
 * in autocommit, so a @Lob mapping breaks every read. The test asserts the
 * Hibernate JDBC type of each attribute, so reintroducing @Lob fails the
 * suite. It runs on H2, so it proves the mapping, not the PostgreSQL runtime
 * behavior of the large object (that is covered by the production migration).
 */
@DataJpaTest(properties = "spring.jpa.hibernate.ddl-auto=create-drop")
class LobColumnsAreMappedAsTextTest {

    /**
     * JDBC type codes that identify a large object mapping.
     */
    private static final List<Integer> LARGE_OBJECT_TYPE_CODES = List.of(
            SqlTypes.BLOB,
            SqlTypes.CLOB,
            SqlTypes.NCLOB,
            SqlTypes.MATERIALIZED_BLOB,
            SqlTypes.MATERIALIZED_CLOB,
            SqlTypes.MATERIALIZED_NCLOB);

    @Autowired
    private EntityManagerFactory entityManagerFactory;

    @Test
    void statementIsMappedAsText() {
        assertTextMapping(PracticalChallengeEntity.class, "statement");
    }

    @Test
    void theFrozenCompositionOfAPublicationIsMappedAsText() {
        assertTextMapping(ar.edu.utn.frc.tup.p4.publication.infrastructure.PublicationEntity.class, "compositionJson");
    }

    @Test
    void testExecutionMessagesAreMappedAsText() {
        assertTextMapping(TestExecutionEntity.class, "errorMessage");
        assertTextMapping(TestExecutionEntity.class, "failureMessage");
    }

    @Test
    void llmCorrectionMessageIsMappedAsText() {
        assertTextMapping(LlmCorrectionEntity.class, "message");
    }

    @Test
    void teacherCorrectionDescriptionIsMappedAsText() {
        assertTextMapping(TeacherCorrectionEntity.class, "description");
    }

    private void assertTextMapping(Class<?> entityClass, String attributeName) {
        SessionFactoryImplementor sessionFactory = entityManagerFactory.unwrap(SessionFactoryImplementor.class);
        EntityPersister persister = sessionFactory.getMappingMetamodel().getEntityDescriptor(entityClass);
        BasicType<?> type = (BasicType<?>) persister.getPropertyType(attributeName);
        int jdbcTypeCode = type.getJdbcType().getJdbcTypeCode();

        assertEquals(Types.LONGVARCHAR, jdbcTypeCode,
                entityClass.getSimpleName() + "." + attributeName + " must be text (long varchar)");
        assertFalse(LARGE_OBJECT_TYPE_CODES.contains(jdbcTypeCode),
                entityClass.getSimpleName() + "." + attributeName + " must not be a large object");
    }
}
