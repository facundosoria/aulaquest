import { genOrganicSectionWorld } from '../../domain/world-gen/organic-world';
import { WorldMinimapComponent } from '../../ui/world-minimap/world-minimap.component';
import type { WorldInteractionTarget } from '../../domain/world-interaction';
import { NodeMenuDetailComponent } from '../../ui/unit-node-list/node-menu-detail.component';
import { WorldSettingsComponent } from '../../ui/world-settings/world-settings.component';
import type { AnimationClip } from 'three';

import { AvatarEmotesComponent } from '../../ui/avatar-emotes/avatar-emotes.component';
import { LockedNodeReasonComponent } from '../../ui/unit-node-list/locked-node-reason.component';
import { AvatarRunLoaderComponent } from '../../ui/avatar-run-loader/avatar-run-loader.component';
import { WorldUiSoundDirective } from '../../ui/world-ui-sound.directive';
import {
  AfterViewInit,
  ChangeDetectionStrategy,
  Component,
  computed,
  DestroyRef,
  effect,
  ElementRef,
  HostListener,
  inject,
  input,
  linkedSignal,
  OnDestroy,
  signal,
  untracked,
  viewChild,
} from '@angular/core';
import { DOCUMENT } from '@angular/common';
import { rxResource } from '@angular/core/rxjs-interop';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import {
  type Observable,
  Subject,
  Subscription,
  catchError,
  firstValueFrom,
  of,
  takeUntil,
  timer,
  throwError,
} from 'rxjs';
import type { Section as WorldSection } from '../../domain/world-gen/world-types';
import { SyncChannelService } from '../../data-access/roadmap/sync-channel.service';
import { VisitService } from '../../data-access/roadmap/visit.service';
import { nearestVisibleBlocker } from '../../data-access/roadmap/fog-blocker';
import { RoadmapDataPort } from '../../data-access/roadmap/roadmap-data.port';
import {
  defaultIconKeyOf,
  freeLivesOf,
  isCountableStudentActivity,
  isEditableActivity,
  prerequisiteModeOf,
  type Activity,
  type Connection,
  type MissingRule,
  type NodeBoundary,
  type NodeDetail,
  type Roadmap,
  type Section,
  type SectionReadingProgress,
  type UnlockedNodeDetail,
  activitiesOf,
  sectionPath,
  unitBoundariesOf,
  unitWithZoneNodes,
  withSubsections,
  zonesComplete,
  zonesOf,
} from '../../data-access/roadmap/roadmap.models';
import type { PortalState } from '../../engine/zone-portal';
import type { TowerMarkState } from '../../engine/tower-state-marks';
import { RoadmapStore, groupChoicesOf } from '../../data-access/roadmap/roadmap.store';
import { UnlockBaselineStore } from '../../data-access/roadmap/unlock-baseline.store';
import { ThemeService } from '../../data-access/theme/theme.service';
import {
  consumeReturnPosition,
  saveReturnPosition,
} from '../../data-access/roadmap/return-position';
import {
  organizationPathPrefix,
  scopeOrganizationPath,
} from '../../../../core/organization/organization-route.util';
import { MARKET_RETURN_PARAM } from '../../../marketplace/data-access/market-return.service';
import { isMaterialUrlExpired, openableUrlOf } from '../../domain/material-access';
import {
  worldUnlockOf,
  worldUnlockWithProgress,
  prerequisiteRuleMetOf,
} from '../../domain/world-unlock';
import { DIFFICULTY_LABEL, NODE_TYPE_LABEL } from '../../ui/labels';
import {
  drawableConnections,
  isContentStretch,
  isSectionHidden,
  routeEndsOf,
  worldSectionOf,
  worldZoneOf,
  zonePortalsOf,
} from '../../domain/world-gen/from-nodes';
import {
  type ContentKind,
  contentKindOf,
  defaultContentKindOf,
} from '../../domain/world-gen/content-kind';
import { fogNodeOf } from '../../domain/world-gen/fog-spots';
import { ruleLeaves } from '../../domain/rule-tree';
import {
  blocksOnlyTheAttempt,
  prerequisitesOf,
  sectionLockState,
  unitLockMessage,
  unitLockOf,
  unitLockReasonKey,
} from '../../domain/unlock-rules';
import { unitOverviewsOf } from '../../domain/unit-overview';
import {
  UnlockCelebrationRunner,
  type UnlockSnapshot,
  type UnlockTarget,
} from '../../domain/unlock-celebration';
import {
  ATTACHMENT_EMOJI,
  isWorldBiome,
  type AttachmentMarker,
  type Avatar,
  type Biome,
  type ModulePlaced,
  type NpcSpot,
  type PortalPlaced,
  type WorldLayout,
} from '../../domain/world-gen/world-gen';
import { AssetCacheService } from '../../engine/asset-cache.service';
import { World3dService } from '../../engine/world-3d.service';
import { completeWorldInitialization } from '../../engine/world-initialization';
import { AudioService } from '../../engine/audio.service';
import type { View } from '../../engine/camera-controller';
import { AvatarModularService, type AvatarBuild } from '../../engine/avatar-modular.service';
import { nextAttemptRisksLife } from '../../data-access/challenge-attempt/challenge-attempt.models';
import { ChallengeAttemptService } from '../../data-access/challenge-attempt/challenge-attempt.service';
import { ChallengeIntroService } from '../../../courses/data-access/challenge-intro.service';
import { CourseContentService } from '../../../courses/data-access/course-content.service';
import { ChallengeEntryConfirmComponent } from '../../ui/challenge-entry-confirm/challenge-entry-confirm.component';
import { ReservedLivesService } from '../../data-access/lives/reserved-lives.service';
import {
  NodeFeedbackService,
  ITEM_RECAP_SEEN_STATE,
  itemRecapItems,
  ITEM_RECAP_KINDS,
  type AttemptItemRecapItem,
  type AttemptFeedbackSummary,
  type NodeCountedAttempt,
} from '../../../challenges/data-access/node-feedback.service';
import type {
  AttemptEconomicBreakdown,
  EconomicItemSummary,
} from '../../../challenges/data-access/attempt-economic-breakdown.models';
import { hasPendingEconomicBlocks } from '../../../challenges/data-access/attempt-economic-breakdown.models';
import { AttemptEconomicBreakdownService } from '../../../challenges/data-access/attempt-economic-breakdown.service';
import { AttemptItemRecapComponent } from '../../../challenges/ui/attempt-item-recap/attempt-item-recap.component';
import { RegionalFormatService } from '../../../../core/format';
import {
  AttemptLifeOutcomeService,
  LIST_LIFE_OUTCOME_OPTIONS,
} from '../../../challenges/data-access/attempt-life-outcome.service';
import { I18nPort, TPipe } from '../../../../core/i18n';
import { StageMusicService } from '../../../../core/services/stage-music.service';
import { AccountingApiService } from '../../../accounting/data-access/accounting-http/accounting-api.service';
import { LoggerService } from '../../../../core/logger/logger.service';
import { AuthService } from '../../../../core/auth/auth.service';
import { ToastService } from '../../../../core/services/toast.service';
import { PermissionsService } from '../../../../core/services/permissions.service';
import { ChallengeAudienceService } from '../../../challenges/theoretical-challenges/data-access/challenge-audience.service';
import { ErrorStateComponent } from '../../../../core/ui/error-state/error-state.component';
import { pollEvery } from '../../../../core/utils/poll-every';

/** el equipo del módulo Market screen, lazily loaded under `marketplace` in app.routes.ts. */
const MARKET_ROUTE = '/marketplace';

import { MarketAccessComponent } from '../../ui/market-access/market-access.component';
import { ChestGameComponent } from '../../ui/chest-game/chest-game.component';
import { CHEST_GAME } from '../../data-access/chest-game/chest-game.port';
import {
  chestRefreshDelayMs,
  formatChestCooldown,
} from '../../data-access/chest-game/chest-cooldown';
import type { StudentChestStatus } from '../../domain/chest-game';
import { RewardChestStatus } from '../../data-access/chest-game/reward-chest-status';
import { ShopInteriorComponent } from '../../ui/shop-interior/shop-interior.component';
import {
  NpcDialogueComponent,
  type NpcDialogueFrame,
} from '../../ui/npc-dialogue/npc-dialogue.component';
import {
  ProfessorCharacterService,
  type ProfessorCharacter,
} from '../../data-access/professor-character/professor-character.service';
import {
  customProfessorLines,
  defaultProfessorGreeting,
} from '../../domain/npc/professor-greeting';
import type { AvatarModularConfig } from '../../../harbor/data-access/avatar-config';
import { HexNpcPromptComponent } from '../../ui/hex-npc-prompt/hex-npc-prompt.component';
import {
  afterReadingLine,
  annexIdOf,
  challengeTalk,
  departureLine,
  LIBRARIAN,
  librarianTalk,
  type LibrarianContext,
  type NpcAnnex,
  type NpcChallengeContext,
  type NpcCharacter,
} from '../../domain/npc/npc-dialogue';

/** Step of a talk: a line of it, back from reading an annex, or leaving for the challenge. */
type TalkStep = number | { read: string } | 'going';

import { MaterialAccessComponent } from '../../ui/material-access/material-access.component';
import { NodeDetailComponent } from '../../ui/node-detail/node-detail.component';
import type { UnitContent } from '../../data-access/roadmap/unit-content';
import { contentIconModelOf } from '../../ui/icon-3d/content-icons-3d';
import { Icon3dComponent } from '../../ui/icon-3d/icon-3d.component';
import type { RoadmapIconKey } from '../../ui/icon-3d/icon-3d-geometries';
import {
  isDone,
  UnitNodeListComponent,
  type NodeRow,
} from '../../ui/unit-node-list/unit-node-list.component';
import { UnlockBannerComponent } from '../../ui/unlock-banner/unlock-banner.component';
import { OutOfLivesModalComponent } from '../../ui/out-of-lives-modal/out-of-lives-modal.component';
import { recoveryNodeOf } from '../../domain/lives-recovery';
import {
  LivesNoticeService,
  type OutOfLivesNotice,
} from '../../data-access/lives/lives-notice.service';
import {
  availabilityNoticeOf,
  availabilityWindowStateOf,
  effectiveAvailabilityWindowOf,
  type AvailabilityNotice,
  isUnitLocked,
  loadUnitContentFromRoadmapRead,
  loadUnitContentFromRoadmap,
  unitNodeEntriesOf,
  visibleRuleNamesOf,
  type UnitNodeEntry,
} from '../../data-access/roadmap/unit-content';

import {
  GenericButton,
  GenericButtonStyle,
  GenericCallout,
  GenericEmptyState,
  GenericIcon,
  GenericIconButton,
  GenericPopover,
  GenericSpinner,
  GenericSkeleton,
  GenericProgress,
  GenericTitle,
  GenericTooltip,
} from '@2026-p4-fe/ui';

function firstMissingNodeId(missing?: MissingRule): string | undefined {
  if (!missing) return undefined;
  if (missing.missingElements.length > 0) return missing.missingElements[0];
  for (const group of missing.missingGroups) {
    const nodeId = firstMissingNodeId(group);
    if (nodeId) return nodeId;
  }
  return undefined;
}

/** How long the controls line stays on screen after entering the unit. */
const HINT_MS = 8000;

const CAMERA_KEYS: Record<string, View> = {
  Digit1: 'first',
  Numpad1: 'first',
  Digit2: 'third',
  Numpad2: 'third',
  Digit3: 'free',
  Numpad3: 'free',
};

/**
 * Whether a failed read says nothing about the unit, so it is worth a retry: network down, a
 * timeout (408, 425), throttling (429), a server error or any other unexpected answer. Only an
 * explicit 400/404 (malformed or absent id) or 403 (it is not yours) means «missing». The port's deliberate
 * `courses.not-owned-by-roadmap` (courses are listed by Courses, not by Roadmap) is not a
 * failure either.
 */
function isLookupFailure(err: unknown): boolean {
  if (typeof err !== 'object' || err === null) return true;
  if ('code' in err && err.code === 'courses.not-owned-by-roadmap') return false;
  const status = 'status' in err && typeof err.status === 'number' ? err.status : 0;
  return status !== 400 && status !== 404 && status !== 403;
}

@Component({
  selector: 'app-hex-world-page',
  hostDirectives: [WorldUiSoundDirective],
  changeDetection: ChangeDetectionStrategy.OnPush,
  standalone: true,
  host: {
    '[attr.data-shell-mode]': "'fullbleed'",
    '[attr.data-shell-fullbleed]': "''",
    '[attr.data-worlds-header]': "''",
  },
  imports: [
    RouterLink,
    TPipe,
    MarketAccessComponent,
    ShopInteriorComponent,
    ChestGameComponent,
    NpcDialogueComponent,
    HexNpcPromptComponent,
    GenericButton,
    GenericButtonStyle,
    WorldSettingsComponent,
    GenericIconButton,
    GenericPopover,
    GenericSpinner,
    GenericSkeleton,
    GenericProgress,
    GenericTitle,
    GenericTooltip,
    GenericCallout,
    GenericEmptyState,
    ErrorStateComponent,
    GenericIcon,
    AttemptItemRecapComponent,
    NodeDetailComponent,
    MaterialAccessComponent,
    UnitNodeListComponent,
    LockedNodeReasonComponent,
    NodeMenuDetailComponent,
    Icon3dComponent,
    UnlockBannerComponent,
    ChallengeEntryConfirmComponent,
    OutOfLivesModalComponent,
    AvatarEmotesComponent,
    AvatarRunLoaderComponent,
    WorldMinimapComponent,
  ],
  providers: [World3dService, AssetCacheService],
  templateUrl: './hex-world-page.component.html',
  styleUrl: './hex-world-page.component.css',
})
export class HexWorldPageComponent implements AfterViewInit, OnDestroy {
  private readonly stageMusic = inject(StageMusicService);
  private readonly livesNotice = inject(LivesNoticeService);
  /** Set when the attempt the student left spent their last life; the dialog explains it once. */
  protected readonly outOfLives = signal<OutOfLivesNotice | null>(null);
  /** Recovery node of the course, the way back to a life; null when the roadmap has none. */
  protected readonly recoveryNode = computed(() =>
    recoveryNodeOf(this.store.sections(), this.activeUnitId()),
  );
  private readonly i18n = inject(I18nPort);
  private readonly regional = inject(RegionalFormatService);
  private readonly logger = inject(LoggerService);
  private store = inject(RoadmapStore);
  protected readonly progressFailed = this.store.progressFailed;
  protected retryProgress(): void {
    this.store.refreshProgress();
  }
  private port = inject(RoadmapDataPort);
  private readonly visits = inject(VisitService);
  /** Vidas que un intento abierto retiene: el contador muestra current, el gate usa free. */
  private readonly reservedLives = inject(ReservedLivesService);
  private route = inject(ActivatedRoute);
  private router = inject(Router);
  private syncChannel = inject(SyncChannelService);
  /** Last unlock state of this world, so coming back to the unit still celebrates what opened. */
  private readonly unlockBaselines = inject(UnlockBaselineStore);
  private world3d = inject(World3dService);
  private readonly contentsService = inject(CourseContentService);
  private audio = inject(AudioService);
  private avatarModular = inject(AvatarModularService);
  public theme = inject(ThemeService);
  private challengeAttempts = inject(ChallengeAttemptService);
  /** Modality of an exam node, which the roadmap types as `boss` and a student may only read here. */
  private readonly challengeIntro = inject(ChallengeIntroService);
  private readonly nodeFeedback = inject(NodeFeedbackService);
  private readonly lifeOutcomeService = inject(AttemptLifeOutcomeService);
  private readonly economicBreakdownService = inject(AttemptEconomicBreakdownService);
  private readonly cancelFeedbackRead = new Subject<void>();
  private feedbackGeneration = 0;
  private readonly accounting = inject(AccountingApiService);
  /**
   * Shown from the click on: while the gate and the items are read, before any question, and
   * while the attempt is created, so the student is not left without an answer for seconds.
   */
  readonly opening = computed(
    () => this.challengeAttempts.opening() || this.challengeAttempts.checkingEntry(),
  );
  /** The challenge being opened would reserve equipped items: the student is asked first. */
  readonly entryConfirmation = this.challengeAttempts.entryConfirmation;
  readonly entryItems = this.challengeAttempts.entryConfirmationItems;
  readonly entryBlocked = this.challengeAttempts.entryConfirmationBlocked;
  /** The student enters with the items the challenge reserves. */
  confirmEntry(): void {
    this.challengeAttempts.confirmEntry();
  }
  /** The student enters without the items: nothing is equipped or reserved. */
  enterWithoutItems(): void {
    this.challengeAttempts.enterWithoutItems();
  }
  /** The student does not enter: no attempt is asked for. */
  cancelEntry(): void {
    this.challengeAttempts.cancelEntry();
  }
  /** A question left open when the screen goes would keep every challenge locked. */
  private readonly cancelEntryOnLeave = inject(DestroyRef).onDestroy(() => this.cancelEntry());
  /** The tower button waits, except to come back to the attempt this very tower is creating. */
  isChallengeLocked(nodeId: string): boolean {
    return this.challengeAttempts.isLocked(nodeId);
  }

  /** A recovery challenge is intentionally unavailable while the student still has lives. */
  recoveryChallengeWaitsForNoLives(nodeId: string): boolean {
    const entry = this.unitEntries().find(candidate => candidate.id === nodeId);
    return entry?.status === 'locked' && entry.blockReason === 'lives_available';
  }
  private auth = inject(AuthService);
  /** The charges left of the items an attempt entered with: read only once a recap shows them. */
  private readonly myItems = this.accounting.myItemsResource(() =>
    this.auth.roles() === 'student' &&
    !this.feedback()?.economicItems &&
    this.feedback()?.recapSummary?.result?.reservedItems?.length
      ? this.aid()
      : undefined,
  );
  private toastService = inject(ToastService);
  private readonly permissions = inject(PermissionsService);
  /**
   * The theoretical challenges of the unit that the student's audience leaves out: they stay fogged
   * and locked on the map. A student only; a teacher or an author is not checked.
   */
  private readonly audienceRestricted = inject(ChallengeAudienceService).restrictedChallenges(() =>
    this.isStudentSession() && !this.permissions.can('authorChallenges')
      ? this.unitEntries().flatMap(entry => {
          const challengeId = this.activityOf(entry.id)?.challengeId;
          return entry.type === 'theoretical-challenge' && challengeId ? [challengeId] : [];
        })
      : [],
  );
  private readonly professorCharacterService = inject(ProfessorCharacterService);
  private readonly document = inject(DOCUMENT);
  private readonly cv = viewChild.required<ElementRef<HTMLCanvasElement>>('cv');
  /** The fresh canvas a rebuild swapped in for the template's one, which then holds a lost context. */
  private freshCanvas: HTMLCanvasElement | null = null;

  readonly aid = signal('');
  protected readonly courseProfessors = signal<ProfessorCharacter[]>([]);
  readonly activeUnitId = signal('');
  /** Whether the current island belongs to a nested zone rather than a course unit. */
  protected readonly isZone = computed(
    () => !!this.store.sectionById(this.activeUnitId())?.parentSectionId,
  );
  /**
   * Start and end nodes of the current unit (HU-64), each one a sign in the world with the text the
   * teacher wrote. A zone uses the ones of its unit, at its unit's island, so it has none here.
   */
  protected readonly unitBoundaries = computed(() => {
    const section = this.store.sectionById(this.activeUnitId());
    return section && !section.parentSectionId ? unitBoundariesOf(section) : {};
  });
  /** First and last node of the drawn route: where the start and end signs stand (HU-64). */
  private readonly routeEnds = signal<{ first?: string; last?: string }>({});
  /** The sign of the start or end the student stands next to; null = none. */
  protected readonly nearBoundary = signal<NodeBoundary | null>(null);
  /** The start or end node of the sign the student stands next to. */
  protected readonly shownBoundary = computed(() => {
    const boundary = this.nearBoundary();
    const node = boundary ? this.unitBoundaries()[boundary] : undefined;
    return boundary && node ? { boundary, node } : null;
  });
  readonly title = signal('');
  readonly missing = signal(false);
  /** Course of the route when its unit was not found: the way out goes to its archipelago. */
  readonly missingCourseId = signal('');
  /** The unit could not be looked up (network or server failure): not the same as «not found». */
  readonly lookupFailed = signal(false);
  readonly loading = signal(true);
  readonly pct = signal(0);
  readonly error = signal('');
  /** True once the current world finished loading; a route/biome change after that rebuilds it. */
  private readonly worldReady = signal(false);
  /** Route + biome the drawn world was built from; a change to it triggers a rebuild. */
  private appliedWorldKey = '';
  private worldInitializationGeneration = 0;
  private worldPageDestroyed = false;

  /** Sign of the unlock celebration on screen, over its node when the 3D knows the screen point. */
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
   * Unlocks of the nodes of this unit, played one by one: the runner owns the baseline (nothing on
   * load), the context filter (roadmap, commission and open unit) and the queue; the page only says
   * how to play one celebration in this world.
   */
  private readonly celebrations = new UnlockCelebrationRunner<UnlockTarget>({
    play: (target, done): boolean => this.playCelebration(target, done),
    cancel: (): void => {
      this.world3d.cancelUnlockCelebration();
      this.celebrationBanner.set(null);
    },
    readBaseline: (context): UnlockSnapshot | null => this.unlockBaselines.read('node', context),
    writeBaseline: (snapshot): void => this.unlockBaselines.write('node', snapshot),
  });
  readonly near = signal<AttachmentMarker | null>(null);
  readonly nearTower = signal<ModulePlaced | null>(null);
  readonly nearMarket = signal<ModulePlaced | null>(null);
  /** Portal to a zone of the unit the student stands at (HU-58); null when none is close. */
  readonly nearPortal = signal<PortalPlaced | null>(null);
  /**
   * State of the portal to each zone of the unit (HU-58): locked by the zone's rules, complete with
   * every mandatory node of the zone passed, open otherwise.
   */
  protected readonly portalStates = computed(() => {
    const unit = this.store.sectionById(this.activeUnitId());
    const completed = new Set(this.store.completedNodeIds());
    const states = new Map<string, PortalState>();
    for (const zone of unit ? zonesOf(unit) : []) {
      // A zone is complete with the zones inside it too
      const mandatory = unitWithZoneNodes(zone).activities.filter(activity => activity.isMandatory);
      const complete = mandatory.length > 0 && mandatory.every(a => completed.has(a.id));
      const state: PortalState = complete
        ? 'complete'
        : this.portalLockText(zone.id)
          ? 'locked'
          : 'open';
      states.set(zone.id, state);
    }
    return states;
  });
  /**
   * The same ways as the portals, as links (HU-58): back to the section that holds this one and to
   * each of its zones, so a zone is reachable without the 3D, a screen reader or walking up to its
   * portal. Null when the section has neither.
   */
  protected readonly zoneLinks = computed(() => {
    const section = this.store.sectionById(this.activeUnitId());
    if (!section) return null;
    const parent = section.parentSectionId
      ? this.store.sectionById(section.parentSectionId)
      : undefined;
    const states = this.portalStates();
    const zones = zonesOf(section).map(zone => ({
      id: zone.id,
      name: zone.name,
      state: states.get(zone.id) ?? 'open',
      lock: this.portalLockText(zone.id),
    }));
    return parent || zones.length > 0 ? { parent, zones } : null;
  });
  /** Character within talking range (space biome: a keeper per challenge, and the librarian). */
  readonly nearNpc = signal<NpcSpot | null>(null);
  /**
   * Conversation with a character (null = not talking): which line of its talk is showing, the
   * annex just read when the student comes back from it, or 'going' once they accepted the
   * challenge and are about to be sent there.
   */
  protected readonly talk = signal<{ npc: NpcSpot; step: TalkStep } | null>(null);
  /** Pause on the departure line before moving to the challenge, so it can be read. */
  private static readonly DEPARTURE_MS = 1800;
  private departureTimer?: ReturnType<typeof setTimeout>;
  /**
   * Space: annex a character handed. Its panel is the chest's one (HU-05 node detail and "Leer"),
   * and once read the student is back in the talk with that character.
   */
  protected readonly handedAnnex = signal<{ annex: AttachmentMarker; from: NpcSpot } | null>(null);
  /** Annex whose panel shows: the chest the student stands at, or the one a character handed. */
  protected readonly shownAnnex = computed(() => this.near() ?? this.handedAnnex()?.annex ?? null);

  /** Annexes of a stretch as the characters hand them, with whether they were read. */
  private annexesOf(moduleId?: string): NpcAnnex[] {
    const visited = new Set(this.visitedIds());
    return (this.layout?.attachments ?? [])
      .filter(x => moduleId === undefined || x.moduleId === moduleId)
      .map(x => ({
        id: x.attachmentId,
        // A character never names a content the student cannot see yet (HU-05 CA2).
        title: this.lockedEntryOf(x.attachmentId) ? this.i18n.t('nodeDetail.lockedTitle') : x.title,
        emoji: ATTACHMENT_EMOJI[x.type],
        read: visited.has(x.attachmentId),
      }));
  }

  /** What a keeper says about its challenge, from the student's current progress. */
  private keeperContext(npc: NpcSpot): NpcChallengeContext {
    const tower = this.layout?.modules.find(m => m.moduleId === npc.moduleId);
    const towers = this.towerIds();
    return {
      character: npc.character,
      sectionTitle: this.title(),
      challengeTitle: this.lockedEntryOf(npc.moduleId)
        ? this.i18n.t('hexWorld.lockedNode.challengeTitle')
        : (tower?.title ?? ''),
      challenge: tower?.challenge ?? 'practical',
      passed: this.towerDisplayState(npc.moduleId) === 'passed',
      hasRealChallenge: !!this.activityOf(npc.moduleId)?.challengeId,
      pendingCorrection: this.towerDisplayState(npc.moduleId) === 'pending',
      attemptState: this.countedAttempts().get(npc.moduleId)?.state,
      attemptVerdict: this.countedAttempts().get(npc.moduleId)?.verdict,
      attemptsLeft: this.countedAttempts().get(npc.moduleId)?.attemptsLeft,
      livesPolicy: this.activityOf(npc.moduleId)?.livesPolicy,
      countedAttemptId: this.countedAttempts().get(npc.moduleId)?.countedAttemptId,
      annexes: this.annexesOf(npc.moduleId),
      unit: {
        annexesRead: this.visitedIds().length,
        annexesTotal: this.total(),
        challengesPassed: towers.filter(id => this.towerPassed(id)).length,
        challengesTotal: towers.length,
      },
    };
  }

  /** What the librarian keeps: every annex read, and those of the stretches with no challenge. */
  private libraryContext(character?: NpcCharacter): LibrarianContext {
    const byNpc = !!this.layout?.annexesByNpc;
    // Moon: the librarian hands the annexes of stretches with no challenge (no keeper has them);
    // elsewhere those are chests too
    const loose = new Set([
      ...(this.layout?.modules ?? [])
        .filter(m => byNpc && !m.moduleId.startsWith('__') && !m.challenge)
        .map(m => m.moduleId),
      // A unit without challenges has no tower, so no keeper: its chests are the librarian's too.
      ...(this.layout?.attachments ?? [])
        .filter(x => byNpc && isContentStretch(x.moduleId))
        .map(x => x.moduleId),
    ]);
    const all = this.annexesOf();
    const held = (this.layout?.attachments ?? []).filter(x => loose.has(x.moduleId));
    return {
      character,
      sectionTitle: this.title(),
      read: all.filter(a => a.read),
      held: all.filter(a => held.some(x => x.attachmentId === a.id)),
      annexSource: all.length === 0 ? 'none' : byNpc ? 'guardians' : 'chests',
    };
  }

  /** The line the dialogue box shows, with who says it. */
  protected readonly dialogue = computed(
    (): {
      character: NpcCharacter;
      avatarConfig?: AvatarModularConfig | null;
      frame: NpcDialogueFrame;
    } | null => {
      const talk = this.talk();
      if (!talk) return null;
      this.i18n.lang();
      const { npc, step } = talk;
      if (npc.role === 'professor') {
        const profName = npc.professor?.professorName ?? npc.character.displayName;
        const text = npc.currentLine ?? defaultProfessorGreeting(this.i18n, profName);
        const displayName = profName
          ? this.i18n.t('courses.harbor.hud.professorPrefix', { name: profName })
          : this.i18n.t(npc.character.name);
        return {
          character: {
            ...npc.character,
            displayName,
          },
          avatarConfig: npc.professor?.avatar ?? null,
          frame: {
            text,
            options: [{ id: 'close', label: this.i18n.t('common.actions.close') }],
          },
        };
      }
      if (npc.role === 'librarian') {
        const lines = librarianTalk(this.i18n, this.libraryContext(npc.character));
        const at = typeof step === 'number' ? step : lines.length - 1;
        return { character: npc.character, frame: lines[Math.min(at, lines.length - 1)] };
      }
      const ctx = this.keeperContext(npc);
      if (step === 'going')
        return { character: npc.character, frame: departureLine(this.i18n, ctx) };
      if (typeof step === 'object') {
        return { character: npc.character, frame: afterReadingLine(this.i18n, ctx, step.read) };
      }
      const lines = challengeTalk(this.i18n, ctx);
      return { character: npc.character, frame: lines[Math.min(step, lines.length - 1)] };
    },
  );

  /** Character who hands a stretch's annexes: its keeper, or the librarian if it has none. */
  readonly reading = signal<AttachmentMarker | null>(null);
  readonly inShop = signal(false);
  protected readonly nearRewardChest = signal(false);
  protected readonly chestCourseId = signal<string | null>(null);
  /** A nearby person must remain approachable even when standing beside a building. */
  protected readonly interactionTarget = computed<WorldInteractionTarget | null>(() => {
    const handed = this.handedAnnex();
    if (handed) return { kind: 'attachment', id: handed.annex.attachmentId };
    const npc = this.nearNpc();
    if (npc) return { kind: 'npc', id: npc.moduleId };
    if (this.atCastle()) return { kind: 'castle', id: 'castle' };
    const annex = this.near();
    if (annex) return { kind: 'attachment', id: annex.attachmentId };
    const tower = this.nearTower();
    if (tower) return { kind: 'tower', id: tower.moduleId };
    // A sign stands beside the node it is tied to: walking up to that node selects the node.
    const boundary = this.shownBoundary();
    if (boundary) return { kind: 'boundary', id: boundary.boundary };
    if (this.nearRewardChest() && this.isStudentSession()) return { kind: 'chest', id: 'chest' };
    const market = this.nearMarket();
    if (market) return { kind: 'market', id: market.moduleId };
    const portal = this.nearPortal();
    return portal ? { kind: 'portal', id: portal.zoneId } : null;
  });
  private chestOpener: HTMLElement | null = null;

  private readonly chestGame = inject(CHEST_GAME);
  private readonly chestStatusState = new RewardChestStatus();
  protected readonly chestStatus = this.chestStatusState.status;

  private syncRewardChestAvailability(): void {
    this.world3d.setRewardChestAvailable(
      this.isStudentSession() &&
        this.chestStatusState.availableAt(this.chestNow()) &&
        !this.chestCourseId() &&
        !this.inShop(),
    );
  }

  private async refreshChestStatus(courseId: string): Promise<void> {
    if (this.worldPageDestroyed || this.aid() !== courseId) return;
    this.chestNow.set(Date.now());
    const status = await this.chestStatusState.refresh(courseId, () =>
      this.chestGame.getStatus(courseId),
    );
    if (status && !this.worldPageDestroyed && this.aid() === courseId) {
      this.scheduleChestRefresh(courseId, status);
    }
  }

  private chestRefreshTimer: ReturnType<typeof setTimeout> | undefined;
  private chestTickTimer: ReturnType<typeof setInterval> | undefined;
  private readonly chestFetchedAt = signal(Date.now());
  private readonly chestNow = signal(Date.now());

  /** Refetches the status when the cooldown or active window ends, and ticks the countdown while cooling down. */
  private scheduleChestRefresh(courseId: string, status: StudentChestStatus): void {
    clearTimeout(this.chestRefreshTimer);
    clearInterval(this.chestTickTimer);
    const now = Date.now();
    this.chestFetchedAt.set(now);
    this.chestNow.set(now);
    if (!status.enabled) return;
    if (status.available) {
      if (!status.expiresAt) return;
      const expiresMs = Date.parse(status.expiresAt);
      if (Number.isNaN(expiresMs) || expiresMs <= now) return;
      this.chestRefreshTimer = setTimeout(
        () => {
          if (!this.worldPageDestroyed) void this.refreshChestStatus(courseId);
        },
        expiresMs - now + 500,
      );
      return;
    }
    // Roadmap rounds the remaining time down to whole seconds: 0 still means «a moment», not
    // «ready», so the status is asked again shortly instead of leaving the panel stuck on it.
    if (status.cooldownRemainingSeconds > 0) {
      this.chestTickTimer = setInterval(() => this.chestNow.set(Date.now()), 15_000);
    }
    this.chestRefreshTimer = setTimeout(() => {
      clearInterval(this.chestTickTimer);
      if (!this.worldPageDestroyed) void this.refreshChestStatus(courseId);
    }, chestRefreshDelayMs(status.cooldownRemainingSeconds));
  }

  /** True when the E key / the panel button can actually open the chest right now. */
  protected readonly chestOpenable = computed(() => {
    const status = this.chestStatus();
    return (
      this.nearRewardChest() &&
      this.isStudentSession() &&
      !(status && (!status.enabled || !status.available))
    );
  });

  protected readonly formattedCooldownTime = computed(() => {
    const status = this.chestStatus();
    if (!status) return '';
    const elapsed = Math.floor((this.chestNow() - this.chestFetchedAt()) / 1000);
    return formatChestCooldown(status.cooldownRemainingSeconds, elapsed);
  });

  protected openRewardChest(): void {
    const status = this.chestStatus();
    if (
      !this.nearRewardChest() ||
      !this.isStudentSession() ||
      this.chestCourseId() ||
      this.inShop() ||
      (status && (!status.enabled || !status.available))
    )
      return;
    const courseId = this.aid();
    if (!courseId) return;
    this.chestOpener =
      document.activeElement instanceof HTMLElement ? document.activeElement : null;
    this.world3d.resetRewardChest();
    this.chestCourseId.set(courseId);
  }

  protected closeRewardChest(): void {
    this.chestCourseId.set(null);
    const courseId = this.aid();
    if (courseId && this.isStudentSession()) {
      void this.refreshChestStatus(courseId);
    }
    const opener = this.chestOpener;
    this.chestOpener = null;
    if (opener?.isConnected) opener.focus();
  }

  protected markChestStarted(): void {
    this.chestStatusState.invalidate();
  }

  protected celebrateChest(): void {
    this.world3d.revealRewardChest();
  }

  /** Element that opened the shop (market banner or the E key), to return focus on close. */
  private shopOpener: HTMLElement | null = null;

  /**
   * HU-05: detail of the content chest the student is at, from GET /courses/{c}/nodes/{n}
   * instead of the roadmap payload, so the backend's unlock rule decides what is shown. Chests
   * keep the node id; idle for chests that are not content nodes (e.g. milestones).
   */
  /** Id of the content node whose detail is shown (chest or reading), if any. */
  private readonly detailNodeId = computed((): string | undefined => {
    const m = this.reading() ?? this.shownAnnex();
    return m && this.isContentNode(m.attachmentId) ? m.attachmentId : undefined;
  });

  protected readonly nodeDetail = rxResource({
    params: () => {
      // Staff read it too (backend #205): the teacher preview sees the same detail and material as
      // the student, with no enrolment or unlock. An older backend answers 403: the panel then
      // falls back to what the roadmap knows.
      const nodeId = this.detailNodeId();
      return nodeId ? { courseCohortId: this.aid(), nodeId } : undefined;
    },
    stream: ({ params }) => this.port.getNodeDetail(params.courseCohortId, params.nodeId),
  });

  /**
   * Read-only activity behind the annex the teacher is standing at, for the preview: a teacher
   * cannot read the student-gated node detail, so the preview shows what the roadmap knows.
   */
  protected readonly annexActivity = computed(() => {
    const annex = this.shownAnnex();
    return annex ? this.activityOf(annex.attachmentId) : undefined;
  });

  /** Read-only activity behind the challenge the teacher previews (from the roadmap data). */
  protected readonly challengeActivity = computed(() => {
    const challenge = this.challenge();
    return challenge ? this.activityOf(challenge.moduleId) : undefined;
  });

  protected readonly canPreviewChallenges = computed(() =>
    this.permissions.can('previewChallenges'),
  );

  /** Opens the Motor preview with the challenge content; it never starts an attempt. */
  protected openChallengePreview(activity: Activity): void {
    if (!activity.challengeId) return;
    this.keepReturnPose();
    void this.router.navigate(['/challenges', activity.challengeId, 'preview'], {
      queryParams: {
        origin: 'roadmap',
        courseCohortId: this.aid(),
        nodeId: activity.id,
        returnUrl: this.router.url,
      },
    });
  }

  /** Labels for the read-only challenge detail of the teacher preview. */
  protected readonly NODE_TYPE_LABEL = NODE_TYPE_LABEL;
  protected readonly DIFFICULTY_LABEL = DIFFICULTY_LABEL;

  /** Label of a PAR-01 difficulty key; custom keys read as the admin named them. */
  difficultyLabel(key: string): string {
    this.i18n.lang();
    const known = DIFFICULTY_LABEL[key];
    if (known) return this.i18n.t(known);
    return key.replace(/[_-]+/g, ' ').replace(/\b\p{L}/gu, letter => letter.toUpperCase());
  }

  protected readonly currentNodeDetail = computed((): NodeDetail | undefined => {
    const detail = this.nodeDetail.hasValue() ? this.nodeDetail.value() : undefined;
    if (detail?.status !== 'unlocked') return detail;
    if (detail.readByMe || !this.visitedIds().includes(detail.id)) return detail;
    return { ...detail, readByMe: true };
  });

  /** Courses sections of this unit and its zones, where the node material is looked up. */
  protected readonly unitCourseSectionIds = computed(() => {
    const unit = this.store.sectionById(this.activeUnitId());
    return unit
      ? withSubsections([unit]).flatMap(section =>
          section.courseSectionId ? [section.courseSectionId] : [],
        )
      : [];
  });

  /** Courses contents of the unit and its zones: where what each content node holds is read from. */
  private readonly unitContents = this.contentsService.listContentsBySection(
    () => this.aid() || undefined,
    () => this.unitCourseSectionIds(),
  );

  /**
   * What each content node of the unit holds (video, file, link or HTML page), by node id, so the
   * world draws the right icon over it. A node whose content Courses does not return is left out and
   * keeps the icon its own type gives it.
   */
  protected readonly contentKinds = computed((): ReadonlyMap<string, ContentKind> => {
    const kinds = new Map<string, ContentKind>();
    const unit = this.store.sectionById(this.activeUnitId());
    if (!unit || !this.unitContents.hasValue()) return kinds;
    const contents = new Map(
      Object.values(this.unitContents.value() ?? {})
        .flat()
        .map(content => [content.id, content] as const),
    );
    for (const activity of activitiesOf([unit])) {
      const content = activity.contentId ? contents.get(activity.contentId) : undefined;
      if (content) kinds.set(activity.id, contentKindOf(content));
    }
    return kinds;
  });

  /** What the content being read holds: Courses' answer when it is known, else the chest's own type. */
  protected readonly readingKind = computed((): ContentKind | null => {
    const chest = this.reading();
    return chest ? this.chestKindOf(chest) : null;
  });

  /** What a chest holds: Courses' answer when it is known, else what its own type says. */
  protected chestKindOf(chest: AttachmentMarker): ContentKind {
    return this.contentKinds().get(chest.attachmentId) ?? defaultContentKindOf(chest.type);
  }

  protected readonly contentIconModelOf = contentIconModelOf;

  protected readonly unlockedNodeDetail = computed((): UnlockedNodeDetail | undefined => {
    const detail = this.currentNodeDetail();
    return detail?.status === 'unlocked' ? detail : undefined;
  });

  /** The student opened the material of the reading on screen (viewer or new tab); per reading. */
  protected readonly materialSeen = linkedSignal<string | undefined, boolean>({
    source: () => this.reading()?.attachmentId,
    computation: () => false,
  });

  /**
   * «Finalizar» only once the content was really looked at: a reading with a material to open
   * waits until the student opens it. One already read, one without an openable material (text,
   * draft, unavailable) and the teacher preview finish as before. While the detail of a student's
   * reading is loading it is not known yet whether there is a material, so it waits too.
   */
  protected readonly canFinishReading = computed(() => {
    const m = this.reading();
    if (!m) return false;
    if (this.visitedIds().includes(m.attachmentId)) return true;
    if (!this.isStudentSession() || !this.detailNodeId()) return true;
    if (this.nodeDetail.isLoading()) return false;
    const material = this.unlockedNodeDetail()?.material;
    return !openableUrlOf(material) || this.materialSeen();
  });

  /** Whether the last attempt to open the material of the shown node failed; resets per node. */
  protected readonly materialOpenFailed = linkedSignal<string | undefined, boolean>({
    source: () => this.currentNodeDetail()?.id,
    computation: () => false,
  });

  /**
   * Set while a fresh URL is awaited: the node the student asked to open and the detail they had
   * when its URL was found expired. The renewal only ever opens that node's material.
   */
  private readonly renewalBase = signal<{
    nodeId: string;
    detail: NodeDetail | undefined;
  } | null>(null);

  /**
   * The signed URL of the material is expired or about to be (T-42.3): fetch the node detail again
   * (the resource's `reload()`) and open the URL it brings. Ignored while a renewal is in flight.
   */
  protected renewMaterial(): void {
    if (this.renewalBase()) return;
    const nodeId = this.detailNodeId();
    if (!nodeId) return;
    this.materialOpenFailed.set(false);
    const base = { nodeId, detail: this.currentNodeDetail() };
    if (!this.nodeDetail.reload()) {
      this.materialOpenFailed.set(true);
      return;
    }
    this.renewalBase.set(base);
  }

  /** Opens the renewed URL in a new tab, or flags the failure when it is still expired or missing. */
  private finishMaterialRenewal(): void {
    this.renewalBase.set(null);
    const material = this.unlockedNodeDetail()?.material;
    const url = openableUrlOf(material);
    if (!url || isMaterialUrlExpired(material?.accessUrlExpiresAt, Date.now())) {
      this.materialOpenFailed.set(true);
      return;
    }
    // Not `noopener` in the features string: it makes `open` return null, which hides a blocked
    // pop-up. The opener is cut by hand instead.
    const tab = this.document.defaultView?.open(url, '_blank');
    if (!tab) {
      this.materialOpenFailed.set(true);
      return;
    }
    tab.opener = null;
  }

  protected readonly nodeDetailErrorMessage = computed((): string => {
    const error: unknown = this.nodeDetail.error();
    const status =
      typeof error === 'object' && error !== null && 'status' in error ? error.status : undefined;
    this.i18n.lang();
    return this.i18n.t(status === 403 ? 'hexWorld.contentNotYours' : 'hexWorld.tryAgainSoon');
  });

  /** `?node=<id>` from the unit's content list (T-05.4): the character goes to that chest. */
  readonly node = input<string>();
  /**
   * Route params and the `?biome=` preview, as reactive inputs (component input binding): changing
   * any of them rebuilds the world instead of keeping the island that was first drawn. Without
   * this, switching the biome of a unit left the old world (and avatar) in place.
   */
  readonly id = input<string>();
  readonly sectionId = input<string>();
  /** `?biome=` preview of another world (component input binding), without editing the section. */
  readonly biome = input<string>();
  /** `?roadmap=` roadmap selection (component input binding, T-62.5 / D-2). */
  readonly roadmap = input<string>();
  readonly roadmapId = computed(
    () => this.roadmap() ?? this.route.snapshot.queryParamMap.get('roadmap'),
  );
  readonly unitQuery = computed(() => {
    const rid = this.roadmapId();
    const groupId = this.route.snapshot.queryParamMap.get('group');
    const from = this.route.snapshot.queryParamMap.get('from');
    if (!rid && !groupId && !from) return undefined;
    return {
      ...(rid ? { roadmap: rid } : {}),
      ...(groupId ? { group: groupId } : {}),
      ...(from ? { from } : {}),
    };
  });
  /** Whether the panel with the unit's content list is shown. */
  readonly contentsOpen = signal(false);
  protected readonly nodeMenuDetail = signal<NodeRow | null>(null);

  /**
   * HU-05 (T-05.4): content nodes of this unit with their status, each one through the node detail
   * endpoint, so the list applies the same unlock rule as the chest detail. Idle until the world
   * knows its course and unit.
   */
  private readonly loadUnitContentForPage = (params: {
    courseCohortId: string;
    sectionId: string;
    groupId: string | undefined;
  }): Observable<UnitContent> => {
    const roadmap = this.heldPrimaryRoadmapOf(params.courseCohortId);
    if (roadmap) {
      return loadUnitContentFromRoadmap(
        this.port,
        roadmap,
        params.courseCohortId,
        params.sectionId,
      );
    }
    return this.loadUnitContentFromRoadmapFallback(params);
  };

  /**
   * The primary roadmap the store already holds for this course, read with the group the page
   * would ask for; null otherwise. A roadmap opened by `?roadmap=` or still loading is never reused
   * in place of the course's primary one.
   */
  private heldPrimaryRoadmapOf(courseCohortId: string): Roadmap | null {
    const store = this.store;
    if (store.courseCohortId() !== courseCohortId || store.roadmapId() !== null) return null;
    return store.roadmapStatus() === 'ready' ? store.roadmap() : null;
  }

  private loadUnitContentFromRoadmapFallback(params: {
    courseCohortId: string;
    sectionId: string;
    groupId: string | undefined;
  }): Observable<UnitContent> {
    return loadUnitContentFromRoadmapRead(
      this.port.getRoadmap(params.courseCohortId, params.groupId, { quiet: true }),
      this.port,
      params.courseCohortId,
      params.sectionId,
    );
  }

  protected readonly unitContent = rxResource({
    params: () =>
      this.aid() && this.activeUnitId()
        ? {
            courseCohortId: this.aid(),
            sectionId: this.activeUnitId(),
            // The group the student chose, not the backend's default: that one only shows up once
            // the roadmap arrives, and following it would read the unit twice (T-33.1).
            groupId: this.store.chosenGroupId() ?? undefined,
          }
        : undefined,
    stream: ({ params }) => this.loadUnitContentForPage(params),
  });

  /**
   * Whether the session itself is a student's. `auth.roles()` is the role of the session, not
   * `RoadmapRoleService.role()`, which follows the teacher preview: a teacher previewing the
   * student view still must not call an endpoint that answers 403 for them and would then read
   * as "not enrolled". The inventory lives on its own page, not in the world.
   */
  protected readonly isStudentSession = computed(() => this.auth.roles() === 'student');

  /**
   * Why a challenge cannot be played although the counter shows lives: one of them is held by an
   * open attempt. It names the challenge the attempt list reports, so the student knows where to go.
   */
  protected readonly reservedLifeNotice = computed<string | null>(() => {
    this.i18n.lang();
    const count = this.reservedLives.reserved();
    // Only when the reservation is what blocks the student: with another free life, nothing is.
    if (count === 0 || this.reservedLives.free() > 0 || !this.isStudentSession()) return null;
    const title = this.reservedLives.holders()[0]?.title?.trim() ?? '';
    if (title) {
      return this.i18n.t(count === 1 ? 'hexWorld.reservedLifeOne' : 'hexWorld.reservedLifeMany', {
        count,
        title,
      });
    }
    return this.i18n.t(
      count === 1 ? 'hexWorld.reservedLifeUnknownOne' : 'hexWorld.reservedLifeUnknownMany',
      { count },
    );
  });

  /** Takes the student to the attempt that holds the life. */
  protected openMyAttempts(): void {
    this.audio.playClick();
    void this.router.navigate(['/attempts']);
  }

  /**
   * Refs used to move the focus back to the toggle of the unit's node list, without ever pulling
   * it into the world: Enter or Esc closes the list (T-05.4).
   */
  protected readonly contentsPanel = viewChild<ElementRef<HTMLElement>>('contentsPanel');
  // `read` is required: a template ref on a component host resolves to the instance, not the node.
  private readonly contentsToggle = viewChild('contentsToggle', { read: ElementRef });

  private readonly unitNodes = computed(() =>
    this.unitContent.hasValue() ? this.unitContent.value().nodes : [],
  );
  /** HU-14: every node of the unit (not only content) with the student's status and block reason. */
  protected readonly unitEntries = computed(() => {
    const section = this.store.sectionById(this.activeUnitId());
    if (!section) return [];
    // A teacher/gestor preview sees every node as available: nothing is locked for them.
    if (!this.isStudentSession()) {
      return section.activities.filter(isEditableActivity).map((activity): UnitNodeEntry => ({
        id: activity.id,
        type: activity.type,
        status: 'enabled' as const,
        isMandatory: activity.isMandatory,
        livesPolicy: activity.livesPolicy,
        title: activity.name,
        ...effectiveAvailabilityWindowOf(section, activity),
      }));
    }
    return unitNodeEntriesOf(section, this.store.progress(), this.unitNodes());
  });
  /**
   * The entry of a node the student cannot reach yet. Left out: a recovery node, meant to be seen
   * while it waits; a lock that only stops the attempt, which has its own message; and a state
   * still unknown (progress loading, a service down), where the gate has the last word.
   */
  private lockedEntryOf(nodeId: string | undefined): UnitNodeEntry | undefined {
    if (!nodeId || !this.isStudentSession()) return undefined;
    const entry = this.unitEntries().find(candidate => candidate.id === nodeId);
    if (entry?.status !== 'locked') return undefined;
    if (entry.livesPolicy === 'RECOVERY' || this.activityOf(nodeId)?.livesPolicy === 'RECOVERY') {
      return undefined;
    }
    const reason = entry.blockReason;
    const settled = !!reason && reason !== 'unknown' && reason !== 'origin_unavailable';
    return settled && !blocksOnlyTheAttempt(reason) ? entry : undefined;
  }

  /** The tower in front of the student, when it is locked and it has no attempt of theirs. */
  protected readonly lockedTowerEntry = computed(() => {
    const target = this.interactionTarget();
    if (target?.kind !== 'tower' || this.towerDisplayState(target.id) !== 'normal')
      return undefined;
    return this.lockedEntryOf(target.id);
  });

  /** Title of the unavailable-challenge panel when its tower is locked: never the node's name. */
  protected readonly lockedChallengeTitle = computed(() =>
    this.lockedEntryOf(this.challenge()?.moduleId)
      ? this.i18n.t('hexWorld.lockedNode.challengeTitle')
      : null,
  );

  /** The locked content on screen, unless a date already explains it better. */
  protected readonly lockedContentEntry = computed(() =>
    this.contentAvailabilityCopy() ? undefined : this.lockedEntryOf(this.detailNodeId()),
  );

  /** Availability notice shown on the 3D content card and its detail eye. */
  protected readonly contentAvailabilityNotice = computed((): AvailabilityNotice | undefined => {
    const nodeId = this.detailNodeId();
    const entry = this.unitEntries().find(candidate => candidate.id === nodeId);
    if (!entry) return undefined;
    this.i18n.lang();
    return availabilityNoticeOf(entry, {
      translate: (key, params) => this.i18n.t(key, params),
      dateTime: value => this.regional.dateTime(value),
      date: value => this.regional.date(value),
    });
  });
  /** Exact reason and instant for a date-locked content node; other locks keep the generic copy. */
  protected readonly contentAvailabilityCopy = computed(
    (): { title: string; body: string } | undefined => {
      const nodeId = this.detailNodeId();
      const entry = this.unitEntries().find(candidate => candidate.id === nodeId);
      if (!entry) return undefined;
      this.i18n.lang();
      const state = availabilityWindowStateOf(entry);
      if (state === 'scheduled' && entry.availableFrom) {
        const dateTime = this.regional.dateTime(entry.availableFrom);
        return {
          title: this.i18n.t('unitNodeList.availability.scheduledTitle'),
          body: this.i18n.t('unitNodeList.availability.scheduledBody', { dateTime }),
        };
      }
      if (state === 'expired' && entry.availableUntil) {
        const dateTime = this.regional.dateTime(entry.availableUntil);
        return {
          title: this.i18n.t('unitNodeList.availability.expiredTitle'),
          body: this.i18n.t('unitNodeList.availability.expiredBody', { dateTime }),
        };
      }
      return undefined;
    },
  );
  /** Node prerequisites supplied to the list for older Gate responses without a `missing` tree. */
  protected readonly prerequisiteIdsByNode = computed(() => {
    const connections = this.worldConnections();
    const result = new Map<string, readonly string[]>();
    for (const activity of activitiesOf(this.store.roadmap()?.sections ?? [])) {
      result.set(
        activity.id,
        activity.rule ? ruleLeaves(activity.rule) : prerequisitesOf(connections, activity.id),
      );
    }
    return result;
  });
  /** Prerequisite details for nodes still hidden by their own rule in the 3D world. */
  protected readonly foggedNodeInfo = computed(() => {
    const result = new Map<
      string,
      { blockerId?: string; blockerName?: string; blockerUnit?: string }
    >();
    const done = this.completedNodeIds();
    const names = this.visibleNodeNames();
    const sections = this.store.sections();
    const unitEntryIds = new Set(this.unitEntries().map(entry => entry.id));
    /** Path of the unit a node lives in, when it is not one of this unit's. */
    const otherUnitOf = (nodeId: string): string | undefined => {
      if (unitEntryIds.has(nodeId)) return undefined;
      const owner = withSubsections(sections).find(section =>
        section.activities.some(activity => activity.id === nodeId),
      );
      return owner
        ? sectionPath(sections, owner.id)
            .map(section => section.name)
            .join(' › ')
        : undefined;
    };
    const missingByNode = new Map(
      (this.store.progress()?.nodes ?? []).map(node => [node.nodeId, node.missing] as const),
    );
    const previousOf = (nodeId: string): string | undefined =>
      firstMissingNodeId(missingByNode.get(nodeId)) ??
      this.prerequisiteIdsByNode()
        .get(nodeId)
        ?.find(id => !done.has(id));
    for (const entry of this.unitEntries()) {
      if (this.isOpenNode(entry.id)) continue;
      // The audience names no one: a locked challenge says nothing about the prerequisites.
      if (this.isAudienceRestricted(entry.id)) {
        result.set(entry.id, {});
        continue;
      }
      // The requirement right behind the node can be locked itself, and a locked node has no
      // name for the student: the one to name is the first the student can see along the chain.
      const blockerId = nearestVisibleBlocker(
        previousOf(entry.id),
        id => names.has(id),
        previousOf,
      );
      result.set(entry.id, {
        blockerId,
        blockerName: blockerId ? names.get(blockerId) : undefined,
        blockerUnit: blockerId ? otherUnitOf(blockerId) : undefined,
      });
    }
    return result;
  });
  /** Names of visible nodes, units and subsections for both the node list and its detail dialog. */
  protected readonly visibleNodeNames = computed(() =>
    visibleRuleNamesOf(this.store.sections(), this.store.progress()),
  );
  /** Node highlighted by the unit list; null when pointer and focus leave it. */
  protected readonly hoveredNode = signal<string | null>(null);
  /** Every node of the unit only reveals it exists: the world is shown, but locked (HU-05 CA2). */
  protected readonly unitLocked = computed(() => isUnitLocked(this.unitEntries()));
  /** Every node locked for lack of lives: the unit says so instead of "it will unlock later". */
  protected readonly unitOutOfLives = computed(
    () =>
      this.unitLocked() &&
      this.unitEntries().every(entry => 'blockReason' in entry && entry.blockReason === 'no_lives'),
  );
  /** Lives the student can put in play now, or null while the progress is not known. */
  protected readonly freeLives = computed(() => {
    const progress = this.store.progress();
    return progress ? freeLivesOf(progress) : null;
  });
  /** Unit entries that belong in learning-progress totals; waiting recovery nodes remain visible. */
  protected readonly countableUnitEntries = computed(() =>
    this.unitEntries().filter(
      entry =>
        entry.completionCountable ??
        isCountableStudentActivity(entry, this.store.progress()?.recoveryPending),
    ),
  );
  /**
   * What the unit still waits for in words (HU-58, T-58.4): the units to complete and the XP missing,
   * for the node list. Null when the student can enter it, or for a teacher preview.
   */
  protected readonly unitLockText = computed((): string | null => {
    this.i18n.lang();
    if (!this.isStudentSession()) return null;
    const lock = unitLockOf(this.store.sections(), this.store.progress(), this.activeUnitId());
    if (!lock) return null;
    const message = this.lockMessage(lock);
    return this.i18n.t(message.key, message.params);
  });

  /**
   * Set when the unit waits for others (its rules or an entry prerequisite from another unit): the
   * biome is not shown, only which units to complete. Reaching it by URL ends here too, not only
   * from the archipelago. Derived on the front, so the lock works even when the backend reports no
   * `unit_prerequisite_pending`.
   */
  protected readonly unitRulesLock = computed(() => {
    this.i18n.lang();
    // A teacher/gestor preview never locks a unit: they are reviewing, not playing.
    if (!this.isStudentSession()) return null;
    const section = this.store.sectionById(this.activeUnitId());
    const roadmap = this.store.roadmap();
    const progress = this.store.progress();
    if (!section || !roadmap || !progress) return null;
    const state = sectionLockState(section, roadmap, progress);
    if (!state.locked) return null;
    const lock = unitLockOf(this.store.sections(), progress, section.id);
    if (lock) {
      const message = this.lockMessage(lock);
      return this.i18n.t(message.key, message.params);
    }
    return this.i18n.t(unitLockReasonKey(state.reason));
  });

  /**
   * This unit in the explicit order of the course (`Section.order`), with its state, the reason it
   * is closed and what to do next. Null without progress (a teacher preview) or for a unit that is
   * not in the roadmap.
   */
  protected readonly unitOrderEntry = computed(() => {
    const roadmap = this.store.roadmap();
    const progress = this.store.progress();
    if (!roadmap || !progress) return null;
    return (
      unitOverviewsOf(roadmap.sections, roadmap, progress).find(
        unit => unit.id === this.activeUnitId(),
      ) ?? null
    );
  });

  /**
   * What the page of a locked unit says: why it is closed, where it sits in the order (edited in
   * the course list) and what the student has to do next. Empty when the unit is not locked.
   */
  protected readonly unitLockDescription = computed((): string => {
    this.i18n.lang();
    const reason = this.unitRulesLock();
    if (!reason) return '';
    const parts = [reason];
    const entry = this.isZone() ? null : this.unitOrderEntry();
    if (entry) {
      parts.push(
        this.i18n.t('worldsPage.unitOrder.positionOf', {
          position: entry.position,
          total: this.store.sections().length,
        }),
      );
      if (entry.nextStep) parts.push(this.i18n.t(entry.nextStep.key, entry.nextStep.params));
    }
    if (!this.isZone()) parts.push(this.i18n.t('worldsPage.unitOrder.whereEdited'));
    return parts.join(' ');
  });

  /** Uses zone-specific prerequisite wording on a zone island. */
  private lockMessage(lock: NonNullable<ReturnType<typeof unitLockOf>>): {
    key: string;
    params: Record<string, string>;
  } {
    const message = unitLockMessage(lock);
    return this.isZone()
      ? { ...message, key: message.key.replace('unitLocked', 'zoneLocked') }
      : message;
  }

  /** What to do next when the unit's own contents are all locked, or null when there is nothing. */
  protected readonly unitLockedNextStep = computed((): string | null => {
    this.i18n.lang();
    if (this.isZone()) return null;
    const next = this.unitOrderEntry()?.nextStep;
    return next ? this.i18n.t(next.key, next.params) : null;
  });

  /**
   * Mandatory reading of this unit (HU: reading progress), for the HUD pill. Only a student has
   * one: Roadmap answers 403 to the staff preview of the same unit.
   */
  protected readonly readingProgress = rxResource({
    // The endpoint answers 403 to anyone who is not a student, so a teacher preview must not
    // ask for it (the rest of the page already treats non-students as a preview).
    params: () => {
      if (!this.isStudentSession()) return undefined;
      const studentId = this.auth.currentUser()?.id;
      return this.isStudentSession() && this.aid() && this.activeUnitId()
        ? { courseCohortId: this.aid(), sectionId: this.activeUnitId(), studentId }
        : undefined;
    },
    stream: ({ params }): Observable<SectionReadingProgress | undefined> => {
      if (!params.studentId) {
        this.toastService.error(this.i18n.t('hexWorld.sessionRequired'));
        return of(undefined);
      }
      return this.port
        .getSectionReadingProgress(params.studentId, params.courseCohortId, params.sectionId)
        .pipe(
          // 403/404 means this student has no reading progress to show (not enrolled, or the
          // section is not theirs), not a failed read worth a retry.
          catchError((error: unknown) =>
            isLookupFailure(error) ? throwError(() => error) : of(undefined),
          ),
        );
    },
  });

  /** Retries only the reading query; does not recreate the world or repeat an attempt. */
  retryReadingProgress(): void {
    if (!this.readingProgress.isLoading()) this.readingProgress.reload();
  }

  /** Unit completion includes every read content and completed challenge. */
  protected readonly unitProgress = computed(() => {
    const entries = this.countableUnitEntries();
    return { done: entries.filter(isDone).length, total: entries.length };
  });

  /** Tower whose panel is open: a teacher preview, or a tower without a challenge to play. */
  readonly challenge = signal<ModulePlaced | null>(null);
  readonly feedback = signal<{
    tower: ModulePlaced;
    status: 'loading' | 'ready' | 'error';
    recapAttemptId?: string;
    step: 'items' | 'summary';
    counted?: NodeCountedAttempt;
    summary?: AttemptFeedbackSummary;
    /** The attempt just finished, for its item recap: the counted one may be an older attempt. */
    recapSummary?: AttemptFeedbackSummary;
    /** Authoritative item snapshot, present when Motor serves the economic breakdown. */
    economicItems?: readonly EconomicItemSummary[];
  } | null>(null);
  protected readonly feedbackItems = computed<AttemptItemRecapItem[]>(() => {
    const fb = this.feedback();
    if (fb?.status !== 'ready') return [];
    if (fb.economicItems) {
      return fb.economicItems.map(item => ({
        id: item.itemInstanceId,
        effect: item.itemEffect ?? '',
        kind: ITEM_RECAP_KINDS[item.itemEffect ?? ''] ?? 'chest',
        used: item.netChargesSpent > 0,
        pending: false,
        remainingUses: item.remainingUsesAfter,
        maxCharges: item.maxCharges,
        bonusXp: null,
        name: item.itemName,
      }));
    }
    return itemRecapItems(
      fb.recapSummary,
      this.myItems.hasValue() ? (this.myItems.value()?.items ?? []) : null,
    );
  });
  protected readonly countedAttempts = signal(new Map<string, NodeCountedAttempt>());
  private readonly countedAttemptReads = new Set<string>();
  private countedAttemptPollBusy = false;
  private readonly countedAttemptPrefetch = effect(() => {
    const tower = this.nearTower();
    if (tower) this.prefetchCountedAttempt(tower);
  });
  private readonly unitChallengeAttemptsPrefetch = effect(() => {
    if (!this.isStudentSession()) return;
    const entries = this.unitEntries();
    const courseId = this.aid();
    if (!courseId) return;
    for (const entry of entries) {
      if (
        (entry.type === 'practical-challenge' ||
          entry.type === 'theoretical-challenge' ||
          entry.type === 'boss') &&
        entry.status !== 'locked'
      ) {
        const activity = this.activityOf(entry.id);
        if (
          activity?.challengeId &&
          !this.countedAttempts().has(entry.id) &&
          !this.countedAttemptReads.has(entry.id)
        ) {
          this.countedAttemptReads.add(entry.id);
          firstValueFrom(
            this.nodeFeedback.countedAttempt(courseId, entry.id, activity.challengeId, {
              quiet: true,
            }),
          )
            .then(async attempt => {
              const safe = await this.countedForDisplay(attempt);
              if (!this.worldPageDestroyed)
                this.countedAttempts.update(current => new Map(current).set(entry.id, safe));
            })
            .catch(() => this.countedAttemptReads.delete(entry.id));
        }
      }
    }
  });
  readonly atCastle = signal(false);
  // Readings the backend confirmed while this island is open, kept until the progress read brings
  // them back: markContentRead only reloads the progress, so this shows the chest read at once.
  // Nothing is kept in the browser: a mark left by an older version, or by a POST that failed, is
  // not a reading. The backend's completed nodes (RoadmapStore.completedNodeIds) are merged in
  // below: a content read or a challenge the Motor approved on another device also shows up here.
  private readonly localVisited = signal<string[]>([]);
  // Chest and tower ids of this island's layout, so a completed node is counted only where it is.
  private readonly layoutIds = signal({ chests: new Set<string>(), towers: new Set<string>() });
  private readonly activitiesByNodeId = computed(
    () =>
      new Map(
        activitiesOf(this.store.roadmap()?.sections ?? []).map(activity => [activity.id, activity]),
      ),
  );
  readonly visitedIds = computed(() =>
    this.mergeWithCompleted(this.localVisited(), this.layoutIds().chests),
  );
  /** Towers the backend has as completed: only the Motor's result passes a challenge. */
  readonly passedIds = computed(() =>
    [...this.store.completedNodeIds()].filter(id => this.layoutIds().towers.has(id)),
  );
  /** Class of the character created in the avatar editor (informative badge, no selector). */
  readonly avatarName = signal('');
  /** Camera view: free (orbital), third (behind) or first (eyes). */
  readonly view = signal<View>(this.theme.cameraView());

  /** Settings that are set once and need no room in the bar: camera, effects, the character. */
  protected readonly settingsOpen = signal(false);
  // The node-model Roadmap has no id: retain the store's selected roadmap for ranking reads.
  protected readonly menuRoadmapId = computed(() => this.store.roadmapId() ?? '');
  protected readonly menuXpTotal = computed(() => this.store.progress()?.xpTotal ?? null);
  protected readonly menuLevel = this.store.level;

  protected refreshMenuAvatar(): void {
    void this.world3d.refreshAvatar();
  }

  /**
   * Overlays and the emote wheel hold the character still. The unit's node list does not: it is a
   * side panel, and the student keeps walking and turning the camera while it stays open.
   */
  private readonly emoteWheelOpen = signal(false);
  private readonly controlsLocked = computed(
    () =>
      this.settingsOpen() ||
      this.nodeMenuDetail() !== null ||
      this.emoteWheelOpen() ||
      this.chestCourseId() !== null,
  );

  /** Where the wheel of emotes floats: above the character's head. */
  protected readonly headPoint = (): { x: number; y: number } | null =>
    this.world3d.headScreenPoint?.() ?? null;

  protected holdEmoteWheel(open: boolean): void {
    this.emoteWheelOpen.set(open);
    // At once, not on the next effect run: the emote is played right after the wheel closes.
    this.world3d.setControlsBlocked(this.controlsLocked());
  }

  protected playEmote(clip: AnimationClip): void {
    this.world3d.playEmote(clip);
  }

  protected openSettings(): void {
    this.settingsOpen.set(true);
  }

  protected changeEffects(on: boolean): void {
    this.theme.setEffects(on);
    this.world3d.setEffectsEnabled(on);
  }

  /** The controls line shows for a few seconds on arrival, then only behind the HUD's "?". */
  protected readonly hintVisible = signal(true);
  private readonly hintTimer = setTimeout(() => this.hintVisible.set(false), HINT_MS);
  private readonly clearHintTimer = inject(DestroyRef).onDestroy(() =>
    clearTimeout(this.hintTimer),
  );

  /** Movement help according to the view (in 3rd person A/D turn, they do not strafe). */
  readonly hint = computed(() => {
    this.i18n.lang();
    return this.i18n.t(this.view() === 'third' ? 'hexWorld.hintThird' : 'hexWorld.hintOther');
  });
  readonly currentBiome = signal<Biome>('meadow');
  // From `layoutIds` (a signal), not `layout` (a plain field): the HUD reads this before the
  // island loads, and a computed over the field would stay at 0 for good.
  readonly total = computed(() => this.layoutIds().chests.size);
  readonly currentLayout = signal<WorldLayout | null>(null);
  protected readonly readMinimap = ():
    import('../../domain/world-minimap').WorldMinimapSnapshot | null =>
    this.world3d.minimapSnapshot?.() ?? null;
  emoji = (t: AttachmentMarker['type']): string => ATTACHMENT_EMOJI[t];
  /** The reading text is the node's own description; a node with none shows only its material. */
  textReading = (m: AttachmentMarker): string => m.description?.trim() ?? '';

  private layout: WorldLayout | null = null;
  private prevUnlocked = -1;
  private celebrated = false;
  private syncSub?: Subscription;

  /**
   * New nodes created while the student is in another tab (e.g. an attempt) must show up without a
   * full reload: when the tab becomes visible again, re-read the roadmap, the unit's content and the
   * reading progress. The 3D world's layout is built once in `initWorld`, so this refreshes the data
   * and the node list, not the towers.
   */
  private readonly onVisibility = (): void => {
    if (document.visibilityState !== 'visible') {
      this.celebrations.suspend();
      return;
    }
    // Back on screen: play what unlocked meanwhile before re-reading, so the celebration is not
    // swallowed by the reload that follows.
    this.celebrations.resume();
    if (!this.aid()) return;
    this.store.reload();
    this.unitContent.reload();
  };

  constructor() {
    // Coming back from an attempt refreshes the progress (see `prepareWorld`): if the last life is
    // gone, the student learns it here, where both ways out are one click away.
    effect(() => {
      const lives = this.store.progress()?.currentLives;
      const courseId = this.aid();
      if (!this.isStudentSession() || lives === undefined) return;
      const notice = untracked(() => this.livesNotice.observe(courseId, lives));
      if (notice) untracked(() => this.outOfLives.set(notice));
    });
    // A life held by an open attempt is not playable: the screen names the attempt holding it,
    // reading the reservation from the progress, which may arrive after the world opens.
    effect(() => {
      const courseId = this.aid();
      const progress = this.store.progress();
      if (!courseId || !progress) return;
      void this.reservedLives.load(courseId, progress.reservedLives ?? 0, freeLivesOf(progress));
    });
    effect(() => this.world3d.setControlsBlocked(this.controlsLocked()));
    // The reading asked from the list opens when the character reaches that chest, under the same
    // rule as the chest card's «Leer»: only once the backend detail says the node is unlocked.
    effect(() => {
      const wanted = this.pendingRead();
      const marker = this.near();
      if (!wanted || marker?.attachmentId !== wanted) return;
      if (this.reading() || this.talk()) {
        this.pendingRead.set(null);
        return;
      }
      // The detail loads as the chest card shows; until then it is not known if it can be read.
      if (this.nodeDetail.isLoading()) return;
      this.pendingRead.set(null);
      // Locked, outside its dates or failed: the chest card on screen says why, and nothing opens.
      if (this.unlockedNodeDetail()?.id !== wanted) return;
      this.startReading(marker);
    });
    effect(() => {
      const target = this.interactionTarget();
      const hidden =
        this.loading() ||
        this.controlsLocked() ||
        this.talk() !== null ||
        this.reading() !== null ||
        this.challenge() !== null ||
        this.feedback() !== null ||
        this.inShop() ||
        this.celebrationBanner() !== null;
      this.world3d.setInteractionTarget?.(hidden ? null : target);
    });
    effect(() => this.syncRewardChestAvailability());
    effect(() => {
      const { start, end } = this.unitBoundaries();
      const { first, last } = this.routeEnds();
      this.world3d.setBoundarySigns?.({
        ...(start ? { start: { label: start.name, anchorId: first } } : {}),
        ...(end ? { end: { label: end.name, anchorId: last } } : {}),
      });
    });
    pollEvery(() => void this.refreshPendingCountedAttempts(), {
      intervalMs: 15_000,
      isBusy: () => this.countedAttemptPollBusy,
    });
    effect(() => {
      const courseId = this.isStudentSession() ? this.aid() : '';
      untracked(() => this.chestStatusState.select(courseId || null));
      if (!courseId) {
        return;
      }
      void this.refreshChestStatus(courseId);
    });
    effect(() => {
      const active = this.chestCourseId();
      if (active && active !== this.aid()) {
        this.closeRewardChest();
      }
    });
    document.addEventListener('visibilitychange', this.onVisibility);
    if (document.visibilityState !== 'visible') this.celebrations.suspend();
    // A renewal ends when the reload brings a new detail of the SAME node (or fails); `reload()`
    // only schedules the request, so a still-resolved status with the old detail is not the end.
    // If the student moves to another node first, the renewal is dropped without opening anything.
    effect(() => {
      const base = this.renewalBase();
      if (!base) return;
      if (this.detailNodeId() !== base.nodeId) {
        untracked(() => this.renewalBase.set(null));
        return;
      }
      const status = this.nodeDetail.status();
      const done =
        status === 'error' || (status === 'resolved' && this.nodeDetail.value() !== base.detail);
      if (done) untracked(() => this.finishMaterialRenewal());
    });
    effect(() => {
      const currentEnv = this.theme.environment();
      this.world3d.applyTheme(currentEnv);
    });
    effect(() => {
      this.world3d.setEffectsEnabled(this.theme.effects());
    });
    // The portals to the unit's zones lock, open and shine complete with the progress (HU-58)
    effect(() => {
      const states = this.portalStates();
      if (this.loading()) return;
      untracked(() => this.world3d.setPortalStates?.(states));
    });
    // The result of each node shows on it: a dashed line, a flag and a symbol that tell passed from failed
    // (towers), tell an attempt waiting for its correction apart, and read from unread (content),
    // without walking up to it. Untouched nodes have no mark.
    effect(() => {
      const states = new Map<string, TowerMarkState>();
      for (const id of this.visitedIds()) states.set(id, 'passed');
      for (const id of this.towerIds()) {
        const state = this.towerDisplayState(id);
        if (state === 'passed' || state === 'failed' || state === 'pending') states.set(id, state);
      }
      if (this.loading()) return;
      untracked(() => this.world3d.setNodeStates?.(states));
    });
    // The icon over each content node says what it holds, once Courses has told which content it is.
    effect(() => {
      const kinds = this.contentKinds();
      if (this.loading()) return;
      untracked(() => this.world3d.setContentKinds?.(kinds));
    });
    effect(() => {
      const hovered = this.hoveredNode();
      const objective = this.nextObjective();
      this.world3d.setGuideNode?.(
        hovered ?? objective?.nodeId ?? null,
        hovered ? 'ready' : (objective?.status ?? 'ready'),
      );
    });
    // T-05.4: a link of the node list (`?node=<id>`) walks the character to that node once the
    // world is loaded (chest, tower or, on the moon, the character); on arrival the proximity check
    // opens its panel. When it cannot go there, a message says why.
    effect(() => {
      const node = this.node();
      // The route's node query parameter is also restored on F5. Wait until its current unlock
      // state is known before asking the 3D world to walk there; otherwise the initial, incomplete
      // progress snapshot can report a false fog block for content the student already read.
      const progressIsReady =
        this.store.roadmapStatus() === 'ready' && this.store.progress() !== null;
      if (this.loading() || (node && !progressIsReady)) return;
      untracked(() => {
        this.world3d.setSelectedNode(node ?? null);
        if (node) this.goToNode(node);
      });
    });
    // The backend progress arrives after the world is drawn (and changes after each read): open
    // the fog segments and towers it unlocks without reloading the island.
    effect(() => {
      this.visitedIds();
      this.passedIds();
      if (this.loading()) return;
      this.world3d.refreshVisibility();
      this.checkNewClearSegment();
    });

    // Unlock celebration of a node: only a node of the open unit that was locked once this world
    // was drawn and opened later, in this same roadmap and commission. A node unlocked while the
    // page loads is part of the baseline; another unit or another group never animates.
    effect(() => {
      const entries = this.unitEntries();
      const progress = this.store.progress();
      const groupId = this.store.selectedGroupId();
      const roadmapId = this.store.roadmapId() ?? this.store.courseCohortId();
      const unitId = this.activeUnitId();
      const unitName = this.title();
      const layout = this.currentLayout();
      // The ring and the camera trip need the drawn world; the baseline starts with it.
      if (!layout || !this.worldReady() || !progress || !unitId || !roadmapId) return;
      // Only a settled roadmap: while it reloads the nodes (and their lock state) are not final.
      if (this.store.roadmapStatus() !== 'ready') return;
      // Some content is never backend-locked at all: the fog is the only thing hiding it until the
      // student reaches its stretch (worldUnlock/isOpenNode), so the fog has to count as locked too
      // or that content would never celebrate.
      const states = entries.map(entry => ({
        id: entry.id,
        locked: entry.status === 'locked' || !this.isOpenNode(entry.id),
      }));
      untracked(() => {
        this.celebrations.update({ roadmapId, groupId, unitId }, states, id => {
          const entry = entries.find(candidate => candidate.id === id);
          const name = this.activityOf(id)?.name ?? entry?.title ?? '';
          return name ? { id, kind: 'node' as const, name, unitName: unitName || null } : null;
        });
      });
    });

    // A route param or `?biome=` preview change (component input binding) rebuilds the world, so
    // the island follows the new section/biome and the avatar keeps updating after the rebuild.
    effect(() => {
      const key = this.worldKey();
      if (!this.worldReady() || key === this.appliedWorldKey) return;
      untracked(() => this.rebuildWorld());
    });

    // Un nodo nuevo (la recuperación publicada) o uno que cambia de tipo reconstruye el mundo.
    // La estructura se compara aparte del progreso: vidas o monedas no reconstruyen el 3D.
    effect(() => {
      const key = this.structureKey();
      if (!this.worldReady() || key === this.appliedStructureKey) return;
      this.appliedStructureKey = key;
      untracked(() => this.rebuildWorld());
    });

    // Listen to real-time events (removal or edition of the section)
    this.syncSub = this.syncChannel.events$.subscribe(msg => {
      if (msg.type === 'unit_deleted') {
        if (msg.courseId === this.aid() && msg.unitId === this.activeUnitId()) {
          this.handleDeletedSection();
        }
      } else if (msg.type === 'course_updated') {
        if (msg.courseId === this.aid()) {
          this.handleCourseUpdated();
        }
      }
    });
  }

  ngAfterViewInit(): void {
    void this.initWorld();
  }

  /** Tears the current world down and builds it again from the route inputs (param/biome change). */
  private rebuildWorld(): void {
    if (this.worldReady()) this.pendingView = this.view();
    this.closeRewardChest();
    this.nearRewardChest.set(false);
    // The ring and the camera trip belong to the world that is going away.
    this.cancelCelebrations();
    this.world3d.destroy();
    this.replaceCanvas();
    // Going through a portal rebuilds the world: the portal just crossed is not near anymore
    this.nearPortal.set(null);
    this.worldReady.set(false);
    this.loading.set(true);
    this.error.set('');
    void this.initWorld();
  }

  /** Canvas the world is drawn on. */
  private worldCanvas(): HTMLCanvasElement {
    return this.freshCanvas ?? this.cv().nativeElement;
  }

  /**
   * Swaps the canvas for a fresh copy: the teardown forces the loss of its WebGL context, and a
   * canvas only hands that lost context back, so the next renderer could not start on it.
   */
  private replaceCanvas(): void {
    const current = this.worldCanvas();
    const fresh = current.cloneNode(false) as HTMLCanvasElement;
    current.replaceWith(fresh);
    this.freshCanvas = fresh;
  }

  /** Estructura de las secciones y nodos que el mundo dibuja; un cambio obliga a reconstruirlo. */
  private readonly structureKey = computed(() =>
    withSubsections(this.store.sections())
      .map(
        section =>
          `${section.id}:${section.activities
            .filter(isEditableActivity)
            .map(activity => `${activity.id}:${activity.type}:${activity.livesPolicy ?? ''}`)
            .join(',')}`,
      )
      .join('|'),
  );
  /** Última estructura con la que se construyó el mundo. */
  private appliedStructureKey = '';
  /** Modo de cámara que se restaura después de una reconstrucción. */
  private pendingView: View | null = null;

  /** Route id/section/biome/roadmap the world is drawn from, with the snapshot as fallback. */
  private worldKey(): string {
    const id = this.id() ?? this.route.snapshot.paramMap.get('id') ?? '';
    const sectionId = this.sectionId() ?? this.route.snapshot.paramMap.get('sectionId') ?? '';
    const biome = this.biome() ?? this.route.snapshot.queryParamMap.get('biome') ?? '';
    const roadmap = this.roadmap() ?? this.route.snapshot.queryParamMap.get('roadmap') ?? '';
    return `${id}|${sectionId}|${biome}|${roadmap}`;
  }

  private async initWorld(): Promise<void> {
    const generation = ++this.worldInitializationGeneration;
    const isCurrent = (): boolean =>
      !this.worldPageDestroyed && generation === this.worldInitializationGeneration;
    this.worldReady.set(false);
    this.lookupFailed.set(false);
    this.missing.set(false);
    this.missingCourseId.set('');
    const inputId = this.id() ?? this.route.snapshot.paramMap.get('id') ?? '';
    const inputSectionId = this.sectionId() ?? this.route.snapshot.paramMap.get('sectionId') ?? '';
    const inputBiome = this.biome() ?? this.route.snapshot.queryParamMap.get('biome') ?? '';
    const inputRoadmap = this.roadmap() ?? this.route.snapshot.queryParamMap.get('roadmap') ?? null;
    this.appliedWorldKey = this.worldKey();
    let id = inputId;
    let sectionId = inputSectionId;
    if (!sectionId && id) {
      sectionId = id;
      id = '';
    }
    const found = await this.findSection(id, sectionId);
    if (!isCurrent()) return;
    // Leaving for the group picker is not a missing unit: no "unit not found" flash meanwhile.
    if (found === 'group-picker') {
      this.stageMusic.stop();
      return;
    }
    if (found === 'lookup-failed') {
      this.stageMusic.stop();
      this.lookupFailed.set(true);
      return;
    }
    if (!found) {
      this.stageMusic.stop();
      this.missingCourseId.set(id);
      this.missing.set(true);
      return;
    }
    id = found.courseCohortId;
    // The section's biome comes from the backend (chosen in the editor). `?biome=space` only
    // previews another world without editing the section (demos, trying a new biome).
    const forcedBiome = inputBiome || null;
    const u = isWorldBiome(forcedBiome) ? { ...found.section, biome: forcedBiome } : found.section;
    this.aid.set(id);
    if (inputRoadmap) {
      // `found.roadmap` is the course's primary roadmap: another one is read by its own id.
      this.store.open(id, inputRoadmap);
    } else {
      this.store.openWithRoadmap(id, found.roadmap);
    }
    // Coming back from a challenge attempt in this same tab reuses the store, which keeps its
    // progress unless asked again; refresh it so the completed node's fog and towers update.
    this.store.refreshProgress();

    this.activeUnitId.set(u.id);
    // The signs are rebuilt with the new island: none is near until the engine says so.
    this.nearBoundary.set(null);
    this.routeEnds.set(routeEndsOf(u));
    // A zone says which unit it belongs to: «Unidad 2 › Bosque de práctica» (HU-58)
    this.title.set(u.parentTitle ? `${u.parentTitle} › ${u.title}` : u.title);
    this.layout = genOrganicSectionWorld(u, id);
    this.currentLayout.set(this.layout);
    this.currentBiome.set(this.layout.biome ?? 'meadow');
    this.layoutIds.set({
      chests: new Set(this.layout.attachments.map(a => a.attachmentId)),
      towers: new Set(this.layout.modules.map(m => m.moduleId)),
    });
    this.localVisited.set([]);

    // Character created in the avatar editor (modular config); without config, legacy Knight.
    // The avatar is global: load the student's one before building, whatever the course.
    let avatarSpec: Avatar | AvatarBuild = 'Knight';
    await this.avatarModular.load();
    if (!isCurrent()) return;
    const saved = this.avatarModular.read();
    if (saved) {
      this.avatarName.set(saved.characterClass);
      try {
        avatarSpec = await this.avatarModular.buildAvatar(saved);
      } catch {
        avatarSpec = 'Knight';
      }
    }
    void completeWorldInitialization(
      this.world3d.init(
        this.worldCanvas(),
        this.layout,
        avatarSpec,
        {
          onProgress: p => this.pct.set(p),
          onNearAttachment: attachment => this.near.set(attachment),
          onNearTower: tower => {
            this.nearTower.set(tower);
          },
          onNearMarket: market => this.nearMarket.set(market),
          onNearRewardChest: near => this.nearRewardChest.set(near),
          onNearPortal: portal => this.nearPortal.set(portal),
          onAtCastle: atCastle => {
            this.atCastle.set(atCastle);
            if (atCastle) this.maybeCelebrate();
          },
          onNearBoundary: boundary => this.nearBoundary.set(boundary),
          onNearNpc: near => {
            this.nearNpc.set(near);
            if (near?.role === 'keeper') {
              const tower = this.layout?.modules.find(module => module.moduleId === near.moduleId);
              if (tower) this.prefetchCountedAttempt(tower);
            }
          },
          isOpenNode: nodeId => this.isOpenNode(nodeId),
        },
        this.theme.environment(),
      ),
      () => {
        this.world3d.setEffectsEnabled(this.theme.effects());
        this.syncRewardChestAvailability();
        this.setView(this.pendingView ?? this.theme.cameraView());
        this.pendingView = null;
        this.appliedStructureKey = this.structureKey();
        const savedPos = consumeReturnPosition(id, u.id);
        if (savedPos) {
          this.world3d.placeCharacter?.(savedPos.x, savedPos.z, savedPos.rotY, savedPos.camYaw);
        }
        this.loading.set(false);
        this.worldReady.set(true);
        if (isCurrent()) {
          this.stageMusic.select(this.currentBiome());
          void this.loadCourseProfessors(id);
        }
        if (savedPos?.challengeNodeId) {
          const tower = this.layout?.modules.find(
            module => module.moduleId === savedPos.challengeNodeId,
          );
          if (tower) void this.recapReturn(tower, savedPos.challengeAttemptId);
        }
      },
      (e: unknown) => {
        if (!isCurrent()) return;
        this.stageMusic.stop();
        this.logger.error('Failed to load the 3D world', e);
        this.error.set(this.i18n.t('hexWorld.loadFailedHint'));
        this.loading.set(false);
      },
      isCurrent,
    );
  }

  /**
   * Retries a failed world build in place: the same teardown and rebuild a route change does, so
   * the page keeps its session and route. Reloading the document is only the fallback when the
   * teardown itself throws, since the renderer is then in a state we cannot trust.
   */
  retryWorld(): void {
    try {
      this.rebuildWorld();
    } catch (e: unknown) {
      this.logger.error('Failed to rebuild the 3D world, reloading the page', e);
      window.location.reload();
    }
  }

  /** Switches to a specific camera view and saves preference. */
  setCameraView(nextView: View): void {
    this.setView(nextView);
  }

  /** Toggles first/third person camera (also with the V key). */
  protected toggleView(): void {
    const next = this.world3d.toggleView ? this.world3d.toggleView() : 'free';
    this.view.set(next);
    this.theme.setCameraView(next);
  }

  /** Sets a specific camera view: 1 = first, 2 = third, 3 = free. */
  protected setView(view: View): void {
    const active = this.world3d.setView ? this.world3d.setView(view) : view;
    this.view.set(active);
    this.theme.setCameraView(active);
  }

  /** Toggles visual effects (weather, volcanoes, fauna) and updates the 3D engine. */
  protected toggleEffects(): void {
    const next = this.theme.toggleEffects();
    this.world3d.setEffectsEnabled(next);
    this.showToast(this.i18n.t(next ? 'hexWorld.toast.effectsOn' : 'hexWorld.toast.effectsOff'));
  }

  @HostListener('document:keydown', ['$event'])
  protected onKeyDown(e: KeyboardEvent): void {
    if (this.chestCourseId()) {
      if (e.key === 'Escape') {
        e.preventDefault();
        this.closeRewardChest();
      }
      return;
    }
    if (this.nodeMenuDetail()) {
      if (e.key === 'Escape') {
        e.preventDefault();
        this.closeNodeMenuDetail();
      }
      return;
    }
    // The node list stays open beside a talk: Escape ends the talk first (focus is in its box), and
    // inside the list the popover takes Escape itself.
    if (this.contentsOpen() && e.key === 'Escape' && !this.dialogue()) {
      e.preventDefault();
      this.closeContents();
      return;
    }
    if (this.settingsOpen()) {
      if (e.key === 'Escape') {
        e.preventDefault();
        this.settingsOpen.set(false);
      }
      return;
    }
    if (e.defaultPrevented) return;
    const target = e.target as HTMLElement | null;
    const tag = target?.tagName;
    if (tag === 'INPUT' || tag === 'SELECT' || tag === 'TEXTAREA' || target?.isContentEditable)
      return;
    // Enter on a link or a button belongs to that control (a node of the unit list), not to the market.
    const onControl = tag === 'A' || tag === 'BUTTON';
    if (
      !onControl &&
      !e.repeat &&
      !e.altKey &&
      !e.ctrlKey &&
      !e.metaKey &&
      (e.key.toLowerCase() === 'e' || e.key === 'Enter') &&
      this.interactionTarget()?.kind === 'chest' &&
      this.chestOpenable() &&
      !this.inShop() &&
      !this.reading() &&
      !this.challenge() &&
      !this.talk() &&
      !this.chestCourseId()
    ) {
      e.preventDefault();
      this.openRewardChest();
      return;
    }
    // The unlock sign sits above every panel: Escape drops it (and the rest of the queue) first.
    if (e.key === 'Escape' && this.cancelCelebrations()) {
      e.preventDefault();
      return;
    }
    // While talking the dialogue box owns the keyboard: only Esc (leave) is handled here.
    if (this.talk()) {
      if (e.key === 'Escape') this.closeTalk();
      return;
    }
    // Escape closes the topmost layer first: talk, then the shop interior (it covers every other
    // layer and the HUD), then challenge and reading. Guarded by state (not `return`
    // unconditionally) so a closed layer falls through to the next one instead of swallowing
    // the key.
    if (e.key === 'Escape' && this.inShop()) {
      e.preventDefault();
      this.closeShop();
      return;
    }
    if (e.key === 'Escape' && this.challenge()) {
      this.challenge.set(null);
      e.preventDefault();
      return;
    }
    // Esc leaves the reading without finishing it; the material viewer, if open, closes first.
    // Enter does the same when the focus is not on one of its controls (Finalizar, Releer).
    if (this.reading() && (e.key === 'Escape' || (e.key === 'Enter' && !onControl))) {
      const inDialog = !!(e.target as HTMLElement | null)?.closest('[role="dialog"]');
      // The open viewer is the drawer panel (`role="dialog"`) inside the material access.
      if (!inDialog && !document.querySelector('app-material-access [role="dialog"]')) {
        e.preventDefault();
        this.closeReading();
      }
      return;
    }
    if (e.key === 'Escape' && !this.reading() && !document.querySelector('[aria-modal="true"]')) {
      e.preventDefault();
      this.openSettings();
      return;
    }
    // Enter at a zone's portal goes through it to the zone's small island (HU-58)
    const portal = this.nearPortal();
    if (
      e.key === 'Enter' &&
      !onControl &&
      portal &&
      this.interactionTarget()?.kind === 'portal' &&
      !this.inShop() &&
      !this.reading() &&
      !this.challenge()
    ) {
      e.preventDefault();
      this.enterPortal(portal);
      return;
    }
    // Enter with the market ahead opens the shop interior, whatever HUD panel sits behind it
    // (the contents panel stays open by default); the shop overlays it.
    if (
      e.key === 'Enter' &&
      !onControl &&
      !this.inShop() &&
      this.interactionTarget()?.kind === 'market' &&
      !this.reading() &&
      !this.challenge()
    ) {
      e.preventDefault();
      this.enterShop();
      return;
    }
    // Same for the challenge panel: Esc leaves it, and so does Enter unless a control inside it
    // has the focus (an answer option must keep its own Enter).
    if (this.challenge() && (e.key === 'Escape' || (e.key === 'Enter' && !onControl))) {
      e.preventDefault();
      this.challenge.set(null);
      return;
    }
    if (
      (e.key === 'e' || e.key === 'E') &&
      !onControl &&
      !e.repeat &&
      !(e.ctrlKey || e.metaKey || e.altKey) &&
      this.interactionTarget()?.kind === 'npc' &&
      !this.inShop() &&
      !this.reading() &&
      !this.challenge()
    ) {
      e.preventDefault();
      this.openTalk();
    } else if (
      (e.key === 'v' || e.key === 'V') &&
      !this.inShop() &&
      !(e.ctrlKey || e.metaKey || e.altKey)
    ) {
      this.toggleView();
    } else {
      const hasModifier = e.ctrlKey || e.metaKey || e.altKey || e.shiftKey;
      const camView = CAMERA_KEYS[e.code];
      if (camView && !this.inShop() && !this.reading() && !this.challenge() && !hasModifier) {
        this.setCameraView(camView);
      } else if ((e.key === 'x' || e.key === 'X') && !this.inShop()) {
        this.toggleEffects();
      } else if (
        (e.key === 'e' || e.key === 'E') &&
        !this.inShop() &&
        this.interactionTarget()?.kind === 'market' &&
        !this.reading() &&
        !this.challenge()
      ) {
        e.preventDefault();
        this.enterShop();
      }
    }
    // Last, so Enter keeps its world actions (Market) and only leaves the unit's node list when
    // nothing else took the key. A control inside the list keeps its own Enter (HU-14, T-14.3).
    if (
      !e.defaultPrevented &&
      (e.key === 'Escape' || (e.key === 'Enter' && !onControl)) &&
      this.contentsOpen()
    ) {
      e.preventDefault();
      this.closeContents();
    }
  }

  /** Closes the unit's node list, returning the focus to its toggle only if the list had it. */
  protected closeContents(): void {
    const hadFocus = this.contentsPanel()?.nativeElement.contains(document.activeElement) ?? false;
    this.contentsOpen.set(false);
    if (hadFocus) this.focusContentsToggle();
  }

  /**
   * The toggle is a `generic-button`, so the element that can actually take the focus is the
   * native button it wraps. The world keeps the focus in every other case.
   */
  private focusContentsToggle(): void {
    const host = this.contentsToggle()?.nativeElement as HTMLElement | undefined;
    if (!host) return;
    if (host.tagName === 'BUTTON') host.focus();
    else host.querySelector('button')?.focus();
  }

  towerIds(): string[] {
    return (this.layout?.modules ?? [])
      .filter(m => !m.moduleId.startsWith('__'))
      .map(m => m.moduleId);
  }

  towerPassed(moduleId: string): boolean {
    return this.passedIds().includes(moduleId);
  }

  /** One display-only interpretation shared by the tower panel and its keeper dialogue. */
  towerDisplayState(moduleId: string): 'passed' | 'pending' | 'failed' | 'normal' {
    if (this.towerPassed(moduleId)) return 'passed';
    const attempt = this.countedAttempts().get(moduleId);
    if (attempt && this.isPendingCountedAttempt(attempt)) return 'pending';
    if (attempt?.state === 'COUNTED' && attempt.verdict === 'PASSED') return 'passed';
    if (attempt?.state === 'COUNTED' && attempt.verdict === 'FAILED') return 'failed';
    return 'normal';
  }

  /** Known backend states mapped to translation keys, with safe copy for future values. */
  feedbackStateKey(state: string): string {
    if (state === 'RESULTS_HIDDEN') {
      return 'hexWorld.feedback.state.WITHHELD_BY_POLICY';
    }
    const knownStates = [
      'AVAILABLE',
      'IN_PROGRESS',
      'PENDING_CORRECTION',
      'NO_RESULT',
      'NO_ATTEMPTS',
      'NO_HISTORICAL_REFERENCE',
      'NOT_PRACTICAL',
      'WITHHELD_BY_POLICY',
      'NOT_CORRECTED',
      'TEMPORARILY_UNAVAILABLE',
    ];
    return knownStates.includes(state)
      ? `hexWorld.feedback.state.${state}`
      : 'hexWorld.feedback.state.NO_HISTORICAL_REFERENCE';
  }

  feedbackVerdictKey(verdict: string | null | undefined): string {
    return verdict === 'PASSED' || verdict === 'FAILED'
      ? `hexWorld.feedback.verdict.${verdict}`
      : 'hexWorld.feedback.state.NO_HISTORICAL_REFERENCE';
  }

  findingTrackKey(item: {
    code: string | null;
    file: string | null;
    line: number | null;
    message: string;
  }): string {
    return `${item.code ?? ''}:${item.file ?? ''}:${item.line ?? ''}:${item.message}`;
  }

  isVisited(attachmentId: string): boolean {
    return this.visitedIds().includes(attachmentId);
  }

  /** Whether a chest is a content node of the open course (the only kind with a node detail). */
  protected isContentNode(nodeId: string): boolean {
    return this.activityOf(nodeId)?.type === 'theory';
  }

  /** Real Activity (type, challengeId) behind a tower's moduleId — towers keep the node id (see worldSectionOf). */
  activityOf(nodeId: string): Activity | undefined {
    return this.activitiesByNodeId().get(nodeId);
  }

  /** Icon the teacher chose for the tower's node, or its type's default (HU-43, T-43.4, CA4). */
  towerIcon(moduleId: string): RoadmapIconKey {
    const activity = this.activityOf(moduleId);
    // The recovery node always wears the heart: the policy decides it, not the stored icon.
    if (activity?.livesPolicy === 'RECOVERY') return 'recovery-heart';
    return activity?.iconKey ?? defaultIconKeyOf(activity?.type ?? 'theoretical-challenge');
  }

  /**
   * Challenge a teacher can open straight from the tower, without the detail panel in between.
   * @returns the node behind the tower when the roadmap knows its challenge and the session may
   *          preview it; `undefined` keeps the read-only detail panel as the way in
   */
  protected previewableChallengeOf(moduleId: string): Activity | undefined {
    if (!this.canPreviewChallenges()) return undefined;
    const activity = this.activityOf(moduleId);
    return activity?.challengeId ? activity : undefined;
  }

  allComplete(): boolean {
    const section = this.store.sectionById(this.activeUnitId());
    if (!section) return false;
    const read = new Set([...this.visitedIds(), ...this.store.completedNodeIds()]);
    const passed = new Set(this.passedIds());
    const done = new Set([...this.localVisited(), ...this.store.completedNodeIds()]);
    const zonesDone = zonesComplete(section, done);
    return (
      section.activities
        .filter(activity => activity.isMandatory)
        .every(activity =>
          activity.type === 'theory' ? read.has(activity.id) : passed.has(activity.id),
        ) && zonesDone
    );
  }

  /**
   * Next target for the character's navigation ring (arrow).
   * Respects the prerequisite graph and fog frontier (`worldUnlock().open`) so it never points
   * to a stretch still hidden under the fog.
   * An unread required annex is a reachable objective, as is an unlocked challenge tower.
   */
  readonly nextObjective = computed((): { nodeId: string; status: 'blocked' | 'ready' } | null => {
    // Read the layout signal first: `towerIds()`/`allComplete()` use the plain `layout` field, and
    // bailing out before touching a signal would freeze this computed at null for good.
    const layout = this.currentLayout();
    if (!layout) return null;
    const open = this.worldUnlock().open;
    const visited = new Set(this.visitedIds());
    const passed = new Set(this.passedIds());
    const attachments = layout.attachments ?? [];

    for (const towerId of this.towerIds()) {
      if (!open.has(towerId)) continue;
      const unreadMandatory = attachments.find(
        a =>
          a.moduleId === towerId &&
          !visited.has(a.attachmentId) &&
          this.isOpenNode(a.attachmentId) &&
          (this.activityOf(a.attachmentId)?.isMandatory === true ||
            this.towerIds().some(
              id =>
                !open.has(id) &&
                prerequisitesOf(this.store.connections(), id).includes(a.attachmentId),
            )),
      );
      if (unreadMandatory) return { nodeId: unreadMandatory.attachmentId, status: 'ready' };
      if (!passed.has(towerId) && this.activityOf(towerId)?.isMandatory !== false) {
        return { nodeId: towerId, status: 'ready' };
      }
    }

    const unreadMandatory = attachments.find(
      a =>
        this.isOpenNode(a.attachmentId) &&
        !visited.has(a.attachmentId) &&
        (this.activityOf(a.attachmentId)?.isMandatory === true ||
          this.towerIds().some(
            id =>
              !open.has(id) &&
              prerequisitesOf(this.store.connections(), id).includes(a.attachmentId),
          )),
    );
    return unreadMandatory ? { nodeId: unreadMandatory.attachmentId, status: 'ready' } : null;
  });

  /**
   * Stretches the fog reveals, from the teacher's prerequisite graph (HU-13) and the student's real
   * progress, instead of the old "previous tower complete" array rule. `frontier` is the first
   * stretch still under the fog, which is where the world anchors the wall.
   */
  private readonly worldUnlock = computed(() => {
    const towerIds = this.towerIds();
    // A teacher/gestor preview reveals the whole world: no fog, no blocked stretches.
    if (!this.isStudentSession()) {
      return { open: new Set(towerIds), frontier: null };
    }
    const derived = worldUnlockOf({
      towerIds,
      connections: this.worldConnections(),
      completed: this.completedNodeIds(),
      ruleOf: id => this.activityOf(id)?.rule,
      xpTotal: this.store.progress()?.xpTotal ?? 0,
      modeOf: id => {
        const activity = this.activityOf(id);
        return activity ? prerequisiteModeOf(activity) : 'AND';
      },
    });
    // When the backend reported this unit's nodes the fog follows their status, without trapping
    // the student (see `worldUnlockWithProgress`); the derivation alone is the fallback.
    const rowById = new Map((this.store.progress()?.nodes ?? []).map(node => [node.nodeId, node]));
    if (!towerIds.some(id => rowById.has(id))) return derived;
    // A counted Motor attempt explains why Roadmap still enables a tower after its rule changed.
    // Never override a Roadmap lock: a Motor result may arrive before Roadmap records it.
    const previouslyAttempted = new Set(
      [...this.countedAttempts()]
        .filter(([, attempt]) => attempt.countedAttemptId)
        .map(([id]) => id),
    );
    return worldUnlockWithProgress(towerIds, rowById, derived, previouslyAttempted);
  });

  /**
   * Prerequisite graph the world reads: the roadmap's edges without the ones that touch a unit
   * boundary (HU-64), which is system bookkeeping and never a node the student completes.
   */
  private readonly worldConnections = computed(() =>
    drawableConnections(this.store.sections(), this.store.connections(), this.isStudentSession()),
  );

  /**
   * Name of the node the fogged target still waits for; undefined when there is none to name (the
   * generic "previous challenge" message is shown then). It reads the target's own rule
   * (`Roadmap.connections`), so a chest with its own prerequisite names that prerequisite and a
   * tower names whatever outside its own stretch still blocks it.
   */
  private fogBlockerTitle(nodeId: string): string | undefined {
    return this.foggedNodeInfo().get(nodeId)?.blockerName;
  }

  /** Unit of that node when it is another one, so the message says where to go. */
  private fogBlockerUnit(nodeId: string): string | undefined {
    return this.foggedNodeInfo().get(nodeId)?.blockerUnit;
  }

  /**
   * Nodes the student completed: the local visits and passes of this island plus the backend
   * progress, so a prerequisite completed in another unit also reveals the node that waits for it.
   */
  private completedNodeIds(): Set<string> {
    return new Set(this.store.completedNodeIds());
  }

  /** Number of stretches the fog already revealed (its wall hides the rest). */
  unlockedCount(): number {
    return this.worldUnlock().open.size;
  }

  /**
   * Whether a node's fog is revealed. A tower follows the graph-aware `worldUnlock` (backend status
   * included); a chest already read stays open, and an unread chest follows its own rule. The map
   * never hides a reachable node behind a blocked one. Presentation only: the backend status
   * remains the authority over what can be read or attempted.
   */
  isOpenNode(nodeId: string): boolean {
    if (nodeId === '__end') return this.allComplete();
    if (nodeId.startsWith('__')) return true;
    if (!this.isStudentSession()) return true;
    // The audience leaves the student out of this challenge: it stays locked on the map.
    if (this.isAudienceRestricted(nodeId)) return false;
    const layout = this.currentLayout() ?? this.layout;
    const chest = layout?.attachments.find(a => a.attachmentId === nodeId);
    if (!chest) return this.worldUnlock().open.has(nodeId);
    if (this.localVisited().includes(nodeId) || this.store.completedNodeIds().has(nodeId))
      return true;
    const fogNode = fogNodeOf(chest, chest.moduleId);
    if (fogNode === chest.moduleId) return this.worldUnlock().open.has(chest.moduleId);
    return prerequisiteRuleMetOf(nodeId, {
      ruleOf: id => this.activityOf(id)?.rule,
      xpTotal: this.store.progress()?.xpTotal ?? 0,
      connections: this.worldConnections(),
      completed: this.completedNodeIds(),
      modeOf: id => {
        const activity = this.activityOf(id);
        return activity ? prerequisiteModeOf(activity) : 'AND';
      },
    });
  }

  /**
   * A tap on a node of the list. A different node changes `?node=` and the effect walks there; the
   * same node again leaves the URL as it is, so here it walks again (e.g. after the student cut the
   * walk short with the keyboard) and repeats the fog message.
   */
  protected pickNode(nodeId: string): void {
    // Any other pick cancels a reading asked before and never reached; the same node keeps it.
    if (this.pendingRead() !== nodeId) this.pendingRead.set(null);
    this.closeContents();
    this.world3d.setSelectedNode(nodeId);
    this.world3d.focusNode(nodeId);
    if (nodeId === this.node() && !this.loading()) this.goToNode(nodeId);
  }

  /** Walks to the recovery node of the course: the only challenge that opens without lives. */
  protected goToRecoveryNode(): void {
    const node = this.recoveryNode();
    this.outOfLives.set(null);
    if (!node) return;
    const link = this.playLink(node.sectionId);
    void this.router.navigate([link], {
      queryParams: { ...this.noticeQuery(), node: node.nodeId },
    });
  }

  /** Back to the unit the attempt came from; the one the student is in when it is unknown. */
  protected backToRoadmapFromNotice(): void {
    const sectionId = this.outOfLives()?.sectionId ?? this.activeUnitId();
    this.outOfLives.set(null);
    void this.router.navigate([this.playLink(sectionId)], { queryParams: this.noticeQuery() });
  }

  /** 3D section in the active organization, keeping the roadmap and commission the student uses. */
  private playLink(sectionId: string): string {
    return scopeOrganizationPath(
      organizationPathPrefix(this.router.url),
      `/roadmap/play/${this.aid()}/${sectionId}`,
    );
  }

  private noticeQuery(): Record<string, string> {
    const params = this.route.snapshot.queryParamMap;
    const query: Record<string, string> = {};
    const roadmap = this.roadmap() ?? params.get('roadmap');
    const group = params.get('group');
    if (roadmap) query['roadmap'] = roadmap;
    if (group) query['group'] = group;
    return query;
  }

  /** The student closed the notice: they keep browsing the unit. */
  protected dismissOutOfLives(): void {
    this.outOfLives.set(null);
  }

  /** Close the index before opening its detail; focus returns to a surviving trigger. */
  protected showNodeMenuDetail(row: NodeRow): void {
    this.closeContents();
    this.focusContentsToggle();
    this.nodeMenuDetail.set(row);
  }

  protected closeNodeMenuDetail(): void {
    this.nodeMenuDetail.set(null);
    this.focusContentsToggle();
  }

  /** Reuse the existing query-param navigation without bypassing access rules. */
  protected navigateFromNodeMenu(nodeId: string): void {
    // Any other trip cancels a reading asked before and never reached.
    this.pendingRead.set(null);
    this.walkFromNodeMenu(nodeId);
  }

  private walkFromNodeMenu(nodeId: string): void {
    this.closeNodeMenuDetail();
    this.pickNode(nodeId);
    void this.router.navigate(['/roadmap/play', this.aid(), this.activeUnitId()], {
      queryParams: { node: nodeId },
      queryParamsHandling: 'merge',
    });
  }

  /** Content node the student asked to read from the list: its reading opens on arrival. */
  private readonly pendingRead = signal<string | null>(null);

  /**
   * «Leer» of the list detail: walks to the node like «Ir al nodo» and, once the character stands
   * at its chest, opens the reading, so the material is still opened there before finishing.
   */
  protected readFromNodeMenu(nodeId: string): void {
    // Asked first: the pick below keeps it for this node, and a trip that cannot be made drops it.
    this.pendingRead.set(nodeId);
    if (this.near()?.attachmentId === nodeId) {
      // Already at the chest: the arrival effect opens it once its detail is known.
      this.closeNodeMenuDetail();
      return;
    }
    this.walkFromNodeMenu(nodeId);
  }

  /** Walks to a node of the list, or says why it cannot (fog or no place in the map). */
  private goToNode(nodeId: string): void {
    const trip = this.world3d.goToNode(nodeId);
    // A trip that goes nowhere never reaches the chest: a reading asked for it is dropped.
    if ((trip === 'fogged' || trip === 'nowhere') && this.pendingRead() === nodeId) {
      this.pendingRead.set(null);
    }
    if (trip === 'fogged') {
      // The fog marks the blocked nodes on a road that is still walkable; the message names what
      // this node waits for, outside itself.
      const title = this.fogBlockerTitle(nodeId);
      const unit = this.fogBlockerUnit(nodeId);
      this.showToast(
        title
          ? unit
            ? this.i18n.t('hexWorld.toast.fogBlockedByInUnit', { title, unit })
            : this.i18n.t('hexWorld.toast.fogBlockedBy', { title })
          : this.i18n.t('hexWorld.toast.fogPrevious'),
      );
    } else if (trip === 'nowhere') {
      const activity = this.activityOf(nodeId);
      const name = activity?.name ?? this.i18n.t('hexWorld.toast.thatNode');
      this.showToast(
        this.i18n.t(
          activity?.type === 'milestone' ? 'hexWorld.toast.milestone' : 'hexWorld.toast.noPlace',
          { name },
        ),
      );
    }
  }

  private showToast(msg: string): void {
    this.toastService.info(msg);
  }

  /**
   * Plays one unlock of the open unit: the engine takes the camera to the node and pulses its ring.
   * The sign shows once the camera trip lands on the node, not while it is still travelling, so it
   * does not sit there with a stale anchor during the trip. If the target has no place in this
   * world, a toast still names what unlocked.
   */
  private playCelebration(target: UnlockTarget, done: () => void): boolean {
    this.celebrationDone = done;
    const finish = (): void => {
      // Cancelled (Escape, another unit): the runner already moved on, there is nothing to close.
      if (!this.celebrationDone) return;
      this.celebrationDone = null;
      if (this.celebrationTimer) clearTimeout(this.celebrationTimer);
      this.celebrationTimer = null;
      this.celebrationBanner.set(null);
      done();
    };
    const started = this.world3d.celebrateUnlockNode(target.id, {
      onArrive: () => this.showCelebration(target),
      onDone: finish,
    });
    if (started) {
      return true;
    }
    this.celebrationDone = null;
    this.showToast(`${this.i18n.t('unlockCelebration.nodeTitle')}: ${target.name}`);
    return false;
  }

  /** Shows the sign, anchored over its node when the camera can say where it is on screen. */
  private showCelebration(target: UnlockTarget): void {
    const anchor = this.world3d.unlockBannerAnchor();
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
    this.world3d.cancelUnlockCelebration();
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

  @HostListener('window:resize')
  protected onUnlockResize(): void {
    // The sign is anchored over its node: follow the new framing instead of leaving it elsewhere.
    const banner = this.celebrationBanner();
    if (!banner) return;
    const anchor = this.world3d.unlockBannerAnchor();
    this.celebrationBanner.set({
      ...banner,
      x: anchor ? this.clampBannerX(anchor.x) : null,
      y: anchor ? Math.max(120, anchor.y) : null,
    });
  }

  private checkNewClearSegment(): void {
    // The first progress response establishes the baseline. Roadmap's initial empty/loading state
    // must not look like a newly cleared stretch when the saved progress arrives after F5.
    if (!this.store.progress() || this.store.roadmapStatus() !== 'ready') return;
    const n = this.unlockedCount();
    if (this.prevUnlocked >= 0 && n > this.prevUnlocked) {
      this.showToast(this.i18n.t('hexWorld.toast.newStretch'));
      this.audio.playUnlock();
    }
    this.prevUnlocked = n;
  }

  startReading(m: AttachmentMarker): void {
    this.audio.playClick();
    this.reading.set(m);
    this.challenge.set(null);
    this.world3d.startReading();
  }

  /** Name of the librarian, Archibaldo, the guide of every course. */
  private librarianName(): string {
    return this.i18n.t(LIBRARIAN.name);
  }

  /** Leaves the reading without marking it as read: it stays pending to finish later. */
  closeReading(): void {
    this.reading.set(null);
    this.world3d.finishReading();
  }

  finishReading(): void {
    const m = this.reading();
    // A teacher preview reads nothing: closing it must not register a reading in the backend, nor
    // say it was saved. On the moon it still brings them back to the character that handed it.
    if (!this.isStudentSession()) {
      this.reading.set(null);
      this.world3d.finishReading();
      if (m && this.handedAnnex()?.annex.attachmentId === m.attachmentId) this.backToTalk();
      return;
    }
    // Until the backend has the reading, finishing it registers it again: the POST is idempotent,
    // and a reading that failed to save (or was only marked in this browser) gets another chance.
    if (m && !this.store.completedNodeIds().has(m.attachmentId)) {
      const courseId = this.aid();
      const attachmentId = m.attachmentId;
      const firstRead = !this.visitedIds().includes(attachmentId);
      // Chests keep the node id (worldSectionOf), so this registers the reading in the backend
      // (HU-06). Nothing is marked read before the POST answers: on a failure the store says so
      // and the chest stays unread. Both reloads wait for `onOk` too, since reloading in parallel
      // raced the write and could still read back the pre-read state (T-19.3).
      this.store.markContentRead(attachmentId, () => {
        // The student may be on another island by now: this answer is about the one they left.
        if (this.aid() !== courseId) return;
        this.localVisited.update(ids =>
          ids.includes(attachmentId) ? ids : [...ids, attachmentId],
        );
        this.unitContent.reload();
        if (firstRead) {
          this.audio.playUnlock();
          // A chest read for the first time goes to the Biblioteca (on the moon the keeper says it)
          if (!this.layout?.annexesByNpc) {
            this.showToast(
              this.i18n.t('hexWorld.toast.librarianSaved', { name: this.librarianName() }),
            );
          }
        }
        this.checkNewClearSegment();
        this.maybeCelebrate();
      });
    }
    this.reading.set(null);
    this.world3d.finishReading();
    this.checkNewClearSegment();
    this.maybeCelebrate();
    // Space: an annex a character handed brings the student back to that character
    if (m && this.handedAnnex()?.annex.attachmentId === m.attachmentId) this.backToTalk(m.title);
  }

  /** Opens the Motor attempt, resolving the real modality of an exam from its challenge. */
  private startChallengeAttempt(t: ModulePlaced, activity: Activity): void {
    const courseId = this.aid();
    const unitId = this.activeUnitId();
    const pose = this.world3d.characterPose?.();
    const lives = this.store.progress()?.currentLives ?? null;
    // Recorded only once the student really enters, not when they decline the entry question.
    const entering = (): void => {
      if (pose) {
        saveReturnPosition(
          courseId,
          unitId,
          activity.type === 'practical-challenge' ? { ...pose, challengeNodeId: t.moduleId } : pose,
        );
      }
      this.countedAttempts.update(current => {
        const next = new Map(current);
        next.delete(t.moduleId);
        return next;
      });
      this.countedAttemptReads.delete(t.moduleId);
      // Until the student comes back we do not know the lives; this is the one that may be spent.
      this.livesNotice.markAttemptOpened(courseId, unitId, lives);
    };
    // The recap back from a practical shows this attempt's items, not the counted attempt's.
    const opened = (attemptId: string): void => {
      if (pose && activity.type === 'practical-challenge') {
        saveReturnPosition(courseId, unitId, {
          ...pose,
          challengeNodeId: t.moduleId,
          challengeAttemptId: attemptId,
        });
      }
    };
    const open = (nodeType: 'theoretical-challenge' | 'practical-challenge'): void => {
      this.challengeAttempts.open({
        courseId,
        nodeId: t.moduleId,
        challengeId: activity.challengeId!,
        nodeType,
        sectionId: unitId,
        livesPolicy: activity.livesPolicy,
        // The world is the origin: the attempt offers the way back here and not to the course list.
        returnUrl: this.router.url,
        ...(activity.type === 'boss' ? { isExam: true } : {}),
        ...(activity.allowedItemEffects ? { allowedItemEffects: activity.allowedItemEffects } : {}),
        entering,
        opened,
      });
    };
    if (activity.type === 'theoretical-challenge' || activity.type === 'practical-challenge') {
      open(activity.type);
      return;
    }
    // The roadmap types an exam node as `boss`, so its modality only lives in the Motor: the
    // catalog lookup is staff-only and answers 403 to a student, while the introduction is the one
    // challenge read they may make. Guessing would open a practical exam as theoretical.
    this.challengeIntro.modality(courseId, activity.challengeId!).subscribe({
      next: type => open(type === 'PRACTICAL' ? 'practical-challenge' : 'theoretical-challenge'),
      error: error => {
        this.logger.warn('Could not read the challenge modality; the attempt is not opened', error);
        this.toastService.error(this.i18n.t('challengePool.modalityUnknown'));
      },
    });
  }

  /** Whether the student's audience leaves this challenge out (a student's own answer, no names). */
  protected isAudienceRestricted(moduleId: string): boolean {
    const challengeId = this.activityOf(moduleId)?.challengeId;
    return !!challengeId && this.audienceRestricted().has(challengeId);
  }

  /**
   * Why the node cannot start right now, in words: the audience leaves the student out, or the lives
   * run out. Empty when it can start.
   */
  protected livesRefusalOf(moduleId: string): string {
    const activity = this.activityOf(moduleId);
    const free = this.freeLives();
    if (!activity) return '';
    if (activity.type !== 'practical-challenge' && activity.type !== 'theoretical-challenge')
      return '';
    if (this.isAudienceRestricted(moduleId))
      return this.i18n.t('challengeAudience.restrictedLocked');
    if (activity.livesPolicy === 'LLM') return '';
    // The free lives arrive with the progress: a recovery node is neither offered nor refused
    // before they are known. A common node keeps starting; the gate makes the final call.
    if (free === null) {
      return activity.livesPolicy === 'RECOVERY' ? this.i18n.t('hexWorld.livesLoading') : '';
    }
    if (activity.livesPolicy === 'RECOVERY') {
      return free > 0 ? this.i18n.t('roadmapLabels.blockReason.lives_available') : '';
    }
    return free <= 0 ? this.i18n.t('roadmapLabels.blockReason.no_lives') : '';
  }

  /** Whether the node can start right now with the lives the student has. */
  protected canOpenWithLives(moduleId: string): boolean {
    return !this.livesRefusalOf(moduleId);
  }

  openChallenge(t: ModulePlaced): void {
    this.audio.playClick();
    if (this.isStudentSession()) {
      this.visits.openChallenge(this.aid(), t.moduleId);
    }
    // A teacher preview shows the challenge detail read-only, but never starts an attempt.
    if (!this.isStudentSession()) {
      this.challenge.set(t);
      return;
    }
    // The same lives rule the gate applies: a normal challenge needs a free life, a recovery
    // challenge is offered only without one, and an exam always starts.
    const refusal = this.livesRefusalOf(t.moduleId);
    if (refusal) {
      this.showToast(refusal);
      return;
    }
    const activity = this.activityOf(t.moduleId);
    if (
      activity &&
      (activity.type === 'practical-challenge' ||
        activity.type === 'theoretical-challenge' ||
        activity.type === 'boss') &&
      activity.challengeId
    ) {
      this.startChallengeAttempt(t, activity);
      return;
    }
    // A tower with no challenge of the Motor has nothing to play: the panel says it is not
    // available. Only the Motor approves a challenge, so nothing here can pass it.
    this.challenge.set(t);
  }

  /**
   * Reads a completed practical result without ever creating or opening an attempt. Every read is
   * quiet: the panel shows a failure as its own error.
   * @param recapAttemptId the attempt just finished, back from it: its items are recapped first.
   *   It is not the counted attempt, which follows the challenge's rule and may be an older one.
   */
  async viewFeedback(tower: ModulePlaced, recapAttemptId?: string): Promise<void> {
    const activity = this.activityOf(tower.moduleId);
    if (activity?.type !== 'practical-challenge' || !activity.challengeId) return;
    this.audio.playClick();
    this.cancelFeedbackRead.next();
    const generation = ++this.feedbackGeneration;
    this.feedback.set({ tower, status: 'loading', step: 'summary', recapAttemptId });
    try {
      const counted = await firstValueFrom(
        this.nodeFeedback
          .countedAttempt(this.aid(), tower.moduleId, activity.challengeId, {
            quiet: true,
          })
          .pipe(takeUntil(this.cancelFeedbackRead)),
      );
      if (generation !== this.feedbackGeneration) return;
      if (counted.state !== 'COUNTED' || !counted.countedAttemptId) {
        this.feedback.set({ tower, status: 'ready', step: 'summary', counted });
        return;
      }
      const attempts = [
        ...new Set([counted.countedAttemptId, recapAttemptId].filter((id): id is string => !!id)),
      ];
      const breakdowns = new Map<string, AttemptEconomicBreakdown>();
      const legacyAttempts = new Set<string>();
      for (const attemptId of attempts) {
        const state = await firstValueFrom(
          this.economicBreakdownService.resolve(attemptId).pipe(takeUntil(this.cancelFeedbackRead)),
        );
        if (generation !== this.feedbackGeneration) return;
        if (state.kind === 'parsed' && state.breakdown.source === 'ACCOUNTING') {
          if (state.breakdown.lives?.status === 'PENDING') {
            this.retryFeedbackWhenSettled(tower, recapAttemptId, generation);
            return;
          }
          breakdowns.set(attemptId, state.breakdown);
          continue;
        }
        if (state.kind === 'parsed' && state.breakdown.source === 'PENDING_CLOSURE') {
          this.retryFeedbackWhenSettled(tower, recapAttemptId, generation);
          return;
        }
        if (
          state.kind === 'timeout' &&
          state.lastBreakdown &&
          hasPendingEconomicBlocks(state.lastBreakdown)
        ) {
          this.retryFeedbackWhenSettled(tower, recapAttemptId, generation);
          return;
        }
        if (
          state.kind === 'parsed' &&
          (state.breakdown.source === 'UNAVAILABLE' || state.breakdown.source === 'MISMATCH')
        ) {
          this.feedback.set({ tower, status: 'error', step: 'summary', recapAttemptId });
          return;
        }
        if (
          (state.kind === 'unavailable' &&
            (state.reason === 'not-found' || state.reason === 'unimplemented')) ||
          (state.kind === 'parsed' && state.breakdown.source === 'DISABLED')
        ) {
          legacyAttempts.add(attemptId);
          continue;
        }
        this.feedback.set({ tower, status: 'error', step: 'summary', recapAttemptId });
        return;
      }
      for (const attemptId of legacyAttempts) {
        const outcome = await firstValueFrom(
          this.lifeOutcomeService.resolve(attemptId).pipe(takeUntil(this.cancelFeedbackRead)),
        );
        if (generation !== this.feedbackGeneration) return;
        if (outcome.kind !== 'confirmed') {
          this.feedback.set({ tower, status: 'error', step: 'summary', recapAttemptId });
          return;
        }
      }
      this.countedAttempts.update(current => new Map(current).set(tower.moduleId, counted));
      // Right after the attempt, its items may still be settling: the recap waits for them.
      const recapUsesLegacy = !!recapAttemptId && legacyAttempts.has(recapAttemptId);
      const recapSummary =
        recapAttemptId && recapUsesLegacy
          ? await firstValueFrom(
              this.nodeFeedback
                .settledSummary(recapAttemptId)
                .pipe(takeUntil(this.cancelFeedbackRead)),
            )
          : undefined;
      const summary =
        recapSummary && recapAttemptId === counted.countedAttemptId
          ? recapSummary
          : await firstValueFrom(
              this.nodeFeedback
                .summary(counted.countedAttemptId, { quiet: true })
                .pipe(takeUntil(this.cancelFeedbackRead)),
            );
      if (generation !== this.feedbackGeneration) return;
      this.feedback.set({
        tower,
        status: 'ready',
        step: 'summary',
        counted,
        summary,
        recapSummary,
        economicItems: recapAttemptId
          ? (breakdowns.get(recapAttemptId)?.items?.summary ?? undefined)
          : undefined,
      });
      if (
        (recapSummary || breakdowns.has(recapAttemptId ?? '')) &&
        this.feedbackItems().length > 0
      ) {
        this.feedback.update(current => (current ? { ...current, step: 'items' } : current));
      }
    } catch {
      if (generation === this.feedbackGeneration) {
        this.feedback.set({ tower, status: 'error', step: 'summary', recapAttemptId });
      }
    }
  }

  /** Keep the recap loading while settlement is pending, then re-read the same attempt snapshot. */
  private retryFeedbackWhenSettled(
    tower: ModulePlaced,
    recapAttemptId: string | undefined,
    generation: number,
  ): void {
    timer(1000)
      .pipe(takeUntil(this.cancelFeedbackRead))
      .subscribe(() => {
        if (generation === this.feedbackGeneration) void this.viewFeedback(tower, recapAttemptId);
      });
  }

  /**
   * Back from a practical: its result and items show only when the student delivered that attempt.
   * Entering and leaving without handing anything in (or an attempt never created) opens nothing,
   * never the result of an older attempt.
   * @param attemptId the attempt opened at the tower, when the Motor created it
   */
  async recapReturn(tower: ModulePlaced, attemptId: string | undefined): Promise<void> {
    if (!attemptId) return;
    const generation = this.feedbackGeneration;
    const delivered = await firstValueFrom(
      this.nodeFeedback.attemptDelivered(attemptId).pipe(takeUntil(this.cancelFeedbackRead)),
      { defaultValue: false },
    );
    if (delivered && generation === this.feedbackGeneration)
      await this.viewFeedback(tower, attemptId);
  }

  continueFeedback(): void {
    this.feedback.update(current => (current ? { ...current, step: 'summary' } : current));
  }

  closeFeedback(): void {
    this.feedbackGeneration++;
    this.cancelFeedbackRead.next();
    this.feedback.set(null);
  }

  /**
   * Keeps where the student or teacher stands in this unit, so coming back to it places them
   * there. Every exit of the world calls it, the teacher's challenge preview included; entering a challenge saves the pose it took at the click instead,
   * once the student confirms the entry.
   * @param courseId course of the world, the current one by default
   */
  private keepReturnPose(courseId = this.aid()): void {
    const pose = this.world3d.characterPose?.();
    if (pose) saveReturnPosition(courseId, this.activeUnitId(), pose);
  }

  viewAttempts(): void {
    this.audio.playClick();
    this.keepReturnPose();
    void this.router.navigate(['/attempts'], { queryParams: this.attemptReturnQuery() });
  }

  /** Opens the theoretical attempt review when the Motor knows the counted attempt id. */
  viewTheoreticalReview(tower: ModulePlaced): void {
    const attemptId = this.countedAttempts().get(tower.moduleId)?.countedAttemptId;
    if (!attemptId) return;
    this.audio.playClick();
    this.keepReturnPose();
    void this.router.navigate(['/challenges/theoretical/attempts', attemptId, 'review'], {
      queryParams: this.attemptReturnQuery(),
    });
  }

  /** A reloadable way back to this world, including its roadmap and selected node. */
  private attemptReturnQuery(): { returnUrl: string; returnSections: string } {
    const sections: { id: string; name: string }[] = [];
    const seen = new Set<string>();
    let section = this.store.sectionById(this.activeUnitId());
    while (section && !seen.has(section.id)) {
      seen.add(section.id);
      sections.unshift({ id: section.id, name: section.name });
      section = section.parentSectionId
        ? this.store.sectionById(section.parentSectionId)
        : undefined;
    }
    return {
      returnUrl: this.router.url,
      returnSections: JSON.stringify(sections),
    };
  }

  hasCountedAttemptId(tower: ModulePlaced): boolean {
    return !!this.countedAttempts().get(tower.moduleId)?.countedAttemptId;
  }

  attemptsLeft(tower: ModulePlaced): number | null {
    return this.countedAttempts().get(tower.moduleId)?.attemptsLeft ?? null;
  }

  /** Whether the next attempt at this tower puts a life at stake. */
  nextAttemptRisksLife(tower: ModulePlaced): boolean {
    return nextAttemptRisksLife(
      this.attemptsLeft(tower),
      this.activityOf(tower.moduleId)?.livesPolicy,
    );
  }

  countedScore(tower: ModulePlaced): number | null {
    return this.countedAttempts().get(tower.moduleId)?.countedScore ?? null;
  }

  countedAttemptState(tower: ModulePlaced): NodeCountedAttempt['state'] | null {
    return this.countedAttempts().get(tower.moduleId)?.state ?? null;
  }

  /**
   * Reads the counted attempt of a tower the avatar is near, so its start button is ready. It does not
   * mark the challenge as visited: only `openChallenge` does, when the student really opens it.
   */
  private prefetchCountedAttempt(tower: ModulePlaced): void {
    const activity = this.activityOf(tower.moduleId);
    if (
      !this.isStudentSession() ||
      (activity?.type !== 'practical-challenge' &&
        activity?.type !== 'theoretical-challenge' &&
        activity?.type !== 'boss') ||
      !activity.challengeId ||
      this.countedAttempts().has(tower.moduleId) ||
      this.countedAttemptReads.has(tower.moduleId)
    )
      return;
    this.countedAttemptReads.add(tower.moduleId);
    // A background read the student did not ask for: a failure only leaves it to be read again.
    void firstValueFrom(
      this.nodeFeedback.countedAttempt(this.aid(), tower.moduleId, activity.challengeId, {
        quiet: true,
      }),
    )
      .then(async attempt => {
        const safe = await this.countedForDisplay(attempt);
        if (!this.worldPageDestroyed)
          this.countedAttempts.update(current => new Map(current).set(tower.moduleId, safe));
      })
      .catch(() => this.countedAttemptReads.delete(tower.moduleId));
  }

  private async countedForDisplay(attempt: NodeCountedAttempt): Promise<NodeCountedAttempt> {
    if (attempt.state !== 'COUNTED') return attempt;
    const hidden = { ...attempt, state: 'PENDING_CORRECTION', countedScore: null, verdict: null };
    if (!attempt.countedAttemptId) return hidden;
    const outcome = await firstValueFrom(
      this.lifeOutcomeService.resolve(attempt.countedAttemptId, LIST_LIFE_OUTCOME_OPTIONS),
    );
    return outcome.kind === 'confirmed' ? attempt : hidden;
  }

  private isPendingCountedAttempt(attempt: NodeCountedAttempt): boolean {
    return (
      attempt.state === 'PENDING_CORRECTION' ||
      attempt.state === 'RESULTS_HIDDEN' ||
      (attempt.state === 'COUNTED' && attempt.verdict === 'PENDING')
    );
  }

  /** Re-reads only cached correction-pending towers; this is a read, never an attempt launch. */
  private async refreshPendingCountedAttempts(): Promise<void> {
    if (!this.isStudentSession()) return;
    const pending = [...this.countedAttempts().entries()].filter(([nodeId, attempt]) => {
      const activity = this.activityOf(nodeId);
      return (
        this.isPendingCountedAttempt(attempt) &&
        (activity?.type === 'practical-challenge' ||
          activity?.type === 'theoretical-challenge' ||
          activity?.type === 'boss') &&
        !!activity.challengeId
      );
    });
    if (!pending.length) return;

    this.countedAttemptPollBusy = true;
    let didSettle = false;
    try {
      await Promise.all(
        pending.map(async ([nodeId]) => {
          const activity = this.activityOf(nodeId);
          if (!activity?.challengeId) return;
          try {
            const attempt = await firstValueFrom(
              this.nodeFeedback.countedAttempt(this.aid(), nodeId, activity.challengeId, {
                quiet: true,
              }),
            );
            // RESULTS_HIDDEN is stored: a corrected-but-hidden exam must stop saying "to correct".
            if (attempt.state === 'IN_PROGRESS' || attempt.state === 'PENDING_CORRECTION') return;
            const safe = await this.countedForDisplay(attempt);
            if (this.worldPageDestroyed) return;
            this.countedAttempts.update(current => new Map(current).set(nodeId, safe));
            if (this.isPendingCountedAttempt(safe)) return;
            didSettle = true;
          } catch {
            // A background read is intentionally silent; retain the cached state and retry later.
          }
        }),
      );
      if (didSettle) this.store.reload();
    } finally {
      this.countedAttemptPollBusy = false;
    }
  }

  openReview(): void {
    const fb = this.feedback();
    const attemptId = fb?.counted?.countedAttemptId;
    if (!fb || !attemptId) return;
    const challengeId = this.activityOf(fb.tower.moduleId)?.challengeId;
    if (!challengeId) return;
    this.keepReturnPose();
    // The roadmap already played the item recap of the attempt: the review goes to its summary.
    void this.router.navigate(['/attempts', attemptId, 'review'], {
      queryParams: { challengeId, courseId: this.aid() },
      state: { [ITEM_RECAP_SEEN_STATE]: true },
    });
  }

  private maybeCelebrate(): void {
    if (this.celebrated || !this.allComplete()) return;
    this.celebrated = true;
    this.audio.playFanfare();
    this.showToast(
      this.i18n.t(this.isZone() ? 'hexWorld.toast.zoneDone' : 'hexWorld.toast.unitDone'),
    );
    this.world3d.startCelebration();
  }

  /**
   * T-40.4: the hexagonal world does not sell items. It hands the student over to
   * the real Market screen (el equipo del módulo), which owns the catalog, the balance and the
   * orders. The local coin balance and the locally owned list are gone, together
   * with the simulated purchase that contradicted the Accounting ownership.
   */
  /** Starts talking with the character in range (E key or the "Hablar" button). */
  protected openTalk(): void {
    if (this.talk()) return;
    const npc = this.world3d.startDialogue();
    if (!npc) return;
    if (npc.role === 'professor') {
      // Only the lines the professor wrote are kept as text: the default greeting (also when it
      // was stored translated by an older version) is left undefined so `dialogue()` translates it
      // into the active language, and follows a language change while the box is open.
      const custom = customProfessorLines(npc.professor?.dialogues, npc.professor?.professorName);
      npc.currentLine =
        custom.length > 0 ? custom[Math.floor(Math.random() * custom.length)] : undefined;
    }
    this.audio.playClick();
    this.handedAnnex.set(null);
    this.talk.set({ npc, step: 0 });
  }

  /**
   * The student picked an option: "next" continues the talk; an annex is handed (its panel opens,
   * and reading it brings the student back here); "go" gets a last line from the character and then
   * takes the student to its theoretical challenge, through the same flow as the tower (the Motor
   * opens the attempt and the page moves to /challenges/theoretical/attempts/:id).
   */
  protected onTalkChoice(id: string): void {
    const talk = this.talk();
    if (!talk || talk.step === 'going') return;
    if (talk.npc?.role === 'professor') {
      this.closeTalk();
      return;
    }
    const annexId = annexIdOf(id);
    const annex = annexId && this.layout?.attachments.find(x => x.attachmentId === annexId);
    if (id === 'next' && typeof talk.step === 'number') {
      this.talk.set({ npc: talk.npc, step: talk.step + 1 });
    } else if (annex) {
      this.world3d.npcReact('yes');
      this.closeTalk();
      this.handedAnnex.set({ annex, from: talk.npc });
    } else if (id === 'go') {
      this.world3d.npcReact('yes');
      this.audio.playUnlock();
      this.talk.set({ npc: talk.npc, step: 'going' });
      this.departureTimer = setTimeout(
        () => this.departTo(talk.npc),
        HexWorldPageComponent.DEPARTURE_MS,
      );
    } else if (id === 'attempts') {
      this.closeTalk();
      this.viewAttempts();
    } else if (id === 'feedback') {
      const tower = this.layout?.modules.find(m => m.moduleId === talk.npc.moduleId);
      this.closeTalk();
      if (tower) void this.viewFeedback(tower);
    } else if (id === 'review') {
      const tower = this.layout?.modules.find(m => m.moduleId === talk.npc.moduleId);
      this.closeTalk();
      if (tower) this.viewTheoreticalReview(tower);
    } else {
      this.closeTalk();
    }
  }

  private departTo(npc: NpcSpot): void {
    const tower = this.layout?.modules.find(m => m.moduleId === npc.moduleId);
    this.closeTalk();
    if (tower) this.openChallenge(tower);
  }

  private closeTalk(): void {
    clearTimeout(this.departureTimer);
    this.talk.set(null);
    this.world3d.finishDialogue();
  }

  private async loadCourseProfessors(courseCohortId: string): Promise<void> {
    if (!courseCohortId) return;
    try {
      const list = await firstValueFrom(
        this.professorCharacterService.getCourseProfessors(courseCohortId),
      );
      this.courseProfessors.set(list || []);
      await this.world3d.spawnProfessors(list || []);
    } catch (err) {
      this.logger.warn('Could not load course professors for 3D world', err);
    }
  }

  /**
   * Back to the character that handed an annex: after reading it (it says where to see it again
   * and what comes next) or without reading it (its last line again).
   */
  protected backToTalk(readTitle?: string): void {
    const from = this.handedAnnex()?.from;
    this.handedAnnex.set(null);
    if (!from || !this.world3d.startDialogue(from.moduleId)) return;
    const step: TalkStep =
      readTitle !== undefined && from.role === 'keeper'
        ? { read: readTitle }
        : Number.MAX_SAFE_INTEGER;
    this.talk.set({ npc: from, step });
  }

  goToMarket(): void {
    this.audio.playClick();
    this.world3d.finishReading();
    const courseId = this.aid();
    // The market opens inside the organization of the route (`/o/:slug`), like the way back.
    const market = scopeOrganizationPath(organizationPathPrefix(this.router.url), MARKET_ROUTE);
    if (!courseId) {
      void this.router.navigate([market]);
      return;
    }
    // #1369: like the other exits of the world, keep the pose so coming back places the student
    // where they stood, and tell the market which unit to offer the way back to.
    this.keepReturnPose(courseId);
    // The world belongs to one course: its shop opens that course's market showcase, not the
    // list of every course's showcase. It goes straight to the course shell (`/courses/:id/market`),
    // not through the legacy `/marketplace/course/:id` redirect.
    const courses = scopeOrganizationPath(organizationPathPrefix(this.router.url), '/courses');
    void this.router.navigate([courses, courseId, 'market'], {
      queryParams: { [MARKET_RETURN_PARAM]: this.router.url },
    });
  }

  /**
   * What the zone of a portal still waits for, in words, or null when the student can go through
   * (HU-58). A teacher preview is never stopped.
   */
  protected portalLockText(zoneId: string): string | null {
    this.i18n.lang();
    if (!this.isStudentSession()) return null;
    const lock = unitLockOf(this.store.sections(), this.store.progress(), zoneId);
    if (!lock) return null;
    const message = this.lockMessage(lock);
    return this.i18n.t(message.key, message.params);
  }

  /**
   * Goes through a portal (HU-58): to a zone's small island unless the zone is locked, or back to
   * the unit's island from a zone, which is always open.
   */
  enterPortal(portal: PortalPlaced): void {
    if (!portal.back && this.portalLockText(portal.zoneId)) return;
    this.audio.playClick();
    void this.router.navigate(['/roadmap/play', this.aid(), portal.zoneId]);
  }

  /** T-40.7: opens the 3D shop interior in front of the student (from the world, outside the shop). */
  enterShop(): void {
    this.audio.playClick();
    this.shopOpener = document.activeElement instanceof HTMLElement ? document.activeElement : null;
    this.inShop.set(true);
    void this.world3d.setInStore(true);
  }

  /** T-40.7: closes the 3D shop interior and hands control back to the world. */
  closeShop(): void {
    this.inShop.set(false);
    void this.world3d.setInStore(false);
    const opener = this.shopOpener;
    this.shopOpener = null;
    if (opener && document.body.contains(opener)) opener.focus();
  }

  private handleDeletedSection(): void {
    this.showToast(this.i18n.t('hexWorld.toast.deleted'));
    setTimeout(() => {
      void this.router.navigate(['/roadmap/play', this.aid()], { queryParams: this.unitQuery() });
    }, 1400);
  }

  private handleCourseUpdated(): void {
    const inputRoadmap = this.roadmap() ?? this.route.snapshot.queryParamMap.get('roadmap') ?? null;
    this.store.open(this.aid(), inputRoadmap);
    const u = this.store.sectionById(this.activeUnitId());
    if (!u) {
      this.handleDeletedSection();
      return;
    }
    // The whole path of a zone, which may be inside another zone (HU-58)
    const title = sectionPath(this.store.sections(), u.id)
      .map(section => section.name)
      .join(' › ');
    if (this.title() !== title) {
      this.title.set(title);
      this.showToast(this.i18n.t('hexWorld.toast.unitUpdated', { name: u.name }));
    }
  }

  /**
   * Local marks plus the backend's completed nodes, only those that belong to `ids` (this island)
   * and without repeats. The local marks are per course, so unfiltered they would count the
   * chests read on the other islands too.
   */
  private mergeWithCompleted(local: string[], ids: ReadonlySet<string>): string[] {
    return [...new Set([...local, ...this.store.completedNodeIds()])].filter(id => ids.has(id));
  }

  /**
   * Finds the section to play (phase 4b: in the node model) and translates it to towers and
   * chests: the section in the given course, then in any course. A section that is in none of the
   * readable roadmaps is not found; it is never swapped for another unit.
   */
  private async findSection(
    courseCohortId: string,
    sectionId: string,
  ): Promise<
    | { courseCohortId: string; section: WorldSection; roadmap: Roadmap }
    | 'group-picker'
    | 'lookup-failed'
    | null
  > {
    // Courses whose roadmap (or the course list itself) could not be read for a reason other than
    // "it is not there": with the unit missing, that is a failure to retry, not a missing unit.
    const failedIds: string[] = [];
    let listFailed = false;
    const courses = await firstValueFrom(this.port.listCourses()).catch((err: unknown) => {
      listFailed = isLookupFailure(err);
      return [];
    });
    const ids = [
      ...(courseCohortId ? [courseCohortId] : []),
      ...courses.map(c => c.courseCohortId).filter(c => c !== courseCohortId),
    ];
    const roadmaps: Roadmap[] = [];
    // Courses whose backend asked the student to pick a group first (HU-44, T-33.1). Tracked by
    // course, not compared with `courseCohortId`: on `student/play/:sectionId` that one is empty.
    const groupNeededIn: string[] = [];
    for (const id of ids) {
      // The unit is read with the group the student chose in the archipelago (HU-44, T-33.1).
      const groupId =
        this.store.courseCohortId() === id
          ? (this.store.selectedGroupId() ?? undefined)
          : undefined;
      // The page explains a failure itself (the group picker, "unit not found"): no global toast.
      const existing = this.heldPrimaryRoadmapOf(id);
      const roadmap =
        existing ??
        (await firstValueFrom(this.port.getRoadmap(id, groupId, { quiet: true })).catch(
          (err: unknown) => {
            if (groupChoicesOf(err)) groupNeededIn.push(id);
            else if (isLookupFailure(err)) failedIds.push(id);
            return null;
          },
        ));
      if (roadmap) roadmaps.push(roadmap);
    }
    // The course of the route needs a group: pick it in the archipelago first (a link straight to
    // the unit, before choosing one).
    if (courseCohortId && groupNeededIn.includes(courseCohortId)) {
      return this.toGroupPicker(courseCohortId);
    }
    // A zone (HU-58) is played like a unit, on a small island of its own reached by its portal
    const exact = roadmaps.find(r => withSubsections(r.sections).some(s => s.id === sectionId));
    // Without the course in the route, a unit that is in no readable roadmap may be in the course
    // that asked for a group: send there instead of opening some other course's first unit.
    if (!exact && groupNeededIn.length > 0) {
      return this.toGroupPicker(groupNeededIn[0]);
    }
    // The unit is in none of the roadmaps that could be read: if the one it should be in failed to
    // load, saying «not found» (or opening another course's first unit) would be a lie.
    const failedHere =
      listFailed || (courseCohortId ? failedIds.includes(courseCohortId) : failedIds.length > 0);
    if (!exact && failedHere) return 'lookup-failed';
    if (exact) {
      // From the unit down to the section asked: a zone may be inside another zone
      const path = sectionPath(exact.sections, sectionId);
      const section = path[path.length - 1];
      // A hidden zone (or one inside a hidden section) is not there for the student, even through
      // a link straight to it: opening it would show what the list of the course does not.
      if (this.isStudentSession() && path.some(isSectionHidden)) return null;
      return {
        courseCohortId: exact.courseCohortId,
        roadmap: exact,
        section:
          path.length === 1
            ? this.worldUnitOf(section, exact.connections)
            : worldZoneOf(section, path.slice(0, -1), {
                connections: exact.connections,
                hideUnavailable: this.isStudentSession(),
              }),
      };
    }
    // Opening another unit instead (by its number, an id prefix or the first one) would show the
    // student a world they did not ask for, without a word.
    return null;
  }

  /**
   * The unit as the world draws it, ordered and grouped by the roadmap's own prerequisite graph,
   * with a portal to each of its zones (HU-58).
   */
  private worldUnitOf(section: Section, connections: readonly Connection[]): WorldSection {
    const portals = zonePortalsOf(section, this.isStudentSession());
    const world = worldSectionOf(section, {
      connections,
      hideUnavailable: this.isStudentSession(),
    });
    return { ...world, ...(portals.length ? { portals } : {}) };
  }

  /** Sends the student to the archipelago of the course to pick a group there (T-33.1). */
  private toGroupPicker(courseCohortId: string): 'group-picker' {
    void this.router.navigate(['/roadmap/play', courseCohortId], {
      queryParams: this.unitQuery(),
      replaceUrl: true,
    });
    return 'group-picker';
  }

  ngOnDestroy(): void {
    this.chestStatusState.select(null);
    this.closeFeedback();
    this.cancelFeedbackRead.complete();
    this.stageMusic.stop();
    this.worldPageDestroyed = true;
    clearTimeout(this.chestRefreshTimer);
    clearInterval(this.chestTickTimer);
    this.worldInitializationGeneration++;
    document.removeEventListener('visibilitychange', this.onVisibility);
    clearTimeout(this.departureTimer);
    this.celebrationDone = null;
    if (this.celebrationTimer) clearTimeout(this.celebrationTimer);
    this.syncSub?.unsubscribe();
    this.world3d.destroy();
  }
}
