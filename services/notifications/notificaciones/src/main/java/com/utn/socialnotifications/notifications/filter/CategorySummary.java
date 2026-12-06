package com.utn.socialnotifications.notifications.filter;

/**
 * One entry of the bell filter list: a category the user has notifications in.
 *
 * @param code PAL tab code ({@code MENSAJES}, {@code DESAFIOS}, {@code NOTAS},
 *        {@code SUBASTAS}, {@code SISTEMA}, {@code COMUNIDAD}); the frontend translates
 *        {@code notifications.categories.CODE}.
 * @param defaultLabel fallback label when there is no translation.
 * @param sortOrder position in the list.
 * @param total active notifications in the category.
 * @param unread unread ones among them.
 */
@SuppressWarnings("PMD.CommentSize")
public record CategorySummary(String code, String defaultLabel, int sortOrder, long total, long unread) {
}
