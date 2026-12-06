import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  computed,
  effect,
  inject,
  signal,
  untracked,
} from '@angular/core';
import { DOCUMENT } from '@angular/common';
import { NavigationEnd, Router } from '@angular/router';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';

import {
  EMPTY,
  Subscription,
  catchError,
  exhaustMap,
  filter,
  forkJoin,
  map,
  of,
  take,
  timer,
} from 'rxjs';

import { AuthService } from '../../../../core/auth/auth.service';
import { RegionalFormatService } from '../../../../core/format';
import { I18nPort } from '../../../../core/i18n';
import {
  organizationPathPrefix,
  scopeOrganizationPath,
} from '../../../../core/organization/organization-route.util';
import { BadgeAwardAnnouncer } from '../../data-access/badges/badge-award-announcer';
import { BadgeSpotlight } from '../../data-access/badges/badge-spotlight';
import {
  CLOCK_SKEW_MS,
  type PendingCelebration,
  earnedSince,
  enqueueCelebration,
  readSeen,
  seenKey,
  writeSeen,
} from '../../data-access/badges/badge-celebration';
import { badgeShowcaseItem } from '../../data-access/badges/badge-showcase';
import { type BadgeNodeRef, nodeOfBadge } from '../../data-access/badges/badge-text';
import { BadgesDataPort } from '../../data-access/badges/badges-data.port';
import type { StudentBadge } from '../../data-access/badges/badges.models';
import type { Biome } from '../../data-access/roadmap/biomes';
import { HttpBadgesAdapter } from '../../data-access/badges-http/http-badges.adapter';
import { HttpRoadmapAdapter } from '../../data-access/roadmap-http/http-roadmap.adapter';
import { RoadmapDataPort } from '../../data-access/roadmap/roadmap-data.port';
import { withSubsections, type Section } from '../../data-access/roadmap/roadmap.models';
import { SyncChannelService } from '../../data-access/roadmap/sync-channel.service';
import { RoadmapRoleService } from '../../data-access/session/roadmap-role.service';
import { insignia3dImageOf } from '../badge-icons/insignia-3d';
import { injectInsigniaThemeKey } from '../badge-icons/insignia-theme-key';
import { BadgeCelebrationComponent } from '../badge-celebration/badge-celebration.component';

/**
 * How often, and how many times, a finished challenge is checked for a new badge: about a minute
 * and a half, because the result reaches the roadmap through Kafka and can take a while.
 */
const WATCH_INTERVAL_MS = 3000;
const WATCH_ATTEMPTS = 30;
/** Between two looks for new badges when the student moves around the app, in ms. */
const CHECK_EVERY_MS = 20_000;

/** Every node of the course by its id, with the unit it belongs to. */
function nodeRefsOf(sections: readonly Section[]): Map<string, BadgeNodeRef> {
  return new Map(
    withSubsections(sections).flatMap(unit =>
      unit.activities.map(
        node => [node.id, { name: node.name, unit: unit.name, biome: unit.biome }] as const,
      ),
    ),
  );
}

/**
 * Which look the celebration takes: the game-style one in the 3D roadmap, the plain one in the
 * simplified views. Other screens (a challenge attempt, the dashboard...) say nothing and keep
 * the look of the last view the student was in.
 */
function viewOf(url: string): 'world' | 'simple' | null {
  const path = url.split(/[?#]/)[0];
  if (/\/roadmap\/(student\/)?play(\/|$)/.test(path)) return 'world';
  if (/\/(courses|dashboard)(\/|$)|\/roadmap\/badges(\/|$)/.test(path)) return 'simple';
  return null;
}

/** The badges of one course waiting to be celebrated, with the nodes of that course. */
type Celebration = PendingCelebration<StudentBadge, ReadonlyMap<string, BadgeNodeRef>>;

/** Shows the badge celebration as soon as a content read or a finished challenge grants one. */
@Component({
  selector: 'app-badge-award-celebration-host',
  imports: [BadgeCelebrationComponent],
  providers: [
    { provide: BadgesDataPort, useClass: HttpBadgesAdapter },
    { provide: RoadmapDataPort, useClass: HttpRoadmapAdapter },
  ],
  template: `
    <app-badge-celebration
      [open]="open()"
      [variant]="view()"
      (openChange)="onOpenChange($event)"
      [badges]="items()"
      [biomes]="biomes()"
      (viewBadges)="viewBadges()"
    />
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class BadgeAwardCelebrationHostComponent {
  private readonly announcer = inject(BadgeAwardAnnouncer);
  private readonly spotlight = inject(BadgeSpotlight);
  private readonly syncChannel = inject(SyncChannelService);
  private readonly badgesData = inject(BadgesDataPort);
  private readonly roadmapData = inject(RoadmapDataPort);
  private readonly auth = inject(AuthService);
  private readonly roles = inject(RoadmapRoleService);
  private readonly i18n = inject(I18nPort);
  /** What the drawn badge images depend on; shared by every screen that draws them. */
  private readonly insigniaThemeKey = injectInsigniaThemeKey();
  private readonly regional = inject(RegionalFormatService);
  private readonly router = inject(Router);
  private readonly document = inject(DOCUMENT);
  private readonly destroyRef = inject(DestroyRef);
  private challengeWatch: Subscription | undefined;
  private lastCheck = 0;
  /** When this session began: a badge awarded after it is new, with or without browser history. */
  private readonly sessionStart = Date.now();
  /**
   * Badges already celebrated in this session, by course, for a browser that cannot remember
   * them. A system badge has the same id in every course and is earned once in each.
   */
  private readonly announced = new Map<string, Set<string>>();
  /** The last 3D roadmap screen the student was in, to take them back there. */
  private worldUrl: string | null = viewOf(this.router.url) === 'world' ? this.router.url : null;
  /** Celebrations waiting, one per course; the first is the one on screen. */
  private readonly queue = signal<Celebration[]>([]);
  private readonly current = computed(() => this.queue()[0]);

  /** True for an instant between two celebrations, so the next one opens afresh. */
  private readonly between = signal(false);

  protected readonly open = computed(() => this.current() !== undefined && !this.between());
  protected readonly view = signal<'world' | 'simple'>(viewOf(this.router.url) ?? 'simple');
  protected readonly items = computed(() => {
    this.i18n.lang();
    const current = this.current();
    if (!current) return [];
    const themeKey = this.insigniaThemeKey();
    return current.badges.map(badge =>
      badgeShowcaseItem(
        this.i18n,
        this.regional,
        { ...badge, node: nodeOfBadge(badge, current.nodes) },
        true,
        insignia3dImageOf(badge.code, themeKey, badge.iconTier),
        false,
      ),
    );
  });

  /** The biome of the unit of each badge's node, by badge id, for the stage of its celebration. */
  protected readonly biomes = computed(() => {
    const current = this.current();
    const result: Record<string, Biome> = {};
    for (const badge of current?.badges ?? []) {
      const biome = nodeOfBadge(badge, current?.nodes ?? new Map())?.biome;
      if (biome) result[badge.badgeId] = biome;
    }
    return result;
  });

  constructor() {
    effect(() => {
      const award = this.announcer.latest();
      if (award) untracked(() => this.celebrate(award.courseId, award.badgeIds));
    });
    this.router.events
      .pipe(
        filter((event): event is NavigationEnd => event instanceof NavigationEnd),
        takeUntilDestroyed(this.destroyRef),
      )
      .subscribe(event => {
        const next = viewOf(event.urlAfterRedirects);
        if (next) this.view.set(next);
        if (next === 'world') this.worldUrl = event.urlAfterRedirects;
        if (next) this.checkOnNavigation();
      });
    // A finished challenge reaches the roadmap through Kafka, so its badges are not in the
    // submit response: look for them for a few seconds in the course the student is playing.
    this.syncChannel.events$.pipe(takeUntilDestroyed(this.destroyRef)).subscribe(message => {
      if (message.type === 'roadmap_updated') this.watchChallengeBadges();
    });
  }

  private celebrate(courseId: string, badgeIds: readonly string[]): void {
    const studentId = this.auth.currentUser()?.id;
    if (!studentId) return;
    const announced = this.announcedIn(courseId);
    // The node name comes from the course roadmap, which this screen outside the roadmap lacks.
    forkJoin({
      result: this.badgesData.getStudentBadges(courseId, studentId),
      nodes: this.roadmapData.getRoadmap(courseId, undefined, { quiet: true }).pipe(
        map(roadmap => nodeRefsOf(roadmap.sections)),
        catchError(() => of(new Map<string, BadgeNodeRef>())),
      ),
    })
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe(({ result, nodes }) => {
        const fresh = result.earned.filter(
          badge =>
            badgeIds.includes(badge.badgeId) &&
            !this.wasSeen(courseId, studentId, badge.badgeId) &&
            !announced.has(badge.badgeId),
        );
        if (!fresh.length) return;
        fresh.forEach(badge => announced.add(badge.badgeId));
        this.remember(
          courseId,
          studentId,
          fresh.map(badge => badge.badgeId),
          result.earned,
        );
        // The answer belongs to the course it was asked for, whichever one is open by now.
        this.queue.update(queue => enqueueCelebration(queue, courseId, fresh, nodes));
      });
  }

  private watchChallengeBadges(): void {
    const courseId = this.announcer.activeCourseId();
    const studentId = this.auth.currentUser()?.id;
    if (!courseId || !studentId || !this.isStudent()) return;
    this.challengeWatch?.unsubscribe();
    this.challengeWatch = timer(0, WATCH_INTERVAL_MS)
      .pipe(
        take(WATCH_ATTEMPTS),
        exhaustMap(() =>
          this.badgesData.getStudentBadges(courseId, studentId).pipe(catchError(() => EMPTY)),
        ),
        takeUntilDestroyed(this.destroyRef),
      )
      .subscribe(result => {
        if (this.announceFresh(courseId, studentId, result.earned))
          this.challengeWatch?.unsubscribe();
      });
  }

  /**
   * Announces the badges earned in this session that were not celebrated yet. New is what was
   * awarded after the session began, so it needs no earlier reading to compare with: a badge Kafka
   * already granted by the first answer is announced too, in a browser with no history.
   * @returns whether there was something to announce
   */
  private announceFresh(
    courseId: string,
    studentId: string,
    earned: readonly StudentBadge[],
  ): boolean {
    const seen = new Set([
      ...(readSeen(this.storage(), seenKey(courseId, studentId)) ?? []),
      ...this.announcedIn(courseId),
    ]);
    const fresh = earnedSince(earned, seen, this.sessionStart - CLOCK_SKEW_MS);
    if (!fresh.length) return false;
    this.announcer.announce(
      courseId,
      fresh.map(badge => badge.badgeId),
    );
    return true;
  }

  /**
   * A badge can arrive after the watch of a finished challenge gave up, so moving around the app
   * looks once more, at most every few seconds and never while that watch is still running.
   */
  private checkOnNavigation(): void {
    const courseId = this.announcer.activeCourseId();
    const studentId = this.auth.currentUser()?.id;
    if (!courseId || !studentId || !this.isStudent()) return;
    if (this.challengeWatch && !this.challengeWatch.closed) return;
    const now = Date.now();
    if (now - this.lastCheck < CHECK_EVERY_MS) return;
    this.lastCheck = now;
    this.badgesData
      .getStudentBadges(courseId, studentId)
      .pipe(
        catchError(() => EMPTY),
        takeUntilDestroyed(this.destroyRef),
      )
      .subscribe(result => this.announceFresh(courseId, studentId, result.earned));
  }

  private storage(): Storage | undefined {
    try {
      return this.document.defaultView?.localStorage;
    } catch {
      return undefined;
    }
  }

  private wasSeen(courseId: string, studentId: string, badgeId: string): boolean {
    const storage = this.storage();
    if (!storage) return false;
    return readSeen(storage, seenKey(courseId, studentId))?.has(badgeId) ?? false;
  }

  /**
   * Remembers the badges celebrated. A student with no history in this browser has no earlier
   * reading to compare with, so everything already earned is remembered too: «Mis insignias» tells
   * the new ones from the old by this list, and the old ones must not all show up as new.
   */
  private remember(
    courseId: string,
    studentId: string,
    badgeIds: readonly string[],
    earned: readonly StudentBadge[],
  ): void {
    const storage = this.storage();
    if (!storage) return;
    const key = seenKey(courseId, studentId);
    const seen = readSeen(storage, key) ?? new Set(earned.map(badge => badge.badgeId));
    writeSeen(storage, key, [...seen, ...badgeIds]);
  }

  private announcedIn(courseId: string): Set<string> {
    let announced = this.announced.get(courseId);
    if (!announced) {
      announced = new Set<string>();
      this.announced.set(courseId, announced);
    }
    return announced;
  }

  /** A teacher is not a student of the course: the badges of the student are not theirs to ask. */
  private isStudent(): boolean {
    return this.roles.role() === 'STUDENT';
  }

  /** Closing takes the celebration on screen off the queue; the next course's, if any, follows. */
  protected onOpenChange(open: boolean): void {
    if (open) return;
    this.queue.update(queue => queue.slice(1));
    if (this.queue().length > 0) {
      this.between.set(true);
      setTimeout(() => this.between.set(false));
    }
  }

  protected viewBadges(): void {
    const current = this.current();
    if (!current) return;
    const { courseId } = current;
    // «Mis insignias» points these out: it scrolls to them and flies each one to its card.
    this.spotlight.show(
      courseId,
      current.badges.map(badge => badge.badgeId),
    );
    this.onOpenChange(false);
    const path = scopeOrganizationPath(
      organizationPathPrefix(this.router.url),
      `/roadmap/badges/${courseId}`,
    );
    // From the 3D roadmap the way back in «Mis insignias» leads to the 3D roadmap, not the course.
    const url = this.view() === 'world' && this.worldUrl ? this.worldUrl : null;
    void this.router.navigateByUrl(url ? `${path}?returnUrl=${encodeURIComponent(url)}` : path);
  }
}
