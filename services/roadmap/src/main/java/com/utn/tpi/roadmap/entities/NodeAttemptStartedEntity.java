package com.utn.tpi.roadmap.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.SQLRestriction;
import org.hibernate.annotations.TenantId;

import java.time.Instant;
import java.util.UUID;

/**
 * Table {@code node_attempt_started}: a student started an attempt on a node.
 * Written once per (node, student) when the motor gate approves.
 * Logical delete column kept for the RF-NFR-01 convention.
 */
@Entity
@Table(name = "node_attempt_started")
@SQLRestriction("deleted_at IS NULL")
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class NodeAttemptStartedEntity {

    /** Owning organization. */
    @TenantId
    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    /** Identifier. */
    @Id
    @GeneratedValue
    private UUID id;

    /** Cohort (Courses, courseCohortId) the attempt was approved for. */
    @Column(name = "course_cohort_id", nullable = false, updatable = false)
    private UUID courseCohortId;

    /** Node of the attempt. */
    @Column(name = "node_id", nullable = false, updatable = false)
    private UUID nodeId;

    /** Student who started it. */
    @Column(name = "student_id", nullable = false, updatable = false)
    private UUID studentId;

    /** First time the gate approved an attempt of this student on this node. */
    @CreationTimestamp
    @Column(name = "first_seen_at", nullable = false, updatable = false)
    private Instant firstSeenAt;

    /** Logical delete moment; null while current. */
    @Column(name = "deleted_at")
    private Instant deletedAt;
}
