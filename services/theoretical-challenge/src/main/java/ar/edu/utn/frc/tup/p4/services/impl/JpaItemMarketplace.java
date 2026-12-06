package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.dtos.common.PageResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.marketplace.ItemSharingResponse;
import ar.edu.utn.frc.tup.p4.dtos.marketplace.MarketplaceItemResponse;
import ar.edu.utn.frc.tup.p4.entities.ItemEntity;
import ar.edu.utn.frc.tup.p4.entities.ItemVersionEntity;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.models.ReadableContent;
import ar.edu.utn.frc.tup.p4.models.SharingScope;
import ar.edu.utn.frc.tup.p4.repositories.ItemRepository;
import ar.edu.utn.frc.tup.p4.security.OwnershipDeniedException;
import ar.edu.utn.frc.tup.p4.services.ItemMarketplace;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.util.UUID;

/**
 * HU89: publicar, buscar y copiar preguntas del banco entre profesores.
 *
 * <p>Solo se publican preguntas del banco: las copias de un contenido (HU50) no estan en el banco
 * de nadie. Una pregunta ajena, dada de baja o que no existe responde 404, igual que en el resto
 * del banco (HU11, D8): el endpoint no sirve para averiguar que ids existen.</p>
 *
 * <p>El catalogo nunca muestra la clave de correccion: cada pregunta se arma como la veria un
 * alumno ({@link VisiblePayload#preview}).</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
@Transactional
public class JpaItemMarketplace implements ItemMarketplace {

    /** TIP-02: mezcla privada y estable entre lecturas. */
    private final ShuffleSeed shuffleSeed;

    /** Preguntas del banco y del catalogo. */
    private final ItemRepository items;

    /** HU89: cada intento de copia, en su propia transaccion. */
    private final ItemMarketplaceCopier copier;

    /** Para leer el payload y el criterio guardados como texto. */
    private final JsonMapper mapper;

    /** La hora de la aplicacion (CI-76). */
    private final Clock clock;

    /** HU111: la autoria no reemplaza el permiso actual de escritura del curso. */
    private final BankItemAccess bankAccess;

    /**
     * Publica la pregunta, o deja la publicacion que ya tenia.
     *
     * @param organizationId HU112: the caller's organization, from the validated gateway context
     * @param itemId   la pregunta
     * @param authorId el profesor dueno
     * @param scope    HU112: who sees the publication
     * @return la publicacion activa
     */
    @Override
    public ItemSharingResponse share(final UUID organizationId, final Long itemId, final String authorId,
                                     final SharingScope scope) {
        final ItemEntity item = ownBankItem(organizationId, itemId, authorId);
        item.share(UUID.randomUUID(), scope, clock.instant());
        final ItemEntity saved = items.save(item);
        return new ItemSharingResponse(saved.getId(), saved.getSharingId(), saved.getSharedAt(),
                saved.getSharingScope());
    }

    /**
     * La retira del catalogo; si no estaba publicada no guarda nada.
     *
     * @param organizationId HU112: the caller's organization, from the validated gateway context
     * @param itemId   la pregunta
     * @param authorId el profesor dueno
     */
    @Override
    public void withdraw(final UUID organizationId, final Long itemId, final String authorId) {
        final ItemEntity item = ownBankItem(organizationId, itemId, authorId);
        if (item.isShared()) {
            item.withdraw();
            items.save(item);
        }
    }

    /**
     * Una pagina del catalogo, con la misma busqueda sin acentos que el banco (HU58).
     *
     * <p>HU112: the caller's organization plus what other organizations shared as {@code PLATFORM}; the
     * author of a question of another organization is not shown.</p>
     *
     * @param organizationId HU112: the caller's organization, from the validated gateway context
     * @param type   tipo de la version vigente, o {@code null}
     * @param q      termino de busqueda, o {@code null}
     * @param author el profesor que publico, o {@code null}
     * @param page   numero de pagina, base 0
     * @param size   tamano de pagina
     * @return la pagina, sin claves de correccion
     */
    @Override
    @Transactional(readOnly = true)
    public PageResponseDto<MarketplaceItemResponse> search(final UUID organizationId, final ItemType type,
                                                           final String q, final String author,
                                                           final int page, final int size) {
        PageOffsets.requireFits(page, size);
        final String authorFilter = author == null || author.isBlank() ? null : author.trim();
        return PageResponseDto.of(items.searchMarketplace(organizationId, type, authorFilter,
                        ItemListingQuery.likePattern(q), PageRequest.of(page, size))
                .map(version -> row(version, organizationId)));
    }

    /**
     * Copia la version vigente de una pregunta publicada, o devuelve la copia viva que ya hizo.
     *
     * <p>Fuera de la transaccion de la clase a proposito, como la importacion de HU84: si un doble
     * clic simultaneo pierde contra el indice, la copia ganadora se lee en una transaccion nueva y
     * se devuelve con 200. Si el choque fue con otra regla, el reintento no la encuentra y vuelve
     * a fallar igual.</p>
     *
     * @param organizationId HU112: the caller's organization, where the copy is born
     * @param itemId      la pregunta publicada
     * @param professorId el profesor que copia
     * @param cohortId    HU111: el curso del banco al que se copia
     * @return la pregunta en su banco, y si se creo en este llamado
     */
    @Override
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public Copy copy(final UUID organizationId, final Long itemId, final String professorId, final UUID cohortId) {
        try {
            return copier.copy(organizationId, itemId, professorId, cohortId);
        } catch (DataIntegrityViolationException collision) {
            log.info("[HU89] Copia simultanea de la pregunta {} por {}: se devuelve la que gano", itemId, professorId);
            return copier.copy(organizationId, itemId, professorId, cohortId);
        }
    }

    /**
     * Una pregunta del banco del profesor, viva y que no es la copia de un contenido.
     *
     * @param organizationId HU112: the caller's organization
     * @param itemId   la pregunta
     * @param authorId el profesor que tiene que ser su dueno
     * @return la pregunta
     */
    private ItemEntity ownBankItem(final UUID organizationId, final Long itemId, final String authorId) {
        items.lockForEdit(itemId);
        final ItemEntity owned = items.findByIdAndOrganizationIdAndAuthorIdAndDeletedAtIsNull(itemId, organizationId, authorId)
                // Una pregunta unica de un cuestionario no es del banco: no se publica.
                .filter(item -> !item.isCopy() && item.isInBank())
                .orElseThrow(() -> {
                    final String message = "no existe la pregunta " + itemId;
                    return items.existsById(itemId)
                            && !items.existsByIdAndOrganizationIdAndAuthorId(itemId, organizationId, authorId)
                            ? new OwnershipDeniedException(HttpStatus.NOT_FOUND, message)
                            : new ResponseStatusException(HttpStatus.NOT_FOUND, message);
                });
        bankAccess.requireWritable(owned, authorId);
        return owned;
    }

    /**
     * One catalogue row as the caller sees it.
     *
     * @param version        the current version of a shared question
     * @param organizationId HU112: the caller's organization; the author of another one is not revealed
     * @return the row, without answer keys
     */
    private MarketplaceItemResponse row(final ItemVersionEntity version, final UUID organizationId) {
        final ItemEntity item = version.getItem();
        final String author = organizationId.equals(item.getOrganizationId()) ? item.getAuthorId() : null;
        final ReadableContent.Question readable = new ReadableContent.Question(version.getId(),
                version.getStatement(), version.getType().name(), null,
                mapper.readTree(version.getPayload()), mapper.readTree(version.getCriterion()));
        return new MarketplaceItemResponse(item.getId(), version.getId(), version.getType(), version.getStatement(),
                VisiblePayload.preview(readable, shuffleSeed.derive("preview:" + readable.itemVersionId())), author, item.getSharingId(),
                item.getSharedAt(), item.getSharingScope());
    }
}
