package ar.edu.utn.frc.tup.p4.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * Programming language supported by the profile catalog.
 */
@Entity
@Table(name = "languages")
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class LanguageEntity {

    /**
     * Fixed length of the UUID identifiers of this domain.
     */
    private static final int ID_LENGTH = 36;

    /**
     * Maximum length of the language name.
     */
    private static final int NAME_LENGTH = 30;

    /**
     * Language identifier.
     */
    @Id
    @Column(name = "language_id", nullable = false, updatable = false, length = ID_LENGTH)
    private String id;

    /**
     * Language name (matches {@code ProgrammingLanguage}).
     */
    @Column(nullable = false, unique = true, length = NAME_LENGTH)
    private String name;
}
