package com.utn.socialnotifications.chat.moderation.repository;

import com.utn.socialnotifications.chat.moderation.model.ModerationDictionaryTerm;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

/**
 * JPA Repository for accessing moderation dictionary terms.
 */
@Repository
public interface ModerationDictionaryRepository extends JpaRepository<ModerationDictionaryTerm, UUID> {
}
