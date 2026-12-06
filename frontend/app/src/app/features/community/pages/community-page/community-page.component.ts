import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  ElementRef,
  afterNextRender,
  computed,
  effect,
  inject,
  linkedSignal,
  signal,
  untracked,
  viewChild,
} from '@angular/core';
import { NgTemplateOutlet } from '@angular/common';
import { takeUntilDestroyed, toSignal } from '@angular/core/rxjs-interop';
import { ActivatedRoute, Router } from '@angular/router';

import { map } from 'rxjs';

import {
  GenericAvatar,
  GenericBadge,
  GenericButtonStyle,
  GenericCallout,
  GenericCard,
  GenericConfirmModal,
  GenericDisclosure,
  GenericDrawer,
  GenericEmptyState,
  GenericIcon,
  GenericListItem,
  GenericModal,
  GenericSkeleton,
  GenericTitle,
  ToastService,
} from '@2026-p4-fe/ui';

import { AuthService } from '../../../../core/auth/auth.service';
import { VisionColorPipe } from '../../../../core/a11y/vision-color.pipe';
import { OverlayFocusDirective } from '../../../../core/a11y/overlay-focus.directive';
import { I18nParams, I18nPort, TPipe } from '../../../../core/i18n';
import { stickyInsetOf } from '../../../../core/layout/page/sticky-inset';
import { ErrorStateComponent } from '../../../../core/ui/error-state/error-state.component';
import { HelpHintComponent } from '../../../../core/ui/help-hint/help-hint.component';
import { CommunityCohortLoader } from '../../data-access/community-cohort-loader';
import { CommunityDiscoveryStore } from '../../data-access/community-discovery.store';
import { CommunityFeedStore } from '../../data-access/community-feed.store';
import { CommunitySideStore } from '../../data-access/community-side.store';
import {
  FORUM_MAX_PER_COHORT,
  ForumFieldErrors,
  ForumFormValue,
} from '../../data-access/community-forum-form.models';
import { Forum, UpdateForumRequest, VoteValue } from '../../data-access/community.models';
import { CommunityService } from '../../data-access/community.service';
import { CommunityStore } from '../../data-access/community.store';
import { ActiveFilter, activeFilters, statusOfQuery } from '../../data-access/feed-filters';
import { FeedCard, toFeedReturnParams } from '../../data-access/feed-view';
import { toForumMutationError } from '../../data-access/forum-errors';
import { postDeleteErrorKey } from '../../data-access/post-delete-errors';
import { errorCodeMessage } from '../../../../core/http/user-error-message';
import { moderationErrorKey } from '../../data-access/post-moderation';
import { ThreadViewerContext } from '../../data-access/thread-permissions';
import {
  loadRecentSearches,
  pushRecentSearch,
  saveRecentSearches,
} from '../../data-access/recent-searches';
import { COMMUNITY_HELP_TOPICS } from '../../help-topics';
import { CommunityAboutComponent } from '../../ui/community-about/community-about.component';
import { CommunityDiscoveryComponent } from '../../ui/community-discovery/community-discovery.component';
import { CommunityFeedComponent } from '../../ui/community-feed/community-feed.component';
import { CommunityForumActionsComponent } from '../../ui/community-forum-actions/community-forum-actions.component';
import { CommunityForumFormComponent } from '../../ui/community-forum-form/community-forum-form.component';
import { CommunityForumReorderComponent } from '../../ui/community-forum-reorder/community-forum-reorder.component';
import { CommunityForumSelectorComponent } from '../../ui/community-forum-selector/community-forum-selector.component';
import { ForumActionRequest } from '../../ui/community-forum-selector/forum-menu';
import { CommunityHeroSearchComponent } from '../../ui/community-hero-search/community-hero-search.component';
import { CommunitySideBlocksComponent } from '../../ui/community-side-blocks/community-side-blocks.component';
import { CommunityViewsNavComponent } from '../../ui/community-views-nav/community-views-nav.component';
import {
  ModerationSubmission,
  PostModerationPanelComponent,
} from '../../ui/post-moderation-panel/post-moderation-panel.component';
import { PostEditorPageComponent } from '../post-editor-page/post-editor-page.component';
import { columnStickyTop } from './community-sticky-top';

/** Width (rem) below which the page is one column. */
const NARROW_REM = 48;

/** Width (rem) from which the hero centers its title and the forums get their own column. */
const HERO_WIDE_REM = 40;
const THREE_COLUMNS_REM = 64;

/** Nearest ancestor that scrolls the page (the shell's main area), or the document. */
function scrollportOf(el: HTMLElement): HTMLElement {
  for (let node = el.parentElement; node; node = node.parentElement) {
    const { overflowY } = getComputedStyle(node);
    if (overflowY === 'auto' || overflowY === 'scroll') return node;
  }
  return el.ownerDocument.documentElement;
}

/**
 * Width tier of the page, read by the CSS through `data-layout`. It replaces container queries:
 * `container-type` contains layout, which makes the page the containing block of every
 * `position: fixed` descendant and traps the kit drawers and tooltips inside the columns.
 */
type PageLayout = 'xs' | 'sm' | 'md' | 'lg';

/** Query param that carries the selected forum, so a forum has a shareable URL. */
const FORUM_QUERY_PARAM = 'foro';

/**
 * Main container page for a cohort community: the heading, then three areas (views and forums on
 * the left, the hero of the selected forum and the feed in the centre, and an aside with «Acerca de»
 * and «Crear publicación»).
 */
@Component({
  selector: 'app-community-page',
  standalone: true,
  imports: [
    GenericAvatar,
    GenericTitle,
    GenericCard,
    GenericSkeleton,
    GenericEmptyState,
    GenericCallout,
    GenericBadge,
    GenericButtonStyle,
    GenericConfirmModal,
    GenericDisclosure,
    GenericDrawer,
    GenericIcon,
    GenericListItem,
    GenericModal,
    ErrorStateComponent,
    HelpHintComponent,
    NgTemplateOutlet,
    OverlayFocusDirective,
    CommunityAboutComponent,
    CommunityDiscoveryComponent,
    CommunityFeedComponent,
    CommunityForumActionsComponent,
    CommunityForumFormComponent,
    CommunityForumReorderComponent,
    CommunityForumSelectorComponent,
    CommunityHeroSearchComponent,
    CommunitySideBlocksComponent,
    CommunityViewsNavComponent,
    PostEditorPageComponent,
    PostModerationPanelComponent,
    TPipe,
    VisionColorPipe,
  ],
  // The feed, side column and discovery state live and die with this page (HU-C2.3-T3).
  providers: [CommunityFeedStore, CommunitySideStore, CommunityDiscoveryStore],
  templateUrl: './community-page.component.html',
  styleUrl: './community-page.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CommunityPageComponent {
  readonly store = inject(CommunityStore);
  readonly feed = inject(CommunityFeedStore);
  readonly side = inject(CommunitySideStore);
  readonly discovery = inject(CommunityDiscoveryStore);
  private readonly communityService = inject(CommunityService);
  private readonly cohortLoader = inject(CommunityCohortLoader);
  private readonly router = inject(Router);
  private readonly route = inject(ActivatedRoute);
  private readonly toast = inject(ToastService);
  private readonly i18n = inject(I18nPort);
  private readonly auth = inject(AuthService);

  readonly helpTopic = COMMUNITY_HELP_TOPICS.community;

  readonly cohortId = computed(
    () =>
      this.store.currentCohortId() ??
      this.route.parent?.snapshot.paramMap.get('cohortId') ??
      this.route.snapshot.paramMap.get('cohortId') ??
      '',
  );
  readonly community = this.store.community;
  readonly forums = this.store.forums;
  readonly activeForums = this.store.activeForums;
  readonly selectedForumId = this.store.selectedForumId;
  readonly selectedForum = this.store.selectedForum;
  readonly isReadOnly = this.store.isReadOnly;
  readonly canCreatePosts = this.store.canCreatePosts;
  readonly cohortColor = this.store.cohortColor;
  readonly isLoading = this.store.isLoading;
  readonly error = this.store.error;
  readonly canManageForums = this.store.canManageForums;
  /** The cohort has the most forums it can hold, archived ones included: no more can be created. */
  readonly isForumLimitReached = computed(() => this.forums().length >= FORUM_MAX_PER_COHORT);
  /**
   * Editing, archiving, deleting and reordering forums are forum writes: the same permission as
   * creating one, and a community that is not read-only.
   */
  readonly canWriteForums = computed(() => this.canManageForums() && !this.isReadOnly());
  /** Reordering needs a forum to move past: at least two, and the permission to write them. */
  readonly canReorderForums = computed(() => this.canWriteForums() && this.forums().length > 1);

  /** Person shown next to the composer prompt; null until the session is known (icon instead). */
  readonly composerUser = computed(() => {
    const user = this.auth.currentUser();
    if (!user) return null;
    return {
      name: `${user.firstName} ${user.lastName}`.trim(),
      avatarUrl: user.avatarUrl ?? undefined,
    };
  });

  /**
   * The composer needs an active forum, and the selected one must not be archived (read only):
   * without that the editor only says the person may not post, which is not the reason.
   */
  readonly canCompose = computed(
    () =>
      this.canCreatePosts() && this.activeForums().length > 0 && !this.selectedForum()?.isArchived,
  );

  /** One column (below 48rem of container): the forum list folds into «Foros (N)» above the feed. */
  readonly isNarrow = signal(false);
  protected readonly layout = signal<PageLayout>('lg');
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly destroyRef = inject(DestroyRef);

  constructor() {
    afterNextRender(() => {
      // jsdom and old browsers: keep the wide layout.
      if (typeof ResizeObserver === 'undefined') return;
      const rem =
        parseFloat(
          getComputedStyle(this.host.nativeElement.ownerDocument.documentElement).fontSize,
        ) || 16;
      // Side columns taller than the window: they move with the page until their end shows, then
      // they stay. Their `top` goes negative by the part that does not fit, so there is no inner
      // scrollbar and nothing is cut off.
      const columns = Array.from(
        this.host.nativeElement.querySelectorAll<HTMLElement>(
          '.community-forums, .community-aside',
        ),
      );
      const scrollport = scrollportOf(this.host.nativeElement);
      // The community is a tab of the course: its tabs stick under the shell header, so the
      // columns have to stick below them.
      const courseNav = this.host.nativeElement
        .closest('app-cohort-layout-page')
        ?.querySelector<HTMLElement>('app-cohort-professor-nav');
      const updateStickyTops = (): void => {
        const view =
          scrollport === scrollport.ownerDocument.documentElement
            ? (scrollport.ownerDocument.defaultView?.innerHeight ?? 0)
            : scrollport.clientHeight;
        const inset = stickyInsetOf(courseNav ?? null);
        for (const column of columns) {
          const top = columnStickyTop({ view, columnHeight: column.offsetHeight, rem, inset });
          column.style.setProperty('--sticky-top', `${Math.round(top)}px`);
        }
      };
      const stickyObserver = new ResizeObserver(updateStickyTops);
      stickyObserver.observe(scrollport);
      for (const column of columns) stickyObserver.observe(column);
      if (courseNav) stickyObserver.observe(courseNav);
      updateStickyTops();
      const observer = new ResizeObserver(([entry]) => {
        const width = entry.contentRect.width / rem;
        this.isNarrow.set(width < NARROW_REM);
        this.layout.set(
          width < HERO_WIDE_REM
            ? 'xs'
            : width < NARROW_REM
              ? 'sm'
              : width < THREE_COLUMNS_REM
                ? 'md'
                : 'lg',
        );
      });
      observer.observe(this.host.nativeElement);

      this.destroyRef.onDestroy(() => {
        observer.disconnect();
        stickyObserver.disconnect();
      });
    });
  }

  /** Filters that are on, as chips in the hero. */
  readonly activeFilters = computed(() => activeFilters(this.feed.query()));
  readonly status = computed(() => statusOfQuery(this.feed.query()));

  /** The viewer's recent searches in this community, newest first (kept in this browser only). */
  readonly recentSearches = linkedSignal(() => loadRecentSearches(this.cohortId()));

  /** A search that reached the URL is worth remembering; typing that never settles is not. */
  private readonly rememberSearch = effect(() => {
    const q = this.feed.query().q;
    const cohortId = this.cohortId();
    if (!q || !cohortId) return;
    untracked(() => {
      const next = pushRecentSearch(this.recentSearches(), q);
      this.recentSearches.set(next);
      saveRecentSearches(cohortId, next);
    });
  });

  clearRecentSearches(): void {
    this.recentSearches.set([]);
    saveRecentSearches(this.cohortId(), []);
  }

  /** A chip of the hero: drops that one filter and keeps the others. */
  removeFilter(filter: ActiveFilter): void {
    if (filter.kind === 'q') this.feed.setSearch('');
    else if (filter.kind === 'tag') this.feed.removeTag(filter.value);
    else this.feed.setStatus('all');
  }

  /** Create/edit drawer state. `editingForum` is null while creating. */
  readonly isFormOpen = signal(false);
  private readonly forumForm = viewChild(CommunityForumFormComponent);
  /** True while the "discard the changes?" confirmation of the forum drawer is up. */
  readonly isForumDiscardConfirmOpen = signal(false);
  readonly editingForum = signal<Forum | null>(null);
  readonly isSubmitting = signal(false);
  /** The reorder drawer is open. */
  readonly isReorderOpen = signal(false);
  /** True while a new forum order is being saved: the reorder list cannot be moved. */
  readonly isReordering = signal(false);
  readonly fieldErrors = signal<ForumFieldErrors>({});
  readonly formError = signal<string | null>(null);
  readonly formErrorParams = signal<I18nParams>({});

  /** Forum waiting for the archive confirmation. */
  readonly isArchiveConfirmOpen = signal(false);
  readonly forumToArchive = signal<Forum | null>(null);

  /** Forum waiting for the delete confirmation (the post delete below has its own state). */
  readonly isForumDeleteConfirmOpen = signal(false);
  readonly forumToDelete = signal<Forum | null>(null);
  private readonly isForumDeleting = signal(false);

  /** Question editor drawer. The editor page is rendered only while it is open. */
  readonly isQuestionDrawerOpen = signal(false);
  private readonly questionDrawer = viewChild('questionDrawer', { read: GenericDrawer });
  readonly questionEditor = viewChild(PostEditorPageComponent);
  /** No closing while publishing or while the discard confirmation is up. */
  readonly isQuestionDrawerDismissable = computed(() => {
    const editor = this.questionEditor();
    return !editor?.loading() && !editor?.confirmLeave();
  });

  /** The URL is the source of truth for the selected forum (also on back/forward). */
  private readonly forumParam = toSignal(
    this.route.queryParamMap.pipe(map(params => params.get(FORUM_QUERY_PARAM))),
    { initialValue: this.route.snapshot.queryParamMap.get(FORUM_QUERY_PARAM) },
  );

  /** A computed so reloading the list (still non-empty) does not re-run the URL sync. */
  private readonly hasForums = computed(() => this.store.forums().length > 0);

  private readonly syncSelectionWithUrl = effect(() => {
    const requested = this.forumParam();
    if (this.store.isLoading() || !this.hasForums()) return;

    untracked(() => {
      const exists = requested ? this.store.forums().some(f => f.id === requested) : false;
      const resolvedId = exists ? requested : null;
      this.store.setSelectedForumId(resolvedId);
      if (resolvedId !== requested) {
        this.navigateToForum(resolvedId);
      }
    });
  });

  /**
   * The single «Gestión» entry: the moderation screen holds reports, audit and moderators in
   * tabs, each behind its own permission, so one link reaches all of them. It shows with
   * `canManageReports` (the screen needs it); only the permissions decide, not the role.
   */
  readonly managementLinks = computed(() => {
    const permissions = this.store.me()?.permissions;
    if (permissions?.canManageReports !== true) return [];
    return [
      {
        key: 'moderation',
        icon: 'alert' as const,
        link: ['/courses', this.cohortId(), 'community', 'moderation'],
      },
    ];
  });

  /**
   * Pending reports of the cohort, read only by who may moderate: one report per page is
   * enough, the total is the number the «Gestión» entry shows.
   */
  private readonly pendingReports = this.communityService.reportPage(() => {
    const cohortId = this.cohortId();
    if (!cohortId || this.store.me()?.permissions.canManageReports !== true) return undefined;
    return { cohortId, status: 'PENDING', page: 0, size: 1 };
  });

  /** How many reports wait for a decision; `0` while unknown or when the count failed. */
  readonly pendingReportsCount = computed(() =>
    this.pendingReports.hasValue() ? (this.pendingReports.value()?.total ?? 0) : 0,
  );

  /** Same gate as the ⋮ of the thread: the permission, and never in read only. */
  readonly canFeature = computed(
    () => (this.store.me()?.permissions.canFeaturePosts ?? false) && !this.isReadOnly(),
  );

  /** The question whose «Destacar» was clicked: the modal asks the reason the backend requires. */
  readonly featureTarget = signal<FeedCard | null>(null);
  readonly isFeaturing = signal(false);
  readonly featureErrorKey = signal<string | null>(null);
  readonly featureAction = computed(() =>
    this.featureTarget()?.isFeatured ? 'UNFEATURE' : 'FEATURE',
  );

  /** Who is looking, for the ⋮ menu of each card (the cards decide what they may offer). */
  readonly viewer = computed<ThreadViewerContext | null>(() => {
    const me = this.store.me();
    if (!me) return null;
    return {
      userId: me.userId,
      cohortRole: me.cohortRole,
      isStaff:
        me.cohortRole === 'PROFESSOR' || me.cohortRole === 'ADMIN' || me.cohortRole === 'GESTOR',
      isReadOnly: this.isReadOnly(),
      permissions: me.permissions,
    };
  });

  /** «Editar» of a card: the unified editor, which brings the person back to the thread. */
  editPost(postId: string): void {
    void this.router.navigate(['/courses', this.cohortId(), 'community', 'posts', postId, 'edit']);
  }

  /** Post waiting for the delete confirmation, or null. */
  readonly deleteTargetId = signal<string | null>(null);
  readonly isDeleteConfirmOpen = signal(false);
  private readonly isDeleting = signal(false);

  requestDelete(postId: string): void {
    this.deleteTargetId.set(postId);
    this.isDeleteConfirmOpen.set(true);
  }

  cancelDelete(): void {
    this.isDeleteConfirmOpen.set(false);
    this.deleteTargetId.set(null);
  }

  /**
   * Deletes the post and drops it from the lists in place: no list reload, so the scroll stays. The
   * side column is re-read, since its counters and featured posts may have included it.
   */
  confirmDelete(): void {
    const postId = this.deleteTargetId();
    if (!postId || this.isDeleting()) return;
    this.isDeleting.set(true);
    this.communityService
      .deletePost(postId)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: () => {
          this.finishDelete();
          this.feed.removePost(postId);
          this.discovery.removePost(postId);
          this.side.reload();
          this.notify('community.thread.deleteConfirm.successPost', {});
        },
        error: (err: unknown) => {
          this.finishDelete();
          this.toast.show(
            errorCodeMessage(err, this.i18n) ?? this.i18n.t(postDeleteErrorKey(err)),
            {
              tone: 'danger',
            },
          );
        },
      });
  }

  private finishDelete(): void {
    this.isDeleting.set(false);
    this.isDeleteConfirmOpen.set(false);
    this.deleteTargetId.set(null);
  }

  /** Asking needs the permission, a writable community and a forum that is not archived. */
  readonly canAskInForum = computed(
    () => this.store.canCreatePosts() && !this.selectedForum()?.isArchived,
  );

  openFeature(card: FeedCard): void {
    this.featureErrorKey.set(null);
    this.featureTarget.set(card);
  }

  closeFeature(): void {
    if (this.isFeaturing()) return;
    this.featureTarget.set(null);
  }

  /** `FEATURE` toggles on the backend, so featuring and unfeaturing send the same action. */
  confirmFeature(submission: ModerationSubmission): void {
    const target = this.featureTarget();
    if (!target || this.isFeaturing()) return;
    const action = this.featureAction();
    this.isFeaturing.set(true);
    this.featureErrorKey.set(null);
    this.communityService
      .moderate('POST', target.id, { action: 'FEATURE', reason: submission.reason, reportId: null })
      .subscribe({
        next: () => {
          this.isFeaturing.set(false);
          this.featureTarget.set(null);
          this.notify(`community.postModeration.toast.${action}`, {});
          this.feed.reload();
          this.discovery.reloadAll();
          this.side.reload();
        },
        error: (err: unknown) => {
          this.isFeaturing.set(false);
          this.featureErrorKey.set(moderationErrorKey(err, 'community.postModeration.errors.'));
        },
      });
  }

  /** A vote on a card of News or Most Rated: same rules as the feed, patching their own lists. */
  voteInDiscovery(event: { postId: string; value: VoteValue }): void {
    const card = [...this.discovery.news().cards, ...this.discovery.mostRated().cards].find(
      c => c.id === event.postId,
    );
    if (!card) return;
    this.feed.vote(event.postId, event.value, {
      card,
      patch: (postId, changes) => this.discovery.patchPost(postId, changes),
    });
  }

  onForumSelected(forumId: string): void {
    const resolvedId = forumId === '' ? null : forumId;
    this.store.setSelectedForumId(resolvedId);
    this.navigateToForum(resolvedId);
  }

  openCreateForm(): void {
    if (this.isForumLimitReached()) return;
    this.resetFormFeedback();
    this.editingForum.set(null);
    this.isFormOpen.set(true);
  }

  /** Opens the drawer on the given forum, which is not necessarily the selected one. */
  openEditForm(forum: Forum): void {
    this.resetFormFeedback();
    this.editingForum.set(forum);
    this.isFormOpen.set(true);
  }

  /**
   * Cancel, or the drawer's own close (X, Escape, backdrop). A draft with changes is only dropped
   * after the person confirms it.
   */
  closeForm(): void {
    if (this.isSubmitting()) return;
    if (this.forumForm()?.dirty()) {
      this.isForumDiscardConfirmOpen.set(true);
      return;
    }
    this.isFormOpen.set(false);
  }

  confirmForumDiscard(): void {
    this.isForumDiscardConfirmOpen.set(false);
    this.isFormOpen.set(false);
  }

  cancelForumDiscard(): void {
    this.isForumDiscardConfirmOpen.set(false);
  }

  openReorder(): void {
    if (!this.canReorderForums()) return;
    this.isReorderOpen.set(true);
  }

  /** The drawer closed itself (X, Escape, backdrop). A save in flight goes on. */
  closeReorder(): void {
    this.isReorderOpen.set(false);
  }

  /**
   * Applies the new forum order at once and saves it. If the save fails the previous order comes
   * back and the person is told why, so the list never shows an order the server does not have.
   * A new drop while one is being saved is ignored (the selector is disabled meanwhile).
   */
  onForumsReordered(orderedIds: string[]): void {
    const cohortId = this.cohortId();
    if (!cohortId || this.isReordering() || !this.canWriteForums()) return;

    const previous = this.store.reorderForums(orderedIds);
    // The person may leave for another cohort while the request is in flight: that list is not ours.
    const isStillHere = (): boolean => {
      const current = this.store.currentCohortId();
      return current === null || current === cohortId;
    };
    this.isReordering.set(true);
    this.communityService.reorderForums(cohortId, orderedIds).subscribe({
      next: forums => {
        this.isReordering.set(false);
        if (isStillHere()) this.store.replaceForums(forums);
      },
      error: (err: unknown) => {
        this.isReordering.set(false);
        if (isStillHere()) this.store.restoreForums(previous);
        const failure = toForumMutationError(err);
        const key =
          failure.kind === 'validation' || failure.kind === 'unknown' ? null : failure.messageKey;
        this.notify(key ?? 'community.forums.errors.reorderFailed', {}, 'danger');
      },
    });
  }

  submitForm(value: ForumFormValue): void {
    const editing = this.editingForum();
    const cohortId = this.cohortId();
    if (!cohortId || this.isSubmitting()) return;

    this.resetFormFeedback();
    this.isSubmitting.set(true);

    const request$ = editing
      ? this.communityService.updateForum(editing.id, value)
      : this.communityService.createForum(cohortId, value);

    request$.subscribe({
      next: saved => {
        this.isSubmitting.set(false);
        this.isFormOpen.set(false);
        this.refreshForums(saved, editing ? null : saved.id);
        this.notify(editing ? 'community.forums.toast.updated' : 'community.forums.toast.created', {
          title: saved.title,
        });
      },
      error: (err: unknown) => {
        this.isSubmitting.set(false);
        const failure = toForumMutationError(err);
        this.fieldErrors.set(failure.fieldErrors);
        this.formError.set(failure.messageKey);
        this.formErrorParams.set(failure.messageParams ?? {});
      },
    });
  }

  /** Routes an entry picked in the menu of a forum row to the matching handler. */
  onForumAction({ action, forum }: ForumActionRequest): void {
    switch (action) {
      case 'edit':
        this.openEditForm(forum);
        break;
      case 'archive':
        this.requestArchive(forum);
        break;
      case 'restore':
        this.restoreForum(forum);
        break;
      case 'delete':
        this.requestForumDelete(forum);
        break;
    }
  }

  requestArchive(forum: Forum): void {
    if (forum.isArchived) return;
    this.forumToArchive.set(forum);
    this.isArchiveConfirmOpen.set(true);
  }

  confirmArchive(): void {
    const forum = this.forumToArchive();
    this.isArchiveConfirmOpen.set(false);
    this.forumToArchive.set(null);
    if (forum) this.changeArchivedState(forum, true);
  }

  cancelArchive(): void {
    this.isArchiveConfirmOpen.set(false);
    this.forumToArchive.set(null);
  }

  /** Restoring is reversible and not destructive, so it needs no confirmation. */
  restoreForum(forum: Forum): void {
    if (forum.isArchived) this.changeArchivedState(forum, false);
  }

  /** Deleting cannot be undone, so it is always confirmed. The backend refuses a forum with posts. */
  requestForumDelete(forum: Forum): void {
    this.forumToDelete.set(forum);
    this.isForumDeleteConfirmOpen.set(true);
  }

  cancelForumDelete(): void {
    this.isForumDeleteConfirmOpen.set(false);
    this.forumToDelete.set(null);
  }

  /**
   * Deletes the forum and drops it from the list in place. If it was the selected one the page goes
   * to «All forums», the only view that still exists for it; the list is not reloaded.
   */
  confirmForumDelete(): void {
    const forum = this.forumToDelete();
    this.cancelForumDelete();
    if (!forum || this.isForumDeleting()) return;
    this.isForumDeleting.set(true);
    this.communityService
      .deleteForum(forum.id)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: () => {
          this.isForumDeleting.set(false);
          const wasSelected = this.store.selectedForumId() === forum.id;
          this.store.removeForum(forum.id);
          if (wasSelected) this.navigateToForum(null);
          this.notify('community.forums.toast.deleted', { title: forum.title });
        },
        error: (err: unknown) => {
          this.isForumDeleting.set(false);
          const failure = toForumMutationError(err);
          const key = failure.kind === 'unknown' ? null : failure.messageKey;
          this.notify(key ?? 'community.forums.errors.deleteUnknown', {}, 'danger');
        },
      });
  }

  /** Forum and tab the editor sends the user back to. */
  readonly editorReturnParams = computed(() =>
    toFeedReturnParams(this.selectedForumId(), this.feed.query().tab),
  );

  /** The composer, «Crear publicación» in the aside or the empty feed open the editor in the drawer. */
  openQuestionDrawer(): void {
    // An archived forum is read only: the backend refuses new questions there (409).
    if (!this.canCompose()) return;
    this.isQuestionDrawerOpen.set(true);
  }

  /**
   * Cancel, or the drawer's own close (X, Escape, backdrop). With unsaved changes the editor page
   * asks with its discard confirmation (`canLeave`, the same one its route guard uses).
   */
  requestCloseQuestionDrawer(): void {
    const editor = this.questionEditor();
    if (editor?.loading()) return;
    const decision = editor?.canLeave() ?? true;
    if (decision === true) {
      this.isQuestionDrawerOpen.set(false);
    } else if (decision !== false) {
      void decision.then(leave => {
        if (leave) this.isQuestionDrawerOpen.set(false);
      });
    }
  }

  /**
   * The kit drawer closes itself before it emits `closed`. Open it again right away, so it stays on
   * screen while the person decides; it closes for good only through the open signal.
   * TODO(ui-kit#218): replace this re-open with the kit's cancellable close once it ships.
   */
  onQuestionDrawerClosed(): void {
    this.questionDrawer()?.open.set(true);
    this.requestCloseQuestionDrawer();
  }

  /** The editor already toasts; the visible view and the side column reload and the URL stays. */
  onQuestionPublished(): void {
    this.isQuestionDrawerOpen.set(false);
    if (this.feed.isDiscovery()) this.discovery.reloadAll();
    else this.feed.reload();
    this.side.reload();
  }

  /** The empty-state button of the resolutions tab opens the editor preconfigured for resolutions. */
  onPublishResolution(): void {
    if (!this.canAskInForum()) return;
    void this.router.navigate(['new'], {
      relativeTo: this.route,
      queryParams: { tipo: 'CHALLENGE_RESOLUTION', ...this.editorReturnParams() },
    });
  }

  retry(): void {
    const cohortId = this.cohortId();
    if (!cohortId) return;
    this.cohortLoader.retry(cohortId, this.forumParam());
  }

  private changeArchivedState(forum: Forum, isArchived: boolean): void {
    const request: UpdateForumRequest = { isArchived };
    this.communityService.updateForum(forum.id, request).subscribe({
      next: saved => {
        // The server order does not depend on the archived flag, so the forum is swapped in place:
        // no list request, and the feed behind the selected forum keeps its results.
        this.store.upsertForum(saved);
        this.notify(
          isArchived ? 'community.forums.toast.archived' : 'community.forums.toast.restored',
          { title: saved.title },
        );
      },
      error: (err: unknown) => {
        const failure = toForumMutationError(err);
        this.notify(failure.messageKey ?? 'community.forums.errors.unknown', {}, 'danger');
      },
    });
  }

  /**
   * Reloads the forums so the server decides the order (display order, then title). If the reload
   * fails the saved forum is merged locally, so the person never sees a stale list.
   */
  private refreshForums(saved: Forum, selectId: string | null): void {
    const cohortId = this.cohortId();
    if (!cohortId) return;
    this.pendingForumsRefresh.set({ cohortId, saved, selectId });
  }

  /** Forums are re-read through a resource that stays idle until a refresh is pending. */
  private readonly pendingForumsRefresh = signal<{
    cohortId: string;
    saved: Forum;
    selectId: string | null;
  } | null>(null);
  private readonly forumsResource = this.communityService.forums(
    () => this.pendingForumsRefresh()?.cohortId,
  );

  private readonly applyForumsRefresh = effect(() => {
    const pending = this.pendingForumsRefresh();
    if (!pending) return;
    const status = this.forumsResource.status();
    if (status !== 'resolved' && status !== 'error') return;
    const forums = status === 'resolved' ? this.forumsResource.value() : undefined;
    untracked(() => {
      if (forums) {
        this.store.replaceForums(forums);
      } else {
        const others = this.store.forums().filter(forum => forum.id !== pending.saved.id);
        this.store.replaceForums([...others, pending.saved]);
      }
      if (pending.selectId) this.onForumSelected(pending.selectId);
      this.pendingForumsRefresh.set(null);
    });
  });

  /** The reorder drawer cannot stay open once there is nothing to reorder or no permission. */
  private readonly closeReorderWhenUnavailable = effect(() => {
    if (!this.canReorderForums()) this.isReorderOpen.set(false);
  });

  private navigateToForum(forumId: string | null): void {
    void this.router.navigate([], {
      relativeTo: this.route,
      // Another forum starts at its first page (HU-C2.3-T3).
      queryParams: { [FORUM_QUERY_PARAM]: forumId, page: null },
      queryParamsHandling: 'merge',
      replaceUrl: true,
    });
  }

  private resetFormFeedback(): void {
    this.fieldErrors.set({});
    this.formError.set(null);
    this.formErrorParams.set({});
  }

  private notify(
    key: string,
    params: Record<string, string>,
    tone: 'success' | 'danger' = 'success',
  ): void {
    this.toast.show(this.i18n.t(key, params), { tone });
  }
}
