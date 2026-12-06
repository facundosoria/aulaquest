package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.ContentCopyEntity;

import java.util.UUID;

/**
 * HU89: las copias de contenido confirmadas, por desafio destino.
 */
public interface ContentCopyRepository extends NoDeleteRepository<ContentCopyEntity, UUID> {
}
