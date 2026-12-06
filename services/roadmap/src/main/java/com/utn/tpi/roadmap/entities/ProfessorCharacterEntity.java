package com.utn.tpi.roadmap.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.SQLRestriction;
import org.hibernate.annotations.TenantId;

import java.time.Instant;
import java.util.UUID;

/**
 * Tabla {@code professor_character}: avatar 3D y diálogos del profesor.
 * Uno por profesor y por organización. El {@code avatar} y {@code dialogues}
 * son estructuras JSON del front.
 */
@Entity
@Table(name = "professor_character")
@SQLRestriction("deleted_at IS NULL")
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class ProfessorCharacterEntity extends BaseEntity {

    /** Tope de la estructura serializada del front (largo de la columna). */
    public static final int JSON_MAX_LENGTH = 2000;

    /** Organización dueña del personaje del profesor. */
    @TenantId
    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    /** Profesor dueño del personaje. */
    @Column(name = "professor_id", nullable = false)
    private UUID professorId;

    /** Configuración del avatar 3D serializada como JSON. */
    @Column(name = "avatar", nullable = false, length = JSON_MAX_LENGTH)
    private String avatar;

    /** Lista de frases de diálogo serializada como JSON. */
    @Column(name = "dialogues", nullable = false, length = JSON_MAX_LENGTH)
    private String dialogues;

    /** Última escritura. */
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    /**
     * Reemplaza el avatar y los diálogos del profesor.
     * @param avatarJson JSON del avatar
     * @param dialoguesJson JSON de los diálogos
     * @param writtenAt momento de la escritura
     */
    public void replace(String avatarJson, String dialoguesJson, Instant writtenAt) {
        this.avatar = avatarJson;
        this.dialogues = dialoguesJson;
        this.updatedAt = writtenAt;
    }
}
