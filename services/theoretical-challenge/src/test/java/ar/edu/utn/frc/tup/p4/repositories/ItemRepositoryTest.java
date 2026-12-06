package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.entities.ItemEntity;
import ar.edu.utn.frc.tup.p4.entities.ItemVersionEntity;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

@SpringBootTest
@Transactional
class ItemRepositoryTest {

    @Autowired
    private EntityManager entityManager;

    @Autowired
    private ItemRepository itemRepository;

    @Autowired
    private ItemVersionRepository itemVersionRepository;

    /** Una version de opcion multiple valida, para tests que no ejercitan HU12 puntualmente. */
    private static ItemVersionEntity addVersion(final ItemEntity item, final String statement) {
        return item.addVersion(statement, ItemType.MULTIPLE_CHOICE,
                "{\"options\":[\"a\",\"b\"]}", "{\"correct_index\":0}", Instant.now());
    }

    @Test
    @DisplayName("Persisting an ItemEntity cascades and persists its initial ItemVersionEntity")
    void savingItem_cascadesAndSavesInitialVersion() {
        ItemEntity item = new ItemEntity(TestOrganizations.PRIMARY, "author-1", Instant.now());
        addVersion(item, "Initial Statement");

        ItemEntity saved = itemRepository.save(item);
        entityManager.flush();
        entityManager.clear();

        ItemEntity found = itemRepository.findById(saved.getId()).orElseThrow();
        assertNotNull(found.getId());
        assertEquals("author-1", found.getAuthorId());
        assertEquals(1, found.getVersions().size());

        ItemVersionEntity v1 = found.getVersions().get(0);
        assertNotNull(v1.getId());
        assertEquals(1, v1.getVersionNumber());
        assertEquals("Initial Statement", v1.getStatement());
    }

    @Test
    @DisplayName("Adding a second version leaves the first version intact and with its original ID")
    void addingSecondVersion_leavesFirstVersionIntact() {
        ItemEntity item = new ItemEntity(TestOrganizations.PRIMARY, "author-1", Instant.now());
        addVersion(item, "Version 1");
        ItemEntity saved = itemRepository.saveAndFlush(item);

        Long v1Id = saved.getVersions().get(0).getId();

        // Add version 2
        addVersion(saved, "Version 2");
        itemRepository.saveAndFlush(saved);
        entityManager.clear();

        ItemEntity found = itemRepository.findById(saved.getId()).orElseThrow();
        assertEquals(2, found.getVersions().size());

        ItemVersionEntity v1 = found.getVersions().get(0);
        ItemVersionEntity v2 = found.getVersions().get(1);

        assertEquals(v1Id, v1.getId());
        assertEquals(1, v1.getVersionNumber());
        assertEquals("Version 1", v1.getStatement());

        assertNotNull(v2.getId());
        assertEquals(2, v2.getVersionNumber());
        assertEquals("Version 2", v2.getStatement());
    }

    @Test
    @DisplayName("findAllByAuthorIdAndDeletedAtIsNullAndSourceItemIdIsNull returns only the author's active items")
    void findActiveByAuthor_returnsOnlyActiveItemsBelongingToAuthor() {
        ItemEntity item1 = new ItemEntity(TestOrganizations.PRIMARY, "author-A", Instant.now());
        addVersion(item1, "Stmt 1");
        itemRepository.save(item1);

        ItemEntity item2 = new ItemEntity(TestOrganizations.PRIMARY, "author-B", Instant.now());
        addVersion(item2, "Stmt 2");
        itemRepository.save(item2);

        ItemEntity deleted = new ItemEntity(TestOrganizations.PRIMARY, "author-A", Instant.now());
        addVersion(deleted, "Deleted stmt");
        deleted.setDeletedAt(Instant.now());
        itemRepository.save(deleted);

        entityManager.flush();

        List<ItemEntity> authorAItems = itemRepository.findAllByAuthorIdAndDeletedAtIsNullAndSourceItemIdIsNull("author-A");
        assertEquals(1, authorAItems.size());
        assertEquals("author-A", authorAItems.get(0).getAuthorId());
    }

    @Test
    @DisplayName("Duplicate (item_id, version_number) violates unique constraint")
    void duplicateVersionNumber_violatesUniqueConstraint() {
        ItemEntity item = new ItemEntity(TestOrganizations.PRIMARY, "author-1", Instant.now());
        addVersion(item, "V1");
        ItemEntity saved = itemRepository.saveAndFlush(item);

        // Intentionally create duplicate version_number = 1
        ItemVersionEntity duplicateVersion = new ItemVersionEntity(saved, 1, "Duplicate V1", ItemType.MULTIPLE_CHOICE,
                "{\"options\":[\"a\",\"b\"]}", "{\"correct_index\":0}", Instant.now());

        assertThrows(DataIntegrityViolationException.class, () -> {
            itemVersionRepository.saveAndFlush(duplicateVersion);
        });
    }
}
