import { DOCUMENT, Location } from '@angular/common';
import {
  ChangeDetectionStrategy,
  Component,
  computed,
  inject,
  input,
  output,
  signal,
} from '@angular/core';
import { Router, RouterLink } from '@angular/router';

import {
  GenericBadge,
  GenericButtonStyle,
  GenericDropdown,
  GenericIcon,
  GenericMenuItem,
  GenericTooltip,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../core/i18n';
import { VisionColorPipe } from '../../../../core/a11y/vision-color.pipe';
import { ToastService } from '../../../../core/services/toast.service';
import { VoteValue } from '../../data-access/community.models';
import { feedCardMenuItems } from '../../data-access/feed-card-permissions';
import { FeedCard, FeedCardStatus } from '../../data-access/feed-view';
import { ThreadViewerContext } from '../../data-access/thread-permissions';
import { CommunityAuthorComponent } from '../community-author/community-author.component';
import { tagTone } from '../tag-tone/tag-tone';
import { VoteButtonsComponent } from '../vote-buttons/vote-buttons.component';

// Kept here so the editor and the thread page keep importing it from the post card.
export { tagTone };

/** Kit tone of each status badge: text always says the status, the tone only supports it. */
const STATUS_TONE: Record<FeedCardStatus, 'success' | 'primary' | 'neutral'> = {
  resolved: 'success',
  answered: 'primary',
  unanswered: 'neutral',
};

/**
 * One post of the feed, as a list row: a vote column on the left and, on the right, the meta row
 * (avatar, author, time), the title (the one link of the card, stretched over it), the status and
 * «Destacada» badges, at most two tags plus "+N", the excerpt when there is one, the attachments
 * (images complete in a gallery, every other file as a chip) and an actions row
 * (answers count, «Destacar» for who may feature questions, «Compartir»). The color of the cohort
 * goes only on a top strip (prototype rules, `FRONTEND.md` §6.1).
 *
 * ```html
 * <app-community-post-card [card]="card" [cohortId]="cohortId()" (vote)="vote(card.id, $event)" />
 * ```
 */
@Component({
  selector: 'app-community-post-card',
  imports: [
    CommunityAuthorComponent,
    GenericBadge,
    GenericButtonStyle,
    GenericDropdown,
    GenericIcon,
    GenericTooltip,
    RouterLink,
    TPipe,
    VisionColorPipe,
    VoteButtonsComponent,
  ],
  templateUrl: './community-post-card.component.html',
  styleUrl: './community-post-card.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CommunityPostCardComponent {
  readonly card = input.required<FeedCard>();

  /** Cohort of the community, for the link to the thread. */
  readonly cohortId = input.required<string>();

  /** Color of the cohort for the top strip, or null for the neutral border. */
  readonly accentColor = input<string | null>(null);

  /** Whether to show the forum name badge (e.g. in "All Forums" view). */
  readonly showForumName = input(false);

  /** The viewer may vote in this community (permission and not read only). */
  readonly canVote = input(false);

  /** The signed-in person: nobody votes their own post. */
  readonly currentUserId = input('');

  /** A vote of this post is on its way. */
  readonly voting = input(false);

  /** The viewer may feature questions (permission and not read only). */
  readonly canFeature = input(false);

  /** Who is looking, so the ⋮ menu offers only what they may do; without it there is no menu. */
  readonly viewer = input<ThreadViewerContext | null>(null);

  /** «Editar» picked in the ⋮ menu, with the id of the post. */
  readonly editRequested = output<string>();

  /** «Eliminar» picked in the ⋮ menu, with the id of the post: the host asks to confirm. */
  readonly deleteRequested = output<string>();

  /** A tag the person touched, to filter the feed by it. */
  readonly tagSelected = output<string>();

  /** The vote button the person clicked. */
  readonly vote = output<VoteValue>();

  /** «Destacar» or «Quitar destacado» clicked: the host asks the reason the backend requires. */
  readonly featureRequested = output<void>();

  private readonly router = inject(Router);
  private readonly appLocation = inject(Location);
  private readonly document = inject(DOCUMENT);
  private readonly toast = inject(ToastService);
  private readonly i18n = inject(I18nPort);

  protected readonly isOwn = computed(() => this.card().authorUserId === this.currentUserId());

  protected readonly showFeature = computed(
    () => this.canFeature() && this.card().postType === 'QUESTION',
  );

  /** Key of the star's accessible name; the tooltip reads the same one (WCAG 2.5.3). */
  protected readonly featureKey = computed(() =>
    this.card().isFeatured ? 'community.feed.card.unfeature' : 'community.feed.card.feature',
  );

  protected readonly menuItems = computed<GenericMenuItem[]>(() => {
    this.i18n.lang();
    const viewer = this.viewer();
    return viewer ? feedCardMenuItems(this.card(), viewer, key => this.i18n.t(key)) : [];
  });

  protected readonly titleId = computed(() => `community-post-${this.card().id}-title`);

  /** A challenge resolution shows its type instead of a state; a question keeps its state badge. */
  protected readonly isResolution = computed(() => this.card().postType === 'CHALLENGE_RESOLUTION');

  protected readonly statusTone = computed(() => STATUS_TONE[this.card().status]);

  protected readonly lifecycleStatus = computed(() => this.card().lifecycleStatus ?? null);

  protected readonly lifecycleTone = computed<'danger' | 'neutral'>(() =>
    this.lifecycleStatus() === 'LOCKED' ? 'danger' : 'neutral',
  );

  protected readonly lifecycleKey = computed(() => {
    const status = this.lifecycleStatus();
    return status ? `community.thread.status.${status}` : '';
  });

  protected readonly lifecycleExplanationKey = computed(() => {
    const status = this.lifecycleStatus();
    return status ? `community.feedLifecycleExplanation.${status}` : '';
  });

  protected readonly tags = computed(() =>
    this.card().tags.map(label => ({ label, tone: tagTone(label) })),
  );

  /** Images that failed to load (an expired URL): left out, never drawn broken. */
  private readonly brokenImageIds = signal<ReadonlySet<string>>(new Set());

  private readonly imageIndex = signal(0);

  protected readonly images = computed(() =>
    this.card().images.filter(image => !this.brokenImageIds().has(image.id)),
  );

  /** One-based position of the image on screen, kept inside the list when images drop out. */
  protected readonly imagePosition = computed(
    () => Math.min(this.imageIndex(), this.images().length - 1) + 1,
  );

  protected readonly currentImage = computed(() => this.images()[this.imagePosition() - 1] ?? null);

  protected readonly statusKey = computed(() => `community.feed.status.${this.card().status}`);

  // The thread route belongs to HU-C2.4-T3; the path is the one the community routes will mount.
  protected readonly threadLink = computed(() => [
    '/courses',
    this.cohortId(),
    'community',
    'posts',
    this.card().id,
  ]);

  /**
   * Moves the gallery one image back or forward, wrapping around at the ends.
   * @param step -1 for the previous image, 1 for the next one
   */
  protected showImage(step: -1 | 1): void {
    const total = this.images().length;
    this.imageIndex.set((this.imagePosition() - 1 + step + total) % total);
  }

  /** Routes the pick of the ⋮ menu to the host, always with the id of this post. */
  protected onMenuSelect(item: GenericMenuItem): void {
    if (item.id === 'edit') this.editRequested.emit(this.card().id);
    else if (item.id === 'delete') this.deleteRequested.emit(this.card().id);
  }

  /** Drops an image whose bytes did not load, so the card shows no broken image. */
  protected onImageError(id: string): void {
    this.brokenImageIds.update(ids => new Set(ids).add(id));
  }

  /** Copies the absolute link of the thread and says whether it worked. */
  protected async share(): Promise<void> {
    const path = this.appLocation.prepareExternalUrl(
      this.router.serializeUrl(this.router.createUrlTree(this.threadLink())),
    );
    try {
      await navigator.clipboard.writeText(new URL(path, this.document.location.origin).href);
      this.toast.success(this.i18n.t('community.feed.card.shareCopied'));
    } catch {
      // No clipboard in an insecure context, or the browser refused it.
      this.toast.error(this.i18n.t('community.feed.card.shareFailed'));
    }
  }
}
