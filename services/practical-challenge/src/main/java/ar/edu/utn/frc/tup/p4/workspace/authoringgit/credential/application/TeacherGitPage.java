package ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application;

import java.util.List;

/**
 * One page of a profile collection with its exact total.
 *
 * @param items the page items
 * @param totalItems the exact total of the same owner and organization
 * @param page zero-based page index
 * @param pageSize requested page size
 * @param <T> item type
 */
@SuppressWarnings({"PMD.CommentSize"})
public record TeacherGitPage<T>(List<T> items, long totalItems, int page, int pageSize) {

    /**
     * Computes the total number of pages, zero for an empty selection.
     * @return the total pages
     */
    public int totalPages() {
        return pageSize <= 0 ? 0 : (int) ((totalItems + pageSize - 1) / pageSize);
    }
}
