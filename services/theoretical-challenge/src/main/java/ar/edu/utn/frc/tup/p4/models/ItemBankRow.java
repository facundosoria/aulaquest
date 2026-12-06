package ar.edu.utn.frc.tup.p4.models;

import java.time.Instant;
import java.util.UUID;

/**
 * Una fila del banco como la arma la consulta del listado (HU58), antes de sumarle sus categorias
 * (HU110). Las categorias no salen de esa consulta: se leen en lote para toda la pagina.
 *
 * @param itemId         identificador inmutable del item
 * @param itemVersionId  identificador de la version vigente
 * @param versionNumber  numero correlativo de la version vigente
 * @param statement      enunciado o consigna
 * @param type           tipo de la version vigente
 * @param authorId       identificador del autor
 * @param totalVersions  cantidad total de versiones
 * @param createdAt      fecha y hora de creacion de la version vigente
 * @param usedInContents HU50: en cuantos contenidos se copio la pregunta
 * @param sharingId      HU89: la publicacion activa en el catalogo, o null
 * @param sharedAt       HU89: la fecha de la publicacion activa, o null
 * @param courseCohortId HU111: el curso de la pregunta, o null si es anterior a HU111
 */
public record ItemBankRow(Long itemId, Long itemVersionId, Integer versionNumber, String statement, ItemType type,
                          String authorId, Integer totalVersions, Instant createdAt, Long usedInContents,
                          UUID sharingId, Instant sharedAt, UUID courseCohortId) {
}
