import { WorldSettingsComponent } from '../../ui/world-settings/world-settings.component';
import { OutOfLivesModalComponent } from '../../ui/out-of-lives-modal/out-of-lives-modal.component';
import { recoveryNodeOf } from '../../domain/lives-recovery';
import {
  LivesNoticeService,
  type OutOfLivesNotice,
} from '../../data-access/lives/lives-notice.service';
import { ThemeService } from '../../data-access/theme/theme.service';
import { WorldUiSoundDirective } from '../../ui/world-ui-sound.directive';
import { AvatarRunLoaderComponent } from '../../ui/avatar-run-loader/avatar-run-loader.component';
import { ARCHIPELAGO_RANKING_NAVIGATION } from '../../../ranking/data-access/ranking-view-preference';
import {
  Component,
  ElementRef,
  HostListener,
  OnDestroy,
  type Signal,
  computed,
  effect,
  inject,
  signal,
  untracked,
  viewChild,
} from '@angular/core';
import { rxResource, toSignal } from '@angular/core/rxjs-interop';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { Subscription, catchError, map, of } from 'rxjs';
import { I18nPort, TPipe } from '../../../../core/i18n';
import { LoggerService } from '../../../../core/logger/logger.service';
import { StageMusicService } from '../../../../core/services/stage-music.service';
import { cohortDisplayName } from '../../../courses/data-access/cohort-settings.models';
import { CohortContextFacade } from '../../../courses/data-access/cohort-context.facade';
import { BreadcrumbService } from '../../../../core/layout/breadcrumb/breadcrumb.service';
import { CoursesService } from '../../../courses/data-access/courses.service';
import { RoadmapStore } from '../../data-access/roadmap/roadmap.store';
import {
  organizationPathPrefix,
  scopeOrganizationPath,
} from '../../../../core/organization/organization-route.util';
import { SectionsService } from '../../../courses/data-access/sections.service';
import { unitDescriptionOf } from '../../domain/unit-description';
import { SyncChannelService } from '../../data-access/roadmap/sync-channel.service';
import { UnlockBaselineStore } from '../../data-access/roadmap/unlock-baseline.store';
import type { Section } from '../../domain/world-gen/world-types';
import {
  UnlockCelebrationRunner,
  type UnlockSnapshot,
  type UnlockTarget,
} from '../../domain/unlock-celebration';
import { RoadmapRoleService } from '../../data-access/session/roadmap-role.service';
import { zonesComplete, zonesOf } from '../../data-access/roadmap/roadmap.models';
import { archipelagoSectionsOf, isContentStretch } from '../../domain/world-gen/from-nodes';
import {
  sectionLockState,
  unitLockMessage,
  unitLockOf,
  unitLockReasonKey,
} from '../../domain/unlock-rules';
import { unitOverviewsOf } from '../../domain/unit-overview';
import {
  unitRouteStopsOf,
  unitRouteStateKey,
  type UnitRouteStop,
} from '../../domain/world-gen/unit-route';
import { IslandDockCardComponent } from '../../ui/island-card/island-dock-card.component';
import { archipelagoPages, type PassageDirection } from '../../domain/archipelago-navigation';
import { IslandHoverCardComponent } from '../../ui/island-card/island-hover-card.component';
import { LevelHudComponent } from '../../ui/level-hud/level-hud.component';
import { StreakComponent } from '../../ui/streak/streak.component';
import { UnlockBannerComponent } from '../../ui/unlock-banner/unlock-banner.component';
import { Archipelago3dService, type ArchipelagoSection } from '../../engine/archipelago-3d.service';
import { WorldEntryPrefetch } from '../../engine/world-entry-prefetch.service';
import { ArchipelagoDockService } from '../../data-access/session/archipelago-dock.service';
import { AuthService } from '../../../../core/auth/auth.service';
import { CourseRoadmapsService } from '../../data-access/course-roadmaps/course-roadmaps.service';
import type { CourseRoadmap } from '../../data-access/course-roadmaps/course-roadmaps.models';
import { rankingRoadmapSelection } from '../../data-access/course-roadmaps/roadmap-selection';

import {
  GenericButton,
  GenericButtonStyle,
  GenericEmptyState,
  GenericIcon,
  GenericIconButton,
  GenericSelect,
  type GenericSelectOption,
} from '@2026-p4-fe/ui';

/** How long the sign of an unlock stays when there is no 3D to anchor it (no ring, no camera). */
const UNLOCK_BANNER_MS = 3000;

/** Whether the browser can draw the 3D archipelago; without WebGL the page shows a notice. */
function supportsWebgl(): boolean {
  if (typeof document === 'undefined') return false;
  try {
    const canvas = document.createElement('canvas');
    return !!(canvas.getContext('webgl') ?? canvas.getContext('experimental-webgl'));
  } catch {
    return false;
  }
}

// Map of the course's island archipelago: one island per section with its biome and
// interactive navigation by little boat on the 3D diorama.
@Component({
  selector: 'app-worlds-page',
  hostDirectives: [WorldUiSoundDirective],
  standalone: true,
  host: {
    '[attr.data-shell-mode]': "'fullbleed'",
    '[attr.data-shell-fullbleed]': "''",
    '[attr.data-worlds-header]': "''",
  },
  imports: [
    RouterLink,
    IslandHoverCardComponent,
    IslandDockCardComponent,
    WorldSettingsComponent,
    OutOfLivesModalComponent,
    LevelHudComponent,
    StreakComponent,
    UnlockBannerComponent,
    GenericButton,
    GenericButtonStyle,
    GenericEmptyState,
    GenericIcon,
    GenericIconButton,
    AvatarRunLoaderComponent,
    GenericSelect,
    TPipe,
  ],
  template: `
    @if (course()) {
      <!-- A local dark override would mix kit text with root-resolved light roadmap surfaces. -->
      <div class="worlds">
        <!-- One integrated game band: navigation on the left, student status on the right. It
             fades into the map instead of drawing two cards over it. -->
        <header class="worlds-hud-layer">
          <div class="worlds-hud-left">
            <div class="worlds-heading">
              <a
                [routerLink]="courseLink()"
                genericIconButton
                size="sm"
                class="worlds-back"
                [attr.aria-label]="
                  (fromHarbor() ? 'worldsPage.backHarborTitle' : 'worldsPage.backTitle') | t
                "
              >
                <generic-icon name="arrow-left" [size]="18" />
              </a>
              <h1 class="worlds-title">
                <generic-icon class="worlds-map-icon" name="map" [size]="28" aria-hidden="true" />
                <span class="worlds-title-label">
                  {{
                    courseName() === null
                      ? ('worldsPage.titleUnknown' | t)
                      : ('worldsPage.title' | t: { name: courseName() ?? '' })
                  }}
                </span>
              </h1>
            </div>
            @if (groupOptions().length > 1) {
              <!-- A student in several groups picks which one to see (HU-44, T-33.1). -->
              <div class="worlds-group">
                <generic-select
                  [label]="'worldsPage.groupLabel' | t"
                  [options]="groupOptions()"
                  [value]="store.selectedGroupId() ?? ''"
                  (valueChange)="store.selectGroup($event)"
                />
              </div>
            }
            @if (roadmapOptions().length > 1) {
              <div class="worlds-group">
                <generic-select
                  [ariaLabel]="'courseEditor.roadmapSelect.label' | t"
                  [options]="roadmapOptions()"
                  [value]="activeRoadmapId()"
                  (valueChange)="selectRoadmap($event)"
                />
              </div>
            }
          </div>

          <div class="worlds-hud-right">
            <div class="worlds-status">
              <app-level-hud class="worlds-level" [level]="level()" [xpTotal]="xpTotal()" />
              @if (store.progress()) {
                <app-streak
                  class="worlds-streak"
                  [current]="streak()"
                  [max]="maxStreak()"
                  [showBest]="false"
                />
              }
            </div>
            @if (canOpenRankingScene()) {
              <!-- The course's ranking, one step from the map, straight into its 3D podium. -->
              <a
                genericIconButton
                size="sm"
                class="worlds-action"
                [routerLink]="rankingLink()"
                [info]="rankingNavigation"
                [attr.aria-label]="'courses.nav.ranking' | t"
                [attr.title]="'courses.nav.ranking' | t"
              >
                <generic-icon name="trophy" [size]="18" rendering="line" />
              </a>
            }
            <generic-button
              variant="secondary"
              [ariaLabel]="'worldMenu.title' | t"
              [ariaExpanded]="settingsOpen()"
              (click)="settingsOpen.set(true)"
            >
              {{ 'worldMenu.title' | t }}
            </generic-button>
          </div>
        </header>

        <!-- Main Navigation Area -->
        <main class="worlds-stage" [class.worlds-stage-fallback]="!webgl">
          @if (!webgl && pages().length > 1) {
            <nav class="worlds-sections" [attr.aria-label]="'worldsPage.sectionsAria' | t">
              <generic-button
                variant="quiet"
                [disabled]="pageIndex() === 0"
                (click)="requestPage('previous')"
              >
                <generic-icon name="arrow-down" [size]="18" />
                {{ 'worldsPage.previousSection' | t }}
              </generic-button>
              <span role="status">
                {{
                  'worldsPage.sectionPosition'
                    | t: { current: pageIndex() + 1, total: pages().length }
                }}
              </span>
              <generic-button
                variant="quiet"
                [disabled]="pageIndex() >= pages().length - 1"
                (click)="requestPage('next')"
              >
                {{ 'worldsPage.nextSection' | t }}
                <generic-icon name="arrow-up" [size]="18" />
              </generic-button>
            </nav>
          }
          @if (nearbyPassage(); as direction) {
            <div class="worlds-passage" role="status">
              <generic-button variant="primary" (click)="changePage(direction)">
                {{
                  (direction === 'next'
                    ? 'worldsPage.confirmNextSection'
                    : 'worldsPage.confirmPreviousSection'
                  ) | t
                }}
              </generic-button>
            </div>
          }
          @if (webgl) {
            <!-- Three.js 3D Canvas -->
            <div class="worlds-3d" (pointerleave)="hoveredId.set(null)">
              <canvas #cv3d class="worlds-canvas"></canvas>
              <div class="worlds-hint">
                {{ 'worldsPage.hint' | t }}
              </div>

              <!-- Glassmorphism Floating Card on Hover over the Island -->
              @if (hoveredSection(); as hu) {
                <app-island-hover-card
                  [section]="hu"
                  [x]="hoverPosClamped().x"
                  [y]="hoverPosClamped().y"
                  [above]="!hoverPosClamped().flipY"
                  [orderLabel]="routeOrderLabel(hu.id)"
                  [complete]="complete(hu.id)"
                  [locked]="lockMessage(hu.id) !== null"
                />
              }
            </div>
          }
          <!-- The same keyboard-operable route is available with and without WebGL. -->
          <div class="worlds-route-fallback" [class.worlds-route-compact]="webgl">
            <p class="worlds-route-hint">{{ 'worldsPage.routeHint' | t }}</p>
            <div class="worlds-route-scroll">
              <div class="worlds-route" role="group" [attr.aria-label]="'worldsPage.routeAria' | t">
                @for (stop of visibleRouteStops(); track stop.id) {
                  <button
                    type="button"
                    genericButton
                    variant="quiet"
                    class="route-stop"
                    [class.route-stop-locked]="stop.state === 'locked'"
                    [class.route-stop-complete]="stop.state === 'complete'"
                    [attr.aria-current]="chosenId() === stop.id ? 'true' : null"
                    [attr.aria-label]="routeStopLabel(stop)"
                    (click)="choose(stop.id, true)"
                  >
                    <span class="route-marker" aria-hidden="true">
                      @if (stop.isStart) {
                        <generic-icon class="route-end-icon" name="map" [size]="18" />
                      } @else if (stop.isGoal) {
                        <generic-icon class="route-end-icon" name="trophy" [size]="18" />
                      }
                      <span class="route-order">{{ stop.order }}</span>
                    </span>
                    <span class="route-name">{{ stop.name }}</span>
                    <span class="route-state">{{ routeStateLabel(stop) }}</span>
                    @if (stop.isStart || stop.isGoal) {
                      <span class="route-end">
                        {{ (stop.isStart ? 'worldsPage.routeStart' : 'worldsPage.routeGoal') | t }}
                      </span>
                    }
                  </button>
                }
              </div>
            </div>
          </div>
          @if (visibleZones().length) {
            <div
              class="worlds-zone-controls"
              [class.worlds-zone-controls-3d]="webgl"
              role="group"
              [attr.aria-label]="'worldsPage.zonesAria' | t"
            >
              @for (zone of visibleZones(); track zone.id) {
                <generic-button
                  variant="quiet"
                  (click)="choose(zone.id, true)"
                  [attr.aria-current]="chosenId() === zone.id ? 'true' : null"
                >
                  {{ zone.title }}
                </generic-button>
              }
            </div>
          }
        </main>

        <!-- Floating Glassmorphism Arcade Card (Bottom) -->
        @if (chosen(); as u) {
          <app-island-dock-card
            [section]="u"
            [complete]="complete(u.id)"
            [visited]="visitedOf(u.id)"
            [passed]="passedOf(u.id)"
            [total]="attachmentsOf(u.id)"
            [showStars]="showStars()"
            [label]="enterLabel(u.id)"
            [orderLabel]="routeOrderLabel(u.id)"
            [lockedMessage]="lockMessage(u.id)"
            (enter)="enter()"
          />
        }

        <!-- Real-Time Notification Toast -->
        @if (toast()) {
          <div class="toast">
            <span>{{ toast() }}</span>
          </div>
        }

        <!-- Unlock celebration: the readable sign of the camera trip and the green ring. -->
        @if (celebrationBanner(); as banner) {
          <app-unlock-banner
            [kind]="banner.kind"
            [name]="banner.name"
            [unitName]="banner.unitName"
            [x]="banner.x"
            [y]="banner.y"
            (closed)="closeCelebration()"
          />
        }

        <!-- Loading overlay: keeps the loading screen visible until 3D engine, textures, and models are fully loaded and rendered -->
        @if (webgl && !engineReady()) {
          <div class="worlds-loading-overlay" aria-live="polite">
            <app-avatar-run-loader bare [label]="'worldsPage.loading'" />
          </div>
        }
      </div>
    } @else if (student() && !roadmapChoicesResource.isLoading() && roadmapChoices().length === 0) {
      <generic-empty-state
        [title]="'courseEditor.noRoadmapTitle' | t"
        [description]="'courseEditor.noRoadmapDescription' | t"
      >
        <a action genericButton variant="primary" size="sm" [routerLink]="courseLink()">
          {{ (fromHarbor() ? 'worldsPage.backHarborTitle' : 'worldsPage.backToClasses') | t }}
        </a>
      </generic-empty-state>
    } @else if (store.roadmapStatus() === 'group-required') {
      <div class="worlds-group-pick">
        <generic-empty-state
          [title]="'worldsPage.groupPickTitle' | t"
          [description]="'worldsPage.groupPickBody' | t"
        />
        <generic-select
          [label]="'worldsPage.groupLabel' | t"
          [placeholder]="'worldsPage.groupPlaceholder' | t"
          [options]="groupOptions()"
          value=""
          (valueChange)="store.selectGroup($event)"
        />
      </div>
    } @else if (store.roadmapStatus() === 'missing') {
      <generic-empty-state [title]="'worldsPage.notFound' | t">
        <a action genericButton variant="primary" size="sm" routerLink="/courses">
          {{ 'worldsPage.backToClasses' | t }}
        </a>
      </generic-empty-state>
    } @else if (store.roadmapStatus() === 'error' && store.roadmapDenied()) {
      <!--
        403: a retry never opens it, so the way out is the course list, not «check the connection».
        Only ROADMAP_STUDENT_NOT_ENROLLED is named as «not enrolled»; any other refusal (a
        commission that is not the student's, for instance) gets the general text.
      -->
      <generic-empty-state
        [title]="
          (store.roadmapDenied() === 'not-enrolled'
            ? 'worldsPage.deniedTitle'
            : 'worldsPage.forbiddenTitle'
          ) | t
        "
        [description]="
          (store.roadmapDenied() === 'not-enrolled'
            ? 'worldsPage.deniedBody'
            : 'worldsPage.forbiddenBody'
          ) | t
        "
      >
        <a action genericButton variant="primary" size="sm" routerLink="/courses">
          {{ 'worldsPage.backToClasses' | t }}
        </a>
      </generic-empty-state>
    } @else if (store.roadmapStatus() === 'error') {
      <generic-empty-state
        [title]="'worldsPage.loadError' | t"
        [description]="'worldsPage.loadErrorHint' | t"
      >
        <generic-button action variant="ghost" size="sm" (click)="store.reload()">
          {{ 'worldsPage.retry' | t }}
        </generic-button>
      </generic-empty-state>
    } @else {
      <div class="worlds-loading-page">
        <app-avatar-run-loader bare [label]="'worldsPage.loading'" />
      </div>
    }
    @if (settingsOpen()) {
      <app-world-settings
        [(open)]="settingsOpen"
        [courseId]="courseId"
        [roadmapId]="activeRoadmapId()"
        [xpTotal]="xpTotal()"
        [level]="level()"
        [overview]="true"
        [camera]="optionsTheme.cameraView()"
        [effects]="optionsTheme.effects()"
        (cameraChange)="optionsTheme.setCameraView($event)"
        (effectsChange)="optionsTheme.setEffects($event)"
      />
    }
    <!-- Running out of lives after an attempt: said once, with the two ways out. -->
    @if (outOfLives()) {
      <app-out-of-lives-modal
        [hasRecovery]="!!recoveryNode()"
        (goToRecovery)="goToRecoveryNode()"
        (backToRoadmap)="backToRoadmapFromNotice()"
        (dismissed)="dismissOutOfLives()"
      />
    }
  `,
  styleUrl: './worlds-page.component.css',
})
export class WorldsPageComponent implements OnDestroy {
  protected readonly settingsOpen = signal(false);
  protected readonly optionsTheme = inject(ThemeService);
  private readonly stageMusic = inject(StageMusicService);
  private readonly livesNotice = inject(LivesNoticeService);
  /** Set when the attempt the student left spent their last life; the dialog explains it once. */
  protected readonly outOfLives = signal<OutOfLivesNotice | null>(null);
  /** Recovery node of the course, the way back to a life; null when the roadmap has none. */
  protected readonly recoveryNode = computed(() => recoveryNodeOf(this.store.sections()));
  private readonly i18n = inject(I18nPort);
  private readonly route = inject(ActivatedRoute);
  private readonly router = inject(Router);
  private readonly auth = inject(AuthService);
  private readonly courseRoadmaps = inject(CourseRoadmapsService);
  readonly store = inject(RoadmapStore);
  protected readonly student = computed(() => this.auth.currentUser()?.role === 'STUDENT');
  protected readonly canOpenRankingScene = computed(() => this.auth.roles() === 'student');
  protected readonly activeRoadmapId = signal('');
  protected readonly roadmapChoicesResource = this.courseRoadmaps.listResource(() =>
    this.student() ? this.courseId : '',
  );
  protected readonly roadmapChoices = computed<CourseRoadmap[]>(
    () => this.roadmapChoicesResource.value() ?? [],
  );
  protected readonly roadmapOptions = computed<GenericSelectOption[]>(() =>
    this.roadmapChoices().map(roadmap => ({ value: roadmap.roadmapId, label: roadmap.name })),
  );
  /** Backend-resolved level of the student in this course (HU-38); empty when not available. */
  protected readonly level = this.store.level;
  /** Total XP from the progress, used when the level endpoint is not available. */
  protected readonly xpTotal = computed(() => this.store.progress()?.xpTotal ?? null);
  /**
   * Current streak of consecutive days with activity (HU-73, T-73.3), read from the progress the
   * store already loads. 0 while the progress is not available, so the flame stays inactive.
   */
  protected readonly streak = computed(() => this.store.progress()?.currentStreak ?? 0);
  /** Best streak: not written in the header, it is the tooltip of the flame. */
  protected readonly maxStreak = computed(() => this.store.progress()?.maxStreak ?? 0);
  /** Longest streak reached in the cohort (HU-73, T-73.3); 0 while the progress is not available. */
  /** Groups of the student, as options of the selector (HU-44, T-33.1). */
  protected readonly groupOptions = computed<GenericSelectOption[]>(() =>
    this.store.availableGroups().map(group => ({ value: group.id, label: group.name })),
  );
  /**
   * The open course as the archipelago draws it (phase 4b): each section of nodes translated to
   * towers and chests by `worldSectionOf`, so the islands, the boat and the 3D keep working as is.
   */
  protected readonly course = computed(() => {
    const roadmap = this.store.roadmap();
    return roadmap
      ? {
          id: roadmap.courseCohortId,
          name: roadmap.name,
          // Each unit, then a small island per zone next to it, reached through a portal (HU-58)
          sections: archipelagoSectionsOf(roadmap.sections, { hideUnavailable: this.student() }),
        }
      : null;
  });
  /**
   * Descriptions of the units by the id of their Courses section: the roadmap stores none, Courses
   * does (the teacher writes them there). Read quietly: without them the cards simply have none.
   */
  private readonly coursesSections = inject(SectionsService);
  private readonly unitDescriptions = rxResource({
    params: () => this.course()?.id,
    stream: ({ params }) =>
      this.coursesSections.getAllActiveSections(params).pipe(
        map(
          sections =>
            new Map(sections.map(section => [section.id, section.description ?? ''] as const)),
        ),
        catchError(() => of(new Map<string, string>())),
      ),
  });

  /** Returns to the course that opened this archipelago; standalone entry points fall back to the catalog. */
  protected readonly fromHarbor = computed(
    () =>
      this.route.snapshot.queryParamMap.get('from') === 'harbor' ||
      (typeof history !== 'undefined' &&
        (history.state as { from?: string } | undefined)?.from === 'harbor'),
  );
  /** Returns to the course or harbor that opened this archipelago; standalone entry points fall back to the catalog. */
  protected readonly courseLink = computed(() => {
    const courseId = this.course()?.id ?? this.courseId;
    if (this.fromHarbor()) {
      return courseId ? ['/harbor', courseId] : ['/harbor'];
    }
    return courseId ? ['/courses', courseId] : ['/courses'];
  });
  protected readonly rankingNavigation = ARCHIPELAGO_RANKING_NAVIGATION;
  protected readonly rankingLink = computed(() => {
    const courseId = this.course()?.id ?? this.courseId;
    return scopeOrganizationPath(
      organizationPathPrefix(this.router.url),
      `/courses/${encodeURIComponent(courseId)}/ranking`,
    );
  });
  private readonly roles = inject(RoadmapRoleService);
  private readonly breadcrumbs = inject(BreadcrumbService);
  private readonly logger = inject(LoggerService);
  protected readonly archipelago3d = inject(Archipelago3dService);
  /** Warms the heavy rigs of Adventure Mode as soon as the student asks to enter a world. */
  private readonly entryPrefetch = inject(WorldEntryPrefetch);
  private readonly syncChannel = inject(SyncChannelService);
  /** Last visited island, retained solely as the return location for this course. */
  private readonly docks = inject(ArchipelagoDockService);
  /** Last unlock state of this screen, so coming back from a unit still celebrates what opened. */
  private readonly unlockBaselines = inject(UnlockBaselineStore);

  private readonly cv3d = viewChild<ElementRef<HTMLCanvasElement>>('cv3d');

  protected readonly courseId: string;
  protected readonly roadmapId: string | null;
  private readonly groupId: string | null;

  /** Query of a unit route: the active roadmap (it changes with the selector) and the group. */
  protected unitQuery(): { roadmap?: string; group?: string; from?: string } | undefined {
    const roadmap = this.activeRoadmapId();
    const group = this.store.selectedGroupId();
    const from = this.fromHarbor() ? 'harbor' : undefined;
    if (!roadmap && !group && !from) return undefined;
    return {
      ...(roadmap ? { roadmap } : {}),
      ...(group ? { group } : {}),
      ...(from ? { from } : {}),
    };
  }
  /** Without WebGL the 3D archipelago cannot be drawn: the page shows a notice instead. */
  protected readonly webgl = supportsWebgl();
  /** Course name from Courses (the roadmap only knows the cohort id); empty until it arrives, `null` if Courses fails. */
  protected readonly courseName: Signal<string | null>;
  protected readonly pageIndex = signal(0);
  protected readonly nearbyPassage = signal<PassageDirection | null>(null);
  protected readonly pages = computed(() => archipelagoPages(this.course()?.sections ?? []));
  protected readonly visibleSections = computed(() => this.pages()[this.pageIndex()] ?? []);
  protected readonly visibleZones = computed(() => this.visibleSections().filter(s => s.parentId));
  protected readonly visibleRouteStops = computed(() => {
    const ids = new Set(this.visibleSections().map(s => s.id));
    return this.routeStops().filter(stop => ids.has(stop.id));
  });
  protected readonly toast = signal<string | null>(null);
  private toastTimer: ReturnType<typeof setTimeout> | null = null;
  private syncSub?: Subscription;
  // Guards the automatic first init of the 3D engine.
  private engineStarted = false;
  private engineStarting = false;
  protected readonly engineReady = signal(false);
  private destroyed = false;
  // What the 3D engine last drew (see `progressKey`), to skip rebuilding identical islands.
  private drawnProgressKey = '';

  /** Sign of the unlock celebration on screen, over its island when the 3D knows the screen point. */
  protected readonly celebrationBanner = signal<{
    kind: 'unit' | 'node';
    name: string;
    unitName: string | null;
    x: number | null;
    y: number | null;
  } | null>(null);
  /** Pending finish of the celebration on screen; null when none is playing (or it was cancelled). */
  private celebrationDone: (() => void) | null = null;
  private celebrationTimer: ReturnType<typeof setTimeout> | null = null;
  /**
   * Unlocks of the units of this roadmap and commission, played one by one. The runner owns the
   * baseline (nothing on load), the context filter and the queue; the page only says how to play
   * one celebration in this world.
   */
  private readonly celebrations = new UnlockCelebrationRunner<UnlockTarget>({
    play: (target, done): boolean => this.playCelebration(target, done),
    cancel: (): void => {
      this.archipelago3d.cancelUnlockCelebration();
      this.celebrationBanner.set(null);
    },
    readBaseline: (context): UnlockSnapshot | null => this.unlockBaselines.read('unit', context),
    writeBaseline: (snapshot): void => this.unlockBaselines.write('unit', snapshot),
  });
  /** The tab came back (or left): the queue is held while the student cannot see it. */
  private readonly onUnlockVisibility = (): void => {
    if (document.visibilityState === 'visible') this.celebrations.resume();
    else this.celebrations.suspend();
  };

  protected readonly chosenId = signal<string | null>(null);
  protected readonly chosen = computed(() => {
    const unit = this.course()?.sections.find(x => x.id === this.chosenId());
    if (!unit) return null;
    // the card shows the description from Courses, in a bubble over the title
    const description = unitDescriptionOf(
      unit.id,
      this.store.roadmap()?.sections ?? [],
      this.unitDescriptions.value(),
    );
    return description ? { ...unit, description } : unit;
  });

  protected readonly hoveredId = signal<string | null>(null);
  protected readonly hoverPos = signal<{ x: number; y: number }>({ x: 0, y: 0 });
  protected readonly hoveredSection = computed(() => {
    const id = this.hoveredId();
    if (!id) return null;
    return this.course()?.sections.find(u => u.id === id) ?? null;
  });
  protected readonly hoverPosClamped = computed(() => {
    const { x, y } = this.hoverPos();
    if (typeof window === 'undefined') return { x, y, flipY: false };
    const w = window.innerWidth || 800;
    const clampedX = Math.max(160, Math.min(w - 160, x));
    const flipY = y < 190;
    return { x: clampedX, y, flipY };
  });

  /** Walks to the recovery node of the course: the only challenge that opens without lives. */
  protected goToRecoveryNode(): void {
    const node = this.recoveryNode();
    this.outOfLives.set(null);
    if (!node) return;
    const link = this.playLink(node.sectionId);
    this.entryPrefetch.warm();
    void this.router.navigate([link], {
      queryParams: { ...this.noticeQuery(), node: node.nodeId },
    });
  }

  /** Back to the unit the attempt came from; without one the student simply stays in the hub. */
  protected backToRoadmapFromNotice(): void {
    const sectionId = this.outOfLives()?.sectionId;
    this.outOfLives.set(null);
    if (sectionId) {
      this.entryPrefetch.warm();
      void this.router.navigate([this.playLink(sectionId)], {
        queryParams: this.noticeQuery(),
      });
    }
  }

  /**
   * 3D section in the active organization. Leaving the notice must not drop `?roadmap` and
   * `?group`: the student has to land on the same roadmap and commission they were playing.
   * @param sectionId unit to open
   */
  private playLink(sectionId: string): string {
    return scopeOrganizationPath(
      organizationPathPrefix(this.router.url),
      `/roadmap/play/${this.courseId}/${sectionId}`,
    );
  }

  private noticeQuery(): Record<string, string> {
    const query: Record<string, string> = {};
    if (this.roadmapId) query['roadmap'] = this.roadmapId;
    if (this.groupId) query['group'] = this.groupId;
    return query;
  }

  /** The student closed the notice: they keep browsing. */
  protected dismissOutOfLives(): void {
    this.outOfLives.set(null);
  }

  constructor() {
    const route = this.route.snapshot;
    const id = route.paramMap.get('id') ?? '';
    this.courseId = id;
    this.roadmapId = route.queryParamMap.get('roadmap');
    this.groupId = route.queryParamMap.get('group');
    const cohortFacade = inject(CohortContextFacade, { optional: true });
    const cachedCohort = cohortFacade?.cohort();
    const cachedName = cachedCohort?.id === id ? cohortDisplayName(cachedCohort) : null;
    this.courseName = toSignal(
      cachedName !== null
        ? of(cachedName)
        : inject(CoursesService)
            .getCohortById(id, { quiet: true })
            .pipe(
              map(cohort => cohortDisplayName(cohort)),
              catchError(() => of(null)),
            ),
      { initialValue: '' },
    );
    this.breadcrumbs.bindParentCrumb(() => {
      if (!this.fromHarbor()) return null;
      const courseId = this.courseId;
      return {
        label: this.i18n.t('breadcrumb.harbor'),
        path: courseId ? `/harbor/${encodeURIComponent(courseId)}` : '/harbor',
      };
    });
    this.store.open(id, this.roadmapId);
    this.activeRoadmapId.set(this.roadmapId ?? '');
    // The hub is also a landing spot after an attempt: if the last life is gone, it says so here.
    effect(() => {
      const lives = this.store.progress()?.currentLives;
      if (!this.student() || lives === undefined) return;
      const notice = untracked(() => this.livesNotice.observe(this.courseId, lives));
      if (notice) untracked(() => this.outOfLives.set(notice));
    });
    effect(() => {
      if (!this.student() || this.roadmapId) return;
      const choices = this.roadmapChoices();
      if (!choices.length) return;
      const selected = rankingRoadmapSelection(choices, true, '');
      if (!selected) return;
      this.activeRoadmapId.set(selected);
      untracked(() => this.store.open(this.courseId, selected));
      if (choices.length > 1) {
        void this.router.navigate([], {
          relativeTo: this.route,
          queryParams: { roadmap: selected },
          queryParamsHandling: 'merge',
        });
      }
    });
    this.chosenId.set(this.startingIsland());

    // Listen to section updates emitted by the teacher in real time
    this.syncSub = this.syncChannel.events$.subscribe(msg => {
      if (msg.type === 'course_updated' && msg.courseId === this.courseId) {
        this.reloadCourseHot();
      }
    });

    effect(() => {
      const pages = this.pages();
      untracked(() => {
        if (this.pageIndex() >= pages.length) this.pageIndex.set(Math.max(0, pages.length - 1));
        if (!this.webgl && !this.chosenId()) {
          this.chosenId.set(this.startingIsland());
          this.revealSection(this.chosenId());
        }
      });
    });

    // Wait for the roadmap and its canvas, then initialize the visible page once.
    effect(() => {
      if (this.engineStarted || this.engineStarting || !this.webgl) return;
      if (!this.course() || !this.cv3d()) return;
      this.chosenId.set(this.startingIsland());
      this.revealSection(this.chosenId());
      this.engineStarting = true;
      void this.startEngine3d()
        .catch((error: unknown) => {
          this.logger.error('Archipelago initialization failed', error);
        })
        .finally(() => {
          this.engineStarting = false;
          this.engineReady.set(true);
        });
    });

    // The student's real progress (RoadmapStore.completedNodeIds) arrives after the islands are
    // drawn and changes after each reading: repaint which ones are complete without a reload.
    // `updateSections` rebuilds every island (the screen hitches), so it only runs when what the
    // islands show actually changed, not on every progress refetch.
    effect(() => {
      this.store.completedNodeIds();
      // Unlocking also comes from XP, not only from completed nodes: the fog of a unit leaves the
      // island as soon as the progress says it is open.
      this.store.progress();
      this.i18n.lang();
      // Switching groups brings another roadmap: when it lands after the progress, the islands of
      // the previous group must not stay on screen (T-33.1).
      this.course();
      if (!this.engineStarted) return;
      untracked(() => {
        const sections = this.sections3d();
        if (!sections.some(s => s.id === this.chosenId())) this.chooseNearby(null);
        const key = this.progressKey(sections);
        if (key === this.drawnProgressKey) return;
        this.drawnProgressKey = key;
        this.archipelago3d.updateSections(sections);
        this.configurePassages();
      });
    });

    // Unlock celebration of a unit: only a unit of THIS roadmap and commission that was locked when
    // the screen opened and opened later. A reload of another roadmap or another commission never
    // animates, and neither does anything already open on arrival.
    effect(() => {
      const roadmap = this.store.roadmap();
      const progress = this.store.progress();
      const groupId = this.store.selectedGroupId();
      const roadmapId = this.store.roadmapId() ?? this.store.courseCohortId();
      // A name for the course (the unit's context in the sign) comes from Courses and may arrive later.
      const courseName = this.courseName();
      // Only a settled roadmap: while it reloads the islands (and their lock state) are not final.
      if (!roadmap || !progress || !roadmapId || this.store.roadmapStatus() !== 'ready') return;
      const context = { roadmapId, groupId, unitId: null };
      const entries = roadmap.sections.map(section => ({
        id: section.id,
        locked: this.isLocked(section.id),
      }));
      untracked(() => {
        this.celebrations.update(context, entries, id => {
          const section = roadmap.sections.find(candidate => candidate.id === id);
          if (!section) return null;
          return {
            id,
            kind: 'unit' as const,
            name: section.name,
            // A failed (null) or pending ('') course name falls back to the roadmap's.
            unitName: (courseName ?? '') || roadmap.name || null,
          };
        });
      });
    });

    document.addEventListener('visibilitychange', this.onUnlockVisibility);
    // With a 3D archipelago the celebration needs it drawn: the camera trip and the ring are the
    // point. `startEngine3d` releases the queue; without WebGL the sign plays on its own.
    if (this.webgl) this.celebrations.suspend();
    if (document.visibilityState !== 'visible') this.celebrations.suspend();
  }

  protected selectRoadmap(roadmapId: string): void {
    if (!this.roadmapChoices().some(roadmap => roadmap.roadmapId === roadmapId)) return;
    this.activeRoadmapId.set(roadmapId);
    this.store.open(this.courseId, roadmapId);
    void this.router.navigate([], {
      relativeTo: this.route,
      queryParams: { roadmap: roadmapId },
      queryParamsHandling: 'merge',
    });
  }

  ngOnDestroy(): void {
    this.destroyed = true;
    this.stageMusic.stop();
    document.removeEventListener('visibilitychange', this.onUnlockVisibility);
    this.syncSub?.unsubscribe();
    if (this.toastTimer) clearTimeout(this.toastTimer);
    if (this.celebrationTimer) clearTimeout(this.celebrationTimer);
    this.celebrationDone = null;
    this.archipelago3d.destroy();
  }

  /**
   * Plays one unlock of the archipelago: the engine takes the camera to the island and pulses the
   * green ring, and the sign shows when the camera arrives. Without WebGL there is no ring or trip,
   * but the sign still says what opened and closes on its own.
   */
  private playCelebration(target: UnlockTarget, done: () => void): boolean {
    this.revealSection(target.id);
    this.celebrationDone = done;
    const finish = (): void => {
      // Cancelled (Escape, another roadmap): the runner is the one that moved on, nothing to do.
      if (!this.celebrationDone) return;
      this.celebrationDone = null;
      if (this.celebrationTimer) clearTimeout(this.celebrationTimer);
      this.celebrationTimer = null;
      this.celebrationBanner.set(null);
      done();
    };
    if (!this.engineStarted) {
      this.showCelebration(target);
      this.celebrationTimer = setTimeout(finish, UNLOCK_BANNER_MS);
      return true;
    }
    return this.archipelago3d.celebrateUnlockUnit(target.id, {
      onArrive: () => this.showCelebration(target),
      onDone: finish,
    });
  }

  /** Shows the sign, anchored over its island when the camera can say where it is on screen. */
  private showCelebration(target: UnlockTarget): void {
    const anchor = this.engineStarted ? this.archipelago3d.unlockBannerAnchor() : null;
    this.celebrationBanner.set({
      kind: target.kind,
      name: target.name,
      unitName: target.unitName,
      x: anchor ? this.clampBannerX(anchor.x) : null,
      // The sign grows upwards from its anchor: keep it inside the stage at the top.
      y: anchor ? Math.max(120, anchor.y) : null,
    });
  }

  /** Keeps the anchored sign inside the screen on narrow windows. */
  private clampBannerX(x: number): number {
    if (typeof window === 'undefined') return x;
    const width = window.innerWidth || 0;
    if (width <= 0) return x;
    return Math.min(Math.max(x, 140), width - 140);
  }

  /** Closes the sign on screen; the rest of the queue keeps playing (Escape drops it). */
  protected closeCelebration(): void {
    const finish = this.celebrationDone;
    if (!finish) return;
    // The engine owns the ring and the trip: stopping it calls `finish` through its onDone.
    this.archipelago3d.cancelUnlockCelebration();
    if (this.celebrationDone) finish();
  }

  /** Escape drops the celebration on screen and every one still queued. Returns whether it did. */
  private cancelCelebrations(): boolean {
    if (!this.celebrations.isBusy) return false;
    // First forget the pending finish, so the engine's own callback does not move the queue.
    this.celebrationDone = null;
    if (this.celebrationTimer) clearTimeout(this.celebrationTimer);
    this.celebrationTimer = null;
    this.celebrationBanner.set(null);
    this.celebrations.cancel();
    return true;
  }

  private reloadCourseHot(): void {
    this.store.open(this.courseId, this.activeRoadmapId() || null);
    const currentSections = this.visibleSections();

    if (this.engineStarted) {
      const sections = this.sections3d();
      this.drawnProgressKey = this.progressKey(sections);
      this.archipelago3d.updateSections(sections);
      this.configurePassages();
    }

    if (!currentSections.some(u => u.id === this.chosenId())) {
      this.chooseNearby(null);
    }

    this.showToast(this.i18n.t('worldsPage.updated'));
  }

  private showToast(msg: string): void {
    this.toast.set(msg);
    if (this.toastTimer) clearTimeout(this.toastTimer);
    this.toastTimer = setTimeout(() => {
      this.toast.set(null);
    }, 3200);
  }

  private async startEngine3d(): Promise<void> {
    const canvas = this.cv3d()?.nativeElement;
    if (!canvas || !this.course()) return;

    const sections = this.sections3d();
    this.drawnProgressKey = this.progressKey(sections);
    this.stageMusic.select('archipelago');
    try {
      await this.archipelago3d.init(
        canvas,
        sections,
        {
          onSelect: id => this.choose(id, true),
          onNearby: id => {
            if (id) this.docks.remember(this.courseId, id);
            this.chooseNearby(id);
          },
          onPassage: direction => {
            this.nearbyPassage.set(direction);
            if (direction) this.chooseNearby(null);
          },
          onDeselect: () => this.closeCard(),
          onHover: (id, x, y) => {
            this.hoveredId.set(id);
            if (id && x !== undefined && y !== undefined) {
              // A shift of a pixel or two is not worth moving the label for.
              const last = this.hoverPos();
              if (Math.abs(last.x - x) > 2 || Math.abs(last.y - y) > 2) {
                this.hoverPos.set({ x, y });
              }
            }
          },
        },
        // The chosen island, or the one the boat was docked at before entering a unit
        this.chosenId() ?? this.docks.lastOf(this.courseId),
      );
    } finally {
      if (!this.destroyed) {
        this.engineReady.set(true);
      }
    }
    if (this.destroyed) return;

    this.engineStarted = true;
    // Resizes during asynchronous initialization were deferred until the engine was ready.
    this.archipelago3d.resize(canvas.clientWidth, canvas.clientHeight);
    this.archipelago3d.setSelectedSection(this.chosenId());
    // Progress may finish while the first board frame is being painted. Apply that
    // newer state once the island set is fully available.
    const currentSections = this.sections3d();
    const currentProgressKey = this.progressKey(currentSections);
    if (currentProgressKey !== this.drawnProgressKey) {
      this.drawnProgressKey = currentProgressKey;
      this.archipelago3d.updateSections(currentSections);
    }
    this.configurePassages();
    // The world is drawn: the unlock celebration held since the route opened can play now.
    if (document.visibilityState === 'visible') this.celebrations.resume();
  }

  @HostListener('window:resize')
  protected onResize(): void {
    const canvas = this.cv3d()?.nativeElement;
    if (canvas && this.engineStarted) {
      this.archipelago3d.resize(canvas.clientWidth, canvas.clientHeight);
    }
    // The sign is anchored over its island: follow the new framing instead of leaving it elsewhere.
    const banner = this.celebrationBanner();
    if (banner) {
      const anchor = this.engineStarted ? this.archipelago3d.unlockBannerAnchor() : null;
      this.celebrationBanner.set({
        ...banner,
        x: anchor ? this.clampBannerX(anchor.x) : null,
        y: anchor ? Math.max(120, anchor.y) : null,
      });
    }
  }

  @HostListener('document:keydown', ['$event'])
  protected onKeyGlobal(e: KeyboardEvent): void {
    if (this.settingsOpen()) {
      if (e.key === 'Escape') {
        e.preventDefault();
        this.settingsOpen.set(false);
      }
      return;
    }
    if (e.defaultPrevented || (e.target instanceof Element && e.target.closest('[role="dialog"]')))
      return;
    const tag = (e.target as HTMLElement | null)?.tagName;
    if (tag === 'INPUT' || tag === 'TEXTAREA' || tag === 'SELECT') return;

    // Keys 1-9 to select islands quickly
    const num = parseInt(e.key, 10);
    const sections = this.visibleSections();
    if (!isNaN(num) && num >= 1 && num <= sections.length) {
      this.choose(sections[num - 1].id, true);
    } else if (
      e.key === 'Enter' &&
      !(e.target instanceof Element && e.target.closest('button, a'))
    ) {
      e.preventDefault();
      const passage = this.nearbyPassage();
      if (passage) this.changePage(passage);
      else this.enter();
    } else if (e.key === 'Escape') {
      // The unlock celebration is the topmost layer: Escape drops it (and the queue) first.
      if (this.cancelCelebrations()) return;
      if (this.nearbyPassage()) {
        this.nearbyPassage.set(null);
        return;
      }
      if (this.chosenId()) this.closeCard();
      else {
        e.preventDefault();
        this.settingsOpen.set(true);
      }
    }
  }

  /**
   * Island the archipelago opens on: the one the boat was docked at before entering a unit, if the
   * course still has it, or the first one.
   */
  private startingIsland(): string | null {
    const sections = this.course()?.sections ?? [];
    const last = this.docks.lastOf(this.courseId);
    return sections.find(u => u.id === last)?.id ?? sections[0]?.id ?? null;
  }

  /** Closes the selected island card without opening or stopping navigation. */
  protected closeCard(): void {
    this.chosenId.set(null);
    if (this.engineStarted) this.archipelago3d.setSelectedSection(null);
  }

  private chooseNearby(id: string | null): void {
    this.chosenId.set(id);
    if (this.engineStarted) this.archipelago3d.setSelectedSection(id);
  }

  protected choose(id: string, navigate = true): void {
    this.revealSection(id);
    if (this.engineStarted && navigate) {
      this.archipelago3d.sailToward(id);
    } else {
      this.chooseNearby(id);
    }
  }

  protected enter(): void {
    const course = this.course();
    const id = this.chosenId();
    if (!course || !id || this.lockMessage(id)) return;
    this.docks.remember(course.id, id);
    // The world and its loading screen ask for these rigs first: warm them while the route changes.
    this.entryPrefetch.warm();
    void this.router.navigate(['/roadmap/play', course.id, id], { queryParams: this.unitQuery() });
  }

  private configurePassages(): void {
    if (this.engineStarted)
      this.archipelago3d.setPassages(
        this.pageIndex() > 0,
        this.pageIndex() < this.pages().length - 1,
      );
  }

  private renderPage(): void {
    this.hoveredId.set(null);
    this.nearbyPassage.set(null);
    if (!this.engineStarted) return;
    const sections = this.sections3d();
    this.drawnProgressKey = this.progressKey(sections);
    this.archipelago3d.updateSections(sections);
    this.configurePassages();
  }

  private revealSection(id: string | null): void {
    if (!id) return;
    const index = this.pages().findIndex(page => page.some(s => s.id === id));
    if (index < 0 || index === this.pageIndex()) return;
    const arrival = index > this.pageIndex() ? 'previous' : 'next';
    this.pageIndex.set(index);
    // During initial setup the engine has not received its canvas yet.
    if (this.drawnProgressKey) {
      this.chooseNearby(null);
      this.renderPage();
      this.archipelago3d.placeAtPassage(arrival);
    }
  }

  protected requestPage(direction: PassageDirection): void {
    if (this.webgl) this.archipelago3d.sailToPassage(direction);
    else this.changePage(direction);
  }

  protected changePage(direction: PassageDirection): void {
    const next = this.pageIndex() + (direction === 'next' ? 1 : -1);
    if (next < 0 || next >= this.pages().length) return;
    this.chooseNearby(null);
    this.pageIndex.set(next);
    this.renderPage();
    if (this.engineStarted)
      this.archipelago3d.placeAtPassage(direction === 'next' ? 'previous' : 'next');
  }

  /**
   * What the student has to complete before entering the unit, or null when it is open. The lock is
   * derived on the front (graph + progress + the unit's rules), so an island with no accessible node
   * cannot be sailed to either, not only from a direct link.
   */
  protected lockMessage(sectionId: string): string | null {
    this.i18n.lang();
    const section = this.store.sectionById(sectionId);
    const roadmap = this.store.roadmap();
    const progress = this.store.progress();
    if (!section || !roadmap || !progress) return null;
    const state = sectionLockState(section, roadmap, progress);
    if (!state.locked) return null;
    const lock = unitLockOf(this.store.sections(), progress, sectionId);
    if (lock) {
      const message = unitLockMessage(lock);
      return this.i18n.t(message.key, message.params);
    }
    return this.i18n.t(unitLockReasonKey(state.reason));
  }

  protected isLocked(sectionId: string): boolean {
    return this.lockMessage(sectionId) !== null;
  }

  /**
   * Units of the course in their explicit order (`Section.order`), with the state the student sees
   * and, for a locked one, why it is closed and what to do next. The order is the one the course
   * list edits, so the student reads which unit comes before which instead of guessing it.
   */
  protected readonly unitOrder = computed(() => {
    const roadmap = this.store.roadmap();
    const progress = this.store.progress();
    return roadmap && progress ? unitOverviewsOf(roadmap.sections, roadmap, progress) : [];
  });

  /**
   * Stops of the route the map draws, in the order the course list edits, with the first unit as
   * the start and the last one as the goal. It feeds both the 3D path and the DOM one.
   */
  protected readonly routeStops = computed(() => unitRouteStopsOf(this.unitOrder()));

  /** "Unit 3 of 5": the place on the route, read in words and never by colour or fog alone. */
  protected routeOrderLabel(sectionId: string): string | null {
    this.i18n.lang();
    const stop = this.routeStops().find(candidate => candidate.id === sectionId);
    if (!stop) return null;
    return this.i18n.t('worldsPage.routePosition', {
      position: stop.order,
      total: this.routeStops().length,
    });
  }

  /** State of a stop in words, for the DOM route (the map's fog is not a label). */
  protected routeStateLabel(stop: UnitRouteStop): string {
    this.i18n.lang();
    return this.i18n.t(unitRouteStateKey(stop.state));
  }

  /** Accessible name of a DOM route stop: its number, its name, its state and whether it starts. */
  protected routeStopLabel(stop: UnitRouteStop): string {
    this.i18n.lang();
    const parts = [this.routeOrderLabel(stop.id) ?? '', stop.name, this.routeStateLabel(stop)];
    if (stop.isStart) parts.push(this.i18n.t('worldsPage.routeStart'));
    if (stop.isGoal) parts.push(this.i18n.t('worldsPage.routeGoal'));
    return parts.filter(Boolean).join('. ');
  }

  private section(id: string): Section | undefined {
    return this.course()?.sections.find(x => x.id === id);
  }

  private attachmentIds(sectionId: string): string[] {
    const u = this.section(sectionId);
    return u?.modules.flatMap(m => m.attachments.map(x => x.id)) ?? [];
  }

  protected attachmentsOf(sectionId: string): number {
    return this.attachmentIds(sectionId).length;
  }

  /** Islands as the 3D engine draws them, with the student's current progress. */
  private sections3d(): ArchipelagoSection[] {
    // The engine draws the units in array order and numbers them with `order`, so the path
    // follows the order the course list edits, not the order the backend happened to send them
    // in. The zones keep floating next to their unit (HU-58), after it.
    const sections = this.course()?.sections ?? [];
    const units = sections
      .filter(section => !section.parentId)
      .sort((a, b) => (a.order ?? 0) - (b.order ?? 0))
      .map((u, index) => ({
        id: u.id,
        title: u.title,
        biome: u.biome,
        attachments: this.attachmentsOf(u.id),
        visited: this.visitedOf(u.id),
        complete: this.complete(u.id),
        locked: this.isLocked(u.id),
        // the place on the route, so a gap in the stored order never shows as a number
        order: index + 1,
      }));
    const zones = sections
      .filter(section => section.parentId)
      .map(u => ({
        id: u.id,
        title: u.title,
        biome: u.biome,
        attachments: this.attachmentsOf(u.id),
        visited: this.visitedOf(u.id),
        complete: this.complete(u.id),
        locked: this.isLocked(u.id),
        ...(u.parentId ? { parentId: u.parentId } : {}),
      }));
    const visible = new Set(this.visibleSections().map(s => s.id));
    return [...units, ...zones].filter(s => visible.has(s.id));
  }

  /** Fingerprint of the islands as drawn: equal keys mean `updateSections` would change nothing. */
  private progressKey(sections: ArchipelagoSection[]): string {
    return `${this.i18n.lang()}:${JSON.stringify(sections)}`;
  }

  /**
   * Chests read in the section: only the backend's completed nodes (HU-06, on any device). A mark
   * this browser kept is not a reading the backend has, so it does not count.
   */
  protected visitedOf(sectionId: string): number {
    if (!this.course()) return 0;
    const done = this.store.completedNodeIds();
    return this.attachmentIds(sectionId).filter(id => done.has(id)).length;
  }

  /** Towers of the section whose challenge the student passed (backend's plus this browser's). */
  protected passedOf(sectionId: string): number {
    const a = this.course();
    if (!a) return 0;
    const passed = this.store.completedNodeIds();
    const towers =
      this.section(sectionId)
        ?.modules.map(m => m.id)
        .filter(id => !isContentStretch(id)) ?? [];
    return towers.filter(id => passed.has(id)).length;
  }

  /** The stars are the student's progress: a teacher does not see them on the cards. */
  protected showStars(): boolean {
    return this.roles.role() === 'STUDENT';
  }

  protected enterLabel(_sectionId: string): string {
    this.i18n.lang();
    return this.i18n.t('worldsPage.enterIn');
  }

  /**
   * Same rule as inside the island (hex-world-page `allComplete`): every chest read and every
   * tower passed. Counting only the chests marked an island complete after its readings, with its
   * challenges still pending. Its zones count too (HU-58): their challenges are on their own
   * islands, but a unit with a pending zone is not complete.
   */
  protected complete(sectionId: string): boolean {
    const a = this.course();
    const towers =
      this.section(sectionId)
        ?.modules.map(m => m.id)
        .filter(id => !isContentStretch(id)) ?? [];
    const nodes = this.store.sectionById(sectionId);
    const hasZones = !!nodes && zonesOf(nodes).length > 0;
    // A unit without challenges completes by reading its chests: it has none to pass.
    if (!a || (towers.length === 0 && this.attachmentsOf(sectionId) === 0 && !hasZones)) {
      return false;
    }
    const done = this.store.completedNodeIds();
    return (
      this.visitedOf(sectionId) >= this.attachmentsOf(sectionId) &&
      towers.every(id => done.has(id)) &&
      (!nodes || zonesComplete(nodes, done))
    );
  }
}
