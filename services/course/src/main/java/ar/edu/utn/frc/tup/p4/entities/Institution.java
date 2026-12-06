package ar.edu.utn.frc.tup.p4.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.util.UUID;

/**
 * Institution that owns Course Base.
 */
@Entity
@Table(name = "institution")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Institution {

    /** Maximum institution name length. */
    private static final int MAX_NAME_LENGTH = 200;

    /** Institution identifier. */
    @Id
    @GeneratedValue
    private UUID id;

    /** Institution name. */
    @Column(nullable = false, length = MAX_NAME_LENGTH)
    private String name;

    /** Whether the institution is active. */
    @Column(name = "is_active", nullable = false)
    private boolean active;

    /**
     * Creates an institution for persistence and tests.
     * @param institutionName institution name
     * @param institutionActive whether the institution can own Course Bases
     */
    public Institution(String institutionName, boolean institutionActive) {
        this.name = institutionName;
        this.active = institutionActive;
    }
}
