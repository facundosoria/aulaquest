import {
  afterNextRender,
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  computed,
  ElementRef,
  Injector,
  effect,
  inject,
  input,
  output,
  signal,
  viewChild,
} from '@angular/core';

import { GenericBadge, GenericButtonStyle, GenericIcon } from '@2026-p4-fe/ui';
import { RankingEmoteDialComponent } from '../ranking-emote-dial/ranking-emote-dial.component';
import { PodiumPresentationSession } from '../../data-access/podium-presentation-session';
import type { PodiumPresentationFrame } from './podium-scene/presentation';
import {
  SELECTABLE_AVATAR_DANCES,
  isSelectableAvatarDanceId,
  sanitizeAvatarDance,
  type AvatarDanceId,
} from '../../../harbor/data-access/avatar-dances';
import type { CelebrationLook } from '../../data-access/ranking.models';

import { I18nPort, TPipe } from '../../../../core/i18n';
import {
  PODIUM_AVATAR_LOADER,
  PODIUM_SCENE_FACTORY,
  PODIUM_DANCE_LOADER,
  type PodiumSceneHandle,
} from './podium-scene.loader';
import type { PodiumAvatar } from './podium-scene/podium-avatar';
import type { PodiumSceneContent } from './podium-scene/scene';
import type {
  RankingPodiumCutoff,
  RankingPodiumListRow,
  RankingPodiumStageStep,
} from './ranking-podium-3d.models';

/** The longest the stage waits for its figures before it shows what it has. */
const STAGE_SETTLE_LIMIT_MS = 15000;

const MEDAL_EMOJI: Readonly<Record<number, string | undefined>> = {
  1: '🥇',
  2: '🥈',
  3: '🥉',
};

const BADGE_TONE: Record<RankingPodiumStageStep['tier'], 'gold' | 'secondary' | 'neutral'> = {
  gold: 'gold',
  silver: 'secondary',
  bronze: 'neutral',
};

/**
 * The ranking as a night scene: the title and the podium with names are drawn in the world;
 * the classification beside it stays sharp in the DOM. The DOM keeps the podium data for
 * assistive technology and the keyboard (it shows when it takes the focus), and it is what shows
 * when the browser cannot run the scene. The scene loads on demand after the first render and is
 * freed with the component.
 */
@Component({
  selector: 'app-ranking-podium-3d',
  imports: [GenericBadge, GenericButtonStyle, GenericIcon, RankingEmoteDialComponent, TPipe],
  templateUrl: './ranking-podium-3d.component.html',
  styleUrls: [
    '../scene-palette.css',
    './ranking-podium-3d.component.css',
    './podium-presentation.css',
  ],
  host: {
    '(document:keydown.escape)': 'skipPresentation($event)',
    '(pointerdown)': 'cancelAutomaticPresentation()',
    '(wheel)': 'cancelAutomaticPresentation()',
  },
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class RankingPodium3dComponent {
  readonly steps = input.required<readonly RankingPodiumStageStep[]>();
  /** The places after the podium, for the list beside it. */
  readonly rows = input<readonly RankingPodiumListRow[]>([]);
  readonly cutoffs = input<readonly RankingPodiumCutoff[]>([]);
  readonly inspectedTier = input<RankingPodiumStageStep['tier'] | null>(null);
  readonly courseName = input<string | null>(null);
  readonly presentationKey = input<string | null>(null);
  readonly presentationBlocked = input(false);
  /** The student's own place, so they find themselves wherever they are; null for staff. */
  readonly me = input<Pick<RankingPodiumListRow, 'position' | 'value' | 'metric'> | null>(null);

  /** The step whose holder the student wants to open: only steps with somebody emit. */
  readonly stepOpened = output<RankingPodiumStageStep['tier']>();

  /** Once: the scene and the avatars of the podium are all in, or it gave up waiting for them. */
  readonly settled = output<void>();
  /** The way out of the scene; the page knows where to for each role. */
  readonly back = output<void>();

  protected readonly emoji = MEDAL_EMOJI;
  protected readonly tone = BADGE_TONE;
  protected readonly nearby = computed(() => this.steps().some(step => step.variant === 'nearby'));
  protected readonly sceneState = signal<'loading' | 'ready' | 'unavailable'>('loading');
  protected readonly presentation = signal<PodiumPresentationFrame | null>(null);
  protected readonly presentationReady = signal(false);
  /**
   * The scene and the avatars of the podium are all in. The page keeps one spinner over everything
   * until then (`settled`), so nothing shows up piece by piece. Once settled it stays so, whatever
   * the steps do later.
   */
  protected readonly stageSettled = signal(false);
  /** The scene's own world (models, fonts) is in, not only its first frame. */
  private readonly worldReady = signal(false);
  protected readonly hasPresentationCandidates = computed(() =>
    this.steps().some(step => !!step.label),
  );
  protected readonly presentationStep = computed(() => {
    const tier = this.presentation()?.tier;
    return this.steps().find(step => step.tier === tier) ?? null;
  });
  private readonly presentationSession = inject(PodiumPresentationSession);
  private autoPresentationKey: string | null = null;
  private autoPresentationCancelled = false;
  private returnPresentationFocus = false;
  private readonly motionQuery =
    typeof window !== 'undefined'
      ? window.matchMedia?.('(prefers-reduced-motion: reduce)')
      : undefined;

  protected readonly viewingTable = signal(false);
  protected readonly danceAvailable = signal(false);
  protected readonly ownStep = computed(() => this.steps().find(step => step.isMe && step.label));
  protected readonly ownDanceReady = signal(false);
  /** The emote on trial: turning the dial only previews, the button equips it. */
  protected readonly previewDance = signal<AvatarDanceId | null>(null);
  /** The student tried to equip a dance without a character of their own. */
  protected readonly needsCharacter = signal(false);
  protected readonly danceLoading = signal(false);
  protected readonly danceError = signal(false);
  /** The emotes are only for the student's own character, once it can dance. */
  protected readonly ownInspected = computed(() => {
    const tier = this.inspectedTier();
    return !!tier && this.ownStep()?.tier === tier && this.danceAvailable() && this.ownDanceReady();
  });
  protected readonly danceMenu = computed(() => {
    this.i18n.lang();
    return SELECTABLE_AVATAR_DANCES.map(dance => ({
      value: dance.id,
      label: this.i18n.t(dance.nameKey),
    }));
  });
  private readonly injector = inject(Injector);
  private danceRequest = 0;
  private manualDanceSelected = false;
  /** Bumped per loaded avatar, so a sheet opened before it arrived still gets its dance. */
  private readonly avatarsLoaded = signal(0);

  private readonly stage = viewChild.required<ElementRef<HTMLElement>>('stage');
  private readonly i18n = inject(I18nPort);
  private readonly createScene = inject(PODIUM_SCENE_FACTORY);
  private readonly loadAvatar = inject(PODIUM_AVATAR_LOADER);
  private readonly loadDance = inject(PODIUM_DANCE_LOADER);
  private scene: PodiumSceneHandle | null = null;
  /** The avatar asked for each step: who it is for, and the avatar once it arrived. */
  private readonly avatars = new Map<
    RankingPodiumStageStep['tier'],
    { key: string; avatar: PodiumAvatar | null; loaded: boolean }
  >();
  private destroyed = false;
  private settleTimer: ReturnType<typeof setTimeout> | undefined;

  /** What the scene writes besides the podium, in the language of the page. */
  private readonly content = computed<PodiumSceneContent>(() => {
    this.i18n.lang();
    return {
      rows: this.rows(),
      cutoffs: this.cutoffs(),
      courseName: this.courseName(),
      texts: {
        title: this.i18n.t('ranking.page.title'),
        board: this.i18n.t('ranking.podium3d.boardTitle'),
        xp: this.i18n.t('ranking.page.col.xp'),
        score: this.i18n.t('ranking.page.col.score'),
        empty: this.i18n.t('ranking.podium3d.emptyStep'),
        level: this.i18n.t('ranking.page.col.level'),
        badges: this.i18n.t('ranking.page.col.badges'),
        mandatory: this.i18n.t('ranking.page.col.mandatory'),
        percentile: this.i18n.t('ranking.page.col.percentile'),
      },
    };
  });

  constructor() {
    const onMotionChange = (event: MediaQueryListEvent): void => this.canReplay.set(!event.matches);
    this.motionQuery?.addEventListener?.('change', onMotionChange);
    const injector = inject(Injector);
    afterNextRender(() => void this.mountScene());
    let previousTier: RankingPodiumStageStep['tier'] | null = null;
    effect(() => {
      const tier = this.inspectedTier();
      if (tier || this.presentationBlocked()) {
        this.autoPresentationCancelled = true;
        this.returnPresentationFocus = false;
        this.scene?.skipPresentation();
      }
      if (tier || previousTier) this.scene?.inspectCharacter(tier);
      if (!tier && previousTier) {
        afterNextRender(
          () => {
            if (this.destroyed || this.inspectedTier()) return;
            this.stage()
              .nativeElement.parentElement?.querySelector<HTMLButtonElement>('[data-podium-home]')
              ?.focus({ preventScroll: true });
          },
          { injector },
        );
      }
      if (!tier && previousTier) this.cancelDanceRequest();
      previousTier = tier;
    });
    effect(() => {
      const steps = this.steps();
      if (steps.some(step => step.variant === 'nearby')) this.scene?.skipPresentation();
      this.scene?.setSteps(steps);
      this.syncAvatars(steps);
    });
    effect(() => {
      this.avatarsLoaded();
      const tier = this.inspectedTier();
      const step = this.steps().find(candidate => candidate.tier === tier);
      if (step?.isMe && this.ownInspected()) void this.playEquippedDance(step);
      else if (step && !step.isMe && step.celebrationDance && this.danceAvailable()) {
        void this.playStudentDance(step.tier, step.celebrationDance);
      }
    });
    effect(() => {
      const content = this.content();
      this.scene?.setContent(content);
    });
    inject(DestroyRef).onDestroy(() => {
      this.destroyed = true;
      clearTimeout(this.settleTimer);
      this.motionQuery?.removeEventListener?.('change', onMotionChange);
      this.danceRequest++;
      // Out of the scene first, then let go: its parts are the avatar service caches.
      this.scene?.setStepClickListener(null);
      this.scene?.setTableViewListener(null);
      this.scene?.setDanceStateListener(null);
      this.scene?.setPresentationListener(null);
      for (const tier of [...this.avatars.keys()]) this.releaseAvatar(tier);
      this.scene?.dispose();
      this.scene = null;
    });
  }

  /**
   * With reduced motion there is no entrance to play again: the pose is already the final one,
   * so the button would do nothing.
   */
  protected readonly canReplay = signal(!(this.motionQuery?.matches ?? false));

  protected rotate(direction: -1 | 1): void {
    this.scene?.rotate(direction);
  }

  protected zoom(direction: -1 | 1): void {
    this.scene?.zoomStep(direction);
  }

  protected resetCamera(): void {
    this.scene?.resetCamera();
  }

  protected replayIntro(): void {
    this.scene?.replayIntro();
  }

  protected startPresentation(): void {
    if (
      this.nearby() ||
      !this.presentationReady() ||
      !this.canReplay() ||
      this.presentationBlocked()
    )
      return;
    this.cancelDanceRequest();
    this.returnPresentationFocus = true;
    this.scene?.startPresentation();
  }

  protected cancelAutomaticPresentation(): void {
    this.autoPresentationCancelled = true;
  }

  protected skipPresentation(event?: Event): void {
    if (!this.presentation()) return;
    event?.preventDefault();
    this.returnPresentationFocus = true;
    this.scene?.skipPresentation();
  }

  private onPresentation(frame: PodiumPresentationFrame | null): void {
    this.presentation.set(frame);
    if (!frame && this.returnPresentationFocus) {
      this.returnPresentationFocus = false;
      const owner = this.stage().nativeElement.parentElement;
      const active = owner?.ownerDocument.activeElement;
      if (
        active &&
        active !== owner?.ownerDocument.body &&
        !owner?.querySelector('.podium-cinema')?.contains(active)
      )
        return;
      afterNextRender(
        () => {
          if (this.destroyed || this.inspectedTier() || this.presentationBlocked()) return;
          const button =
            owner?.querySelector<HTMLButtonElement>('[data-podium-presentation]') ??
            owner?.querySelector<HTMLButtonElement>('[data-podium-home]');
          button?.focus({ preventScroll: true });
        },
        { injector: this.injector },
      );
    }
  }

  private maybePresent(): void {
    const occupied = this.steps().filter(step => step.label);
    const ready =
      occupied.length > 0 && occupied.every(step => this.avatars.get(step.tier)?.loaded);
    this.presentationReady.set(ready);
    if (this.sceneState() !== 'loading' && this.worldReady()) {
      this.markSettled();
    }
    const key = this.presentationKey();
    if (
      this.nearby() ||
      !ready ||
      !key ||
      !this.scene ||
      !this.canReplay() ||
      this.inspectedTier() ||
      this.presentationBlocked() ||
      this.autoPresentationCancelled ||
      this.autoPresentationKey === key
    )
      return;
    this.autoPresentationKey = key;
    if (this.presentationSession.claim(key)) this.scene.startPresentation();
  }

  protected chooseEmote(id: string): void {
    this.manualDanceSelected = true;
    this.autoPresentationCancelled = true;
    void this.playOwnDance(id);
  }

  protected async playOwnDance(id: string): Promise<void> {
    const step = this.ownStep();
    if (
      !isSelectableAvatarDanceId(id) ||
      !step ||
      !this.scene ||
      !this.danceAvailable() ||
      !this.ownDanceReady()
    )
      return;
    const request = ++this.danceRequest;
    const slotKey = this.avatars.get(step.tier)?.key;
    this.previewDance.set(null);
    this.danceLoading.set(true);
    this.danceError.set(false);
    try {
      const clip = await this.loadDance(id);
      if (
        this.destroyed ||
        request !== this.danceRequest ||
        this.avatars.get(step.tier)?.key !== slotKey
      )
        return;
      this.scene.playStepDance(step.tier, clip, true);
      this.previewDance.set(id);
    } catch {
      if (!this.destroyed && request === this.danceRequest) this.danceError.set(true);
    } finally {
      if (request === this.danceRequest) this.danceLoading.set(false);
    }
  }

  /** Opening the own sheet shows the dance on the avatar, the one saved there. */
  private async playEquippedDance(step: RankingPodiumStageStep): Promise<void> {
    const { AvatarModularService } =
      await import('../../../harbor/data-access/avatar-modular.service');
    if (this.destroyed || this.manualDanceSelected || this.inspectedTier() !== step.tier) return;
    const id = this.injector.get(AvatarModularService).read()?.danceId ?? step.celebrationDance;
    if (id) await this.playStudentDance(step.tier, sanitizeAvatarDance(id));
  }

  /** Opening somebody else's sheet shows the dance they equipped. */
  private async playStudentDance(
    tier: RankingPodiumStageStep['tier'],
    dance: AvatarDanceId,
  ): Promise<void> {
    if (!this.avatars.get(tier)?.avatar?.canDance()) return;
    const request = ++this.danceRequest;
    try {
      const clip = await this.loadDance(sanitizeAvatarDance(dance));
      if (!this.destroyed && request === this.danceRequest && this.inspectedTier() === tier) {
        this.scene?.playStepDance(tier, clip);
      }
    } catch {
      // Without its clip the character just stays still beside the sheet.
    }
  }

  /** Saved in the avatar: the ranking publishes it, so everybody sees it on the podium. */
  protected async equipDance(): Promise<void> {
    const id = this.previewDance();
    const step = this.ownStep();
    if (!id || !step) return;
    const { AvatarModularService } =
      await import('../../../harbor/data-access/avatar-modular.service');
    if (this.destroyed) return;
    const avatars = this.injector.get(AvatarModularService);
    await avatars.load();
    const config = avatars.read();
    // Never save the stand-in the podium draws as if the student had picked it.
    if (!config) {
      this.needsCharacter.set(true);
      return;
    }
    avatars.save({ ...config, danceId: id });
    this.needsCharacter.set(false);
    this.previewDance.set(null);
  }

  private cancelDanceRequest(): void {
    this.manualDanceSelected = false;
    this.autoPresentationCancelled = true;
    this.danceRequest++;
    this.danceLoading.set(false);
    this.needsCharacter.set(false);
    this.previewDance.set(null);
  }

  protected toggleTable(): void {
    this.cancelDanceRequest();
    if (this.viewingTable()) this.resetCamera();
    else this.scene?.viewTable();
  }

  protected open(step: RankingPodiumStageStep): void {
    this.cancelDanceRequest();
    if (step.label) this.stepOpened.emit(step.tier);
  }

  /**
   * An avatar on every step somebody holds: the student's own character on theirs and a stand-in
   * character on the others (never another student's own one: the backend does not serve them,
   * RF-RNK-03). A step is asked again only when who holds it changes.
   */
  private syncAvatars(steps: readonly RankingPodiumStageStep[]): void {
    if (!this.scene) return;
    for (const step of steps) {
      const key = step.label
        ? `${step.isMe ? 'me' : 'seed'}:${step.avatarSeed ?? step.label}:${step.celebrationDance ?? ''}:${JSON.stringify(step.celebrationAvatar ?? null)}`
        : '';
      if (this.avatars.get(step.tier)?.key === key) continue;
      this.releaseAvatar(step.tier);
      if (!key || !step.label) continue;
      if (step.isMe) this.ownDanceReady.set(false);
      this.avatars.set(step.tier, { key, avatar: null, loaded: false });
      void this.loadAvatarFor(step.tier, key, {
        own: step.isMe,
        seed: step.avatarSeed ?? step.label,
        tier: step.tier,
        celebrationDance: step.celebrationDance,
        celebrationAvatar: step.celebrationAvatar,
      });
    }
    this.maybePresent();
  }

  private async loadAvatarFor(
    tier: RankingPodiumStageStep['tier'],
    key: string,
    request: {
      own: boolean;
      seed: string;
      tier: RankingPodiumStageStep['tier'];
      celebrationDance?: AvatarDanceId;
      celebrationAvatar?: CelebrationLook | null;
    },
  ): Promise<void> {
    let avatar: PodiumAvatar | null = null;
    try {
      avatar = await this.loadAvatar(request);
    } catch {
      // No avatar: the step keeps a figure.
    }
    const slot = this.avatars.get(tier);
    if (this.destroyed || !this.scene || slot?.key !== key) {
      avatar?.dispose();
      return;
    }
    slot.avatar = avatar;
    slot.loaded = true;
    this.avatarsLoaded.update(count => count + 1);
    if (request.own) this.ownDanceReady.set(!!avatar?.canDance());
    // Without an avatar the step keeps a figure rather than standing empty.
    this.scene.setStepAvatar(tier, avatar ?? 'figure');
    this.maybePresent();
  }

  /** Out of the scene first, then let go: its parts are the avatar service caches. */
  private releaseAvatar(tier: RankingPodiumStageStep['tier']): void {
    const slot = this.avatars.get(tier);
    if (!slot) return;
    this.scene?.setStepAvatar(tier, null);
    slot.avatar?.dispose();
    this.avatars.delete(tier);
  }

  private markSettled(): void {
    if (this.stageSettled()) return;
    this.stageSettled.set(true);
    this.settled.emit();
  }

  private async mountScene(): Promise<void> {
    // A figure that never answers must not keep the spinner up for good.
    this.settleTimer = setTimeout(() => this.markSettled(), STAGE_SETTLE_LIMIT_MS);
    try {
      const scene = await this.createScene(this.stage().nativeElement, this.steps());
      if (this.destroyed) {
        scene.dispose();
        return;
      }
      this.scene = scene;
      scene.setPresentationListener(frame => this.onPresentation(frame));
      scene.setDanceStateListener(available => {
        this.danceAvailable.set(available);
      });
      scene.setTableViewListener(active => this.viewingTable.set(active));
      // The steps may have changed while the scene was loading.
      scene.setSteps(this.steps());
      if (this.inspectedTier()) scene.inspectCharacter(this.inspectedTier());
      scene.setContent(this.content());
      scene.setStepClickListener(tier => {
        const step = this.steps().find(s => s.tier === tier);
        if (step) this.open(step);
      });
      this.sceneState.set('ready');
      this.syncAvatars(this.steps());
      void (scene.ready ?? Promise.resolve())
        .catch(() => undefined)
        .then(() => {
          if (this.destroyed) return;
          this.worldReady.set(true);
          this.maybePresent();
        });
    } catch {
      this.sceneState.set('unavailable');
      this.markSettled();
    }
  }
}
