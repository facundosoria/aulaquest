package com.utn.socialnotifications.chat.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;
import java.util.UUID;

/** Immutable RAG citation attached to an agent message. */
@Entity
@Table(name = "chat_message_citation")
@IdClass(ChatMessageCitationId.class)
@SuppressWarnings({"PMD.CommentSize", "checkstyle:DesignForExtension"})
public class ChatMessageCitation {

    /** Document name column length. */
    private static final int DOCUMENT_NAME_LENGTH = 500;

    /** Excerpt column length. */
    private static final int EXCERPT_LENGTH = 300;

    /** Generated message this citation belongs to. */
    @Id
    @Column(name = "message_id", nullable = false, updatable = false)
    private UUID messageId;

    /** Zero-based position inside the answer. */
    @Id
    @Column(name = "position", nullable = false, updatable = false)
    private Integer position;

    /** Source document identifier, when the model returned one. */
    @Column(name = "document_id", updatable = false)
    private UUID documentId;

    /** Human-readable source document name. */
    @Column(name = "document_name", nullable = false, updatable = false, length = DOCUMENT_NAME_LENGTH)
    private String documentName;

    /** Page number inside the source document, when known. */
    @Column(name = "page_number", updatable = false)
    private Integer pageNumber;

    /** Chunk index inside the source document, when known. */
    @Column(name = "chunk_index", updatable = false)
    private Integer chunkIndex;

    /** Short excerpt of the cited source. */
    @Column(name = "excerpt", nullable = false, updatable = false, length = EXCERPT_LENGTH)
    private String excerpt;

    /** JPA. */
    protected ChatMessageCitation() {
        // Required by JPA.
    }

    /**
     * Creates a citation row.
     *
     * @param citationMessageId generated message identifier.
     * @param citationPosition zero-based position inside the answer.
     * @param citationDocumentId source document identifier, or null.
     * @param citationDocumentName human-readable source document name.
     * @param citationPageNumber page number, or null.
     * @param citationChunkIndex chunk index, or null.
     * @param citationExcerpt short excerpt of the cited source.
     */
    public ChatMessageCitation(final UUID citationMessageId, final int citationPosition,
                               final UUID citationDocumentId, final String citationDocumentName,
                               final Integer citationPageNumber, final Integer citationChunkIndex,
                               final String citationExcerpt) {
        this.messageId = citationMessageId;
        this.position = citationPosition;
        this.documentId = citationDocumentId;
        this.documentName = citationDocumentName;
        this.pageNumber = citationPageNumber;
        this.chunkIndex = citationChunkIndex;
        this.excerpt = citationExcerpt;
    }

    /**
     * Gets the generated message identifier.
     *
     * @return message identifier.
     */
    public UUID getMessageId() {
        return messageId;
    }

    /**
     * Gets the position inside the answer.
     *
     * @return zero-based position.
     */
    public Integer getPosition() {
        return position;
    }

    /**
     * Gets the source document identifier.
     *
     * @return document identifier, or null.
     */
    public UUID getDocumentId() {
        return documentId;
    }

    /**
     * Gets the source document name.
     *
     * @return document name.
     */
    public String getDocumentName() {
        return documentName;
    }

    /**
     * Gets the page number.
     *
     * @return page number, or null.
     */
    public Integer getPageNumber() {
        return pageNumber;
    }

    /**
     * Gets the chunk index.
     *
     * @return chunk index, or null.
     */
    public Integer getChunkIndex() {
        return chunkIndex;
    }

    /**
     * Gets the cited excerpt.
     *
     * @return excerpt.
     */
    public String getExcerpt() {
        return excerpt;
    }
}
