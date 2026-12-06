let nextDraftId = 0;

/**
 * A client-only id for one row of an editable list. `@for` tracks rows by it, so deleting or
 * moving a row keeps each input attached to its own item. It never goes to the backend: the
 * payload builders read only the values.
 * @returns an id unique for the lifetime of the page
 */
export const newDraftId = (): string => `draft-${++nextDraftId}`;

/**
 * One fresh id per item of a list.
 * @param items the list the ids shadow
 * @returns ids in the same order and length
 */
export const draftIdsFor = (items: readonly unknown[]): string[] => items.map(() => newDraftId());
