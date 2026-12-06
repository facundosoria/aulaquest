package ar.edu.utn.frc.tup.p4.community.posts;

import ar.edu.utn.frc.tup.p4.community.posts.entities.PostEntity;
import java.util.UUID;

/**
 * Fabrica de conveniencia para construir entidades PostEntity en tests.
 */
public final class PostTestFactory {

    private PostTestFactory() {
    }

    /**
     * Construye un PostEntity con valores por defecto para titulo, contenido y foro.
     *
     * @param id identificador de la publicacion
     * @param cohortId identificador de la cohorte
     * @param authorUserId identificador del autor
     * @param postType tipo de publicacion
     * @param challengeId identificador del desafio
     * @param isDeleted bandera de borrado logico
     * @return instancia de PostEntity lista para pruebas
     */
    public static PostEntity create(UUID id, UUID cohortId, UUID authorUserId,
                                    String postType, UUID challengeId, boolean isDeleted) {
        return createWithForum(id, cohortId, UUID.randomUUID(), authorUserId,
                postType, challengeId, "Test Title", "Test Content", isDeleted);
    }

    /**
     * Construye un PostEntity especificando el foro contenedor.
     *
     * @param id identificador de la publicacion
     * @param cohortId identificador de la cohorte
     * @param forumId identificador del foro
     * @param authorUserId identificador del autor
     * @param postType tipo de publicacion
     * @param challengeId identificador del desafio
     * @param title titulo de la publicacion
     * @param contentMarkdown contenido en Markdown
     * @param isDeleted bandera de borrado logico
     * @return instancia de PostEntity lista para pruebas
     */
    public static PostEntity createWithForum(UUID id, UUID cohortId, UUID forumId, UUID authorUserId,
                                             String postType, UUID challengeId, String title,
                                             String contentMarkdown, boolean isDeleted) {
        PostEntity post = new PostEntity();
        post.setId(id);
        post.setCohortId(cohortId);
        post.setForumId(forumId);
        post.setAuthorUserId(authorUserId);
        post.setPostType(postType);
        post.setChallengeId(challengeId);
        post.setTitle(title);
        post.setContentMarkdown(contentMarkdown);
        post.setStatus("OPEN");
        post.setDeleted(isDeleted);
        return post;
    }

    /**
     * Construye un PostEntity especificando su estado.
     *
     * @param id identificador de la publicacion
     * @param cohortId identificador de la cohorte
     * @param authorUserId identificador del autor
     * @param postType tipo de publicacion
     * @param challengeId identificador del desafio
     * @param status estado de la publicacion
     * @param isDeleted bandera de borrado logico
     * @return instancia de PostEntity lista para pruebas
     */
    public static PostEntity createWithStatus(UUID id, UUID cohortId, UUID authorUserId,
                                              String postType, UUID challengeId,
                                              String status, boolean isDeleted) {
        PostEntity post = create(id, cohortId, authorUserId, postType, challengeId, isDeleted);
        post.setStatus(status);
        return post;
    }
}
