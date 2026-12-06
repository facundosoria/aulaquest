import { Injectable, computed, signal } from '@angular/core';

import { CohortCommunity, CohortMe, Forum } from './community.models';

/**
 * The cohort color ends in a style binding, so only `#RRGGBB` goes through: the back checks it too,
 * but a value that is not a color must never reach the CSS.
 */
const HEX_COLOR = /^#[0-9A-Fa-f]{6}$/;

/**
 * Signal-based store holding the contextual state of the active cohort community.
 */
@Injectable({
  providedIn: 'root',
})
export class CommunityStore {
  readonly currentCohortId = signal<string | null>(null);
  readonly community = signal<CohortCommunity | null>(null);
  readonly me = signal<CohortMe | null>(null);
  readonly forums = signal<Forum[]>([]);
  readonly selectedForumId = signal<string | null>(null);
  readonly isLoading = signal<boolean>(false);
  readonly error = signal<string | null>(null);

  /** True when either the community itself or the user's view indicates archived / read-only. */
  readonly isReadOnly = computed(
    () => this.community()?.status === 'READ_ONLY' || this.me()?.isReadOnly === true,
  );

  /** Color of the cohort for the accent of the cards, or null for the neutral border. */
  readonly cohortColor = computed<string | null>(() => {
    const color = this.community()?.cohortColor;
    return color && HEX_COLOR.test(color) ? color : null;
  });

  /**
   * Whether the viewer teaches the cohort (professor, gestor or admin). A student moderator may
   * hold moderation permissions, but forum tools stay with the teaching staff.
   */
  readonly isStaff = computed(() => {
    const role = this.me()?.cohortRole;
    return role === 'PROFESSOR' || role === 'ADMIN' || role === 'GESTOR';
  });

  /** Whether the user can create official forums in this cohort. */
  readonly canCreateForums = computed(() => this.canManageForums() && !this.isReadOnly());

  /**
   * Whether the user's role may create and edit forums, regardless of the community state.
   * Archiving the cohort makes it read-only, but the page still needs to explain why the
   * controls are unavailable instead of hiding them, so this ignores `isReadOnly`.
   */
  readonly canManageForums = computed(
    () => this.isStaff() && this.me()?.permissions.canCreateForums === true,
  );

  /** Whether the user can create posts / ask questions in this cohort. */
  readonly canCreatePosts = computed(
    () => (this.me()?.permissions.canCreatePosts ?? false) && !this.isReadOnly(),
  );

  /** Active (non-archived) forums ordered by displayOrder. */
  readonly activeForums = computed(() =>
    this.forums()
      .filter(f => !f.isArchived)
      .sort((a, b) => a.displayOrder - b.displayOrder),
  );

  /**
   * Currently selected forum entity. Archived forums are selectable (they stay listed and
   * readable); an unknown or missing id falls back to the first non-archived forum in server
   * order, else the first forum, else null.
   */
  readonly selectedForum = computed(() => {
    const forums = this.forums();
    const selectedId = this.selectedForumId();
    if (!selectedId) return null;
    return forums.find(f => f.id === selectedId) ?? null;
  });

  /**
   * Id of the selected forum. It is a string, so replacing the forum object (after an archive, for
   * instance) does not notify what only needs the id, like the feed requests.
   */
  readonly selectedForumKey = computed(() => this.selectedForum()?.id ?? null);

  setCohortId(cohortId: string): void {
    this.currentCohortId.set(cohortId);
  }

  setCommunity(community: CohortCommunity): void {
    this.community.set(community);
  }

  setMe(me: CohortMe): void {
    this.me.set(me);
  }

  setForums(forums: Forum[]): void {
    this.forums.set(forums);
  }

  setSelectedForumId(forumId: string | null): void {
    this.selectedForumId.set(forumId);
  }

  /**
   * Replaces the forum list after a mutation, keeping the selection only while that forum still
   * exists (archived or not). The list is stored as the server returned it.
   */
  replaceForums(forums: Forum[]): void {
    this.forums.set(forums);
    this.selectedForumId.set(this.resolveSelectedId(forums, this.selectedForumId()));
  }

  /**
   * Replaces one forum by id and keeps the list order and the selection. For changes that do not
   * move the forum in the server order, like archiving and restoring.
   */
  upsertForum(saved: Forum): void {
    this.forums.update(forums => forums.map(f => (f.id === saved.id ? saved : f)));
  }

  /**
   * Applies a new order right away, before the server confirms it: the forums follow `orderedIds`
   * and get `displayOrder` 0..n-1, as the server will assign. A forum missing from `orderedIds`
   * keeps its relative place after the listed ones, and an unknown id is ignored. The selection is
   * not touched.
   *
   * @returns The list as it was, to hand to {@link restoreForums} if saving fails.
   */
  reorderForums(orderedIds: readonly string[]): Forum[] {
    const previous = this.forums();
    const byId = new Map(previous.map(forum => [forum.id, forum]));
    const listed = new Set<string>();
    const ordered: Forum[] = [];
    for (const id of orderedIds) {
      const forum = byId.get(id);
      if (forum && !listed.has(id)) {
        listed.add(id);
        ordered.push(forum);
      }
    }
    const next = [...ordered, ...previous.filter(forum => !listed.has(forum.id))];
    this.forums.set(next.map((forum, index) => ({ ...forum, displayOrder: index })));
    return previous;
  }

  /** Puts back the list that {@link reorderForums} returned, when the order could not be saved. */
  restoreForums(snapshot: Forum[]): void {
    this.forums.set(snapshot);
  }

  /** Drops a deleted forum. The selection goes to «all forums» only if it was that forum. */
  removeForum(forumId: string): void {
    this.forums.update(forums => forums.filter(f => f.id !== forumId));
    if (this.selectedForumId() === forumId) this.selectedForumId.set(null);
  }

  /**
   * Applies loaded cohort data (me, community info, forums) and resolves the forum selection:
   * the preferred forum, else the current one, as long as it exists among all forums.
   */
  applyCohortData(
    data: { me: CohortMe; community: CohortCommunity; forums: Forum[] },
    preferredForumId?: string | null,
  ): void {
    this.me.set(data.me);
    this.community.set(data.community);
    this.forums.set(data.forums);
    this.selectedForumId.set(
      this.resolveSelectedId(data.forums, preferredForumId ?? this.selectedForumId()),
    );
  }

  /** True when this cohort is already in the store and neither failed nor is loading. */
  isLoadedFor(cohortId: string): boolean {
    return (
      this.currentCohortId() === cohortId &&
      this.community() !== null &&
      this.error() === null &&
      !this.isLoading()
    );
  }

  /**
   * Selects the preferred forum on already loaded data, with the same rule as `applyCohortData`:
   * null keeps the current selection, an unknown id leaves it empty.
   */
  selectPreferredForum(preferredForumId: string | null): void {
    this.selectedForumId.set(
      this.resolveSelectedId(this.forums(), preferredForumId ?? this.selectedForumId()),
    );
  }

  setLoading(isLoading: boolean): void {
    this.isLoading.set(isLoading);
  }

  setError(error: string | null): void {
    this.error.set(error);
  }

  reset(): void {
    this.currentCohortId.set(null);
    this.community.set(null);
    this.me.set(null);
    this.forums.set([]);
    this.selectedForumId.set(null);
    this.isLoading.set(false);
    this.error.set(null);
  }

  private resolveSelectedId(forums: Forum[], candidateId: string | null): string | null {
    if (candidateId && forums.some(f => f.id === candidateId)) return candidateId;
    return null;
  }

  private fallbackForum(forums: Forum[]): Forum | null {
    return forums.find(f => !f.isArchived) ?? forums[0] ?? null;
  }
}
