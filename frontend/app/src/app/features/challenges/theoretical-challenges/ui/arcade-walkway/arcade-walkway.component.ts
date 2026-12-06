import {
  afterNextRender,
  ChangeDetectionStrategy,
  Component,
  computed,
  DestroyRef,
  effect,
  ElementRef,
  inject,
  Injector,
  input,
  output,
  signal,
  untracked,
  viewChild,
} from '@angular/core';

import {
  GenericButton,
  GenericButtonStyle,
  GenericConfirmModal,
  GenericModal,
  GenericRadioGroup,
} from '@2026-p4-fe/ui';

import { OverlayFocusDirective } from '../../../../../core/a11y/overlay-focus.directive';
import { RegionalFormatService } from '../../../../../core/format';
import { I18nPort, TPipe } from '../../../../../core/i18n';
import {
  StatementTextPipe,
  StatementViewComponent,
} from '../statement-view/statement-view.component';
import { RoadmapWorld } from '../../data-access/roadmap-world';
import { StudentQuestion } from '../../data-access/student-attempt.models';
import { QuestionOutcome } from './question-outcome';
import {
  DialogAction,
  dialogActionLabelOf,
  dialogActionsOf,
  isDialogActionOff,
} from './question-dialog-actions';
import {
  clozeBlankResponse,
  responseField,
  withClozeBlank,
} from '../theory-question-answer/theory-question-answer.models';
import {
  ClozePayloadView,
  ClozeSegment,
  MissingWordPayload,
  MissingWordSegment,
  splitClozeSegments,
  splitMissingWordText,
} from '../theory-question-view/theory-question-view.models';
import { StudentPet } from '../../data-access/student-pet';
import { CalculatorPadComponent } from '../arcade-mechanics/calculator-pad/calculator-pad.component';
import { calculatorCasing, MachineSkin, MECHANICS_ART } from '../arcade-mechanics/machine-skin';
import { MechanicSound } from '../../../../../core/services/mechanic-sound';
import { ParchmentPadComponent } from '../arcade-mechanics/parchment-pad/parchment-pad.component';
import { TypewriterPadComponent } from '../arcade-mechanics/typewriter-pad/typewriter-pad.component';
import { SceneArt, SceneCharacter, sceneArt, SceneProps, SpriteSheet } from './arcade-scenes';
import {
  BooleanWords,
  blankAnswerText,
  blankCountOf,
  blankOf,
  Blocked,
  clozeComplete,
  DoorSpot,
  isChosen,
  occupantOf,
  PlankSpot,
  placedPlank,
  savedOrder,
  Spot,
  Station,
  stationOf,
  stopAtBlocked,
  withCollected,
  withDelivery,
  withPlank,
} from './walkway-stations';

/** The highest the hint over the player goes, in cqh, so it stays under the question sign. */
const PROMPT_CEILING = 46;

/** Space before zombie checkpoints, including the latest 15% increase. */
const ZOMBIE_CHECKPOINT_SPACING = 1.15 * 1.15 * 1.15;

/** How long the "sent" mark of a machine stays on screen, in milliseconds. */
const SENT_MARK_MS = 1100;

/** How long a machine stays open after taking an answer, so the "sent" mark is seen over it. */
export const MACHINE_CLOSE_MS = 1000;

/** The machine a spot opens, or null for a spot that is no machine. */
const machineMechanic = (spot: Spot | undefined): 'TYPEWRITER' | 'CALCULATOR' | 'LECTERN' | null =>
  spot?.kind === 'typewriter'
    ? 'TYPEWRITER'
    : spot?.kind === 'calculator'
      ? 'CALCULATOR'
      : spot?.kind === 'lectern'
        ? 'LECTERN'
        : null;
import { LevelLayout, WALKWAY_LAYOUT } from './walkway-layout';
import { layerRenderWindow } from './walkway-render-window';
import {
  buildTerrain,
  Ladder,
  ladderPrompt,
  levelAt,
  onGround,
  stepAutopilot,
  PlayerMode,
  PlayerState,
  stepPlayer,
  Terrain,
} from './walkway-terrain';
import { petArt } from './pet-art';
import { AttemptSettlementStep } from '../../data-access/attempt-settlement.service';
import { AttemptItemsView } from '../../data-access/attempt-summary';
import { ArcadeQuestionDialogComponent } from './arcade-question-dialog.component';
import { ArcadeCoinRainComponent } from './arcade-coin-rain.component';
import { ArcadeDeliverySignComponent, DeliveryPhase } from './arcade-delivery-sign.component';
import { readingSurface } from './scene-reading';
import { ArcadeFinishSignComponent } from './arcade-finish-sign.component';
import { ArcadeTerrainComponent } from './arcade-terrain.component';
import { ArcadeBridgeComponent } from './arcade-bridge.component';
import { optionLetter } from '../theory-question-view/option-letter';
import { ArcadeCarryableComponent } from './arcade-carryable.component';
import { ArcadeChoiceDoorComponent } from './arcade-choice-door.component';
import { ArcadeCyberpunkCheckpointComponent } from './arcade-cyberpunk-checkpoint.component';
import { ArcadeJapanCheckpointComponent } from './arcade-japan-checkpoint.component';
import { ArcadeSnowCheckpointComponent } from './arcade-snow-checkpoint.component';
import { ArcadeLavaCheckpointComponent } from './arcade-lava-checkpoint.component';
import { ArcadeDeskComponent } from './arcade-desk.component';
import {
  ArcadeQuestionSignComponent,
  ArcadeQuestionSignView,
} from './arcade-question-sign.component';
import { IntegrityCaptureDirective } from '../integrity-capture.directive';
import { ArcadeActorComponent } from './arcade-actor.component';
import { ArcadeZombieRescueComponent } from './arcade-zombie-rescue.component';
import { ArcadeDesertFinaleComponent } from './arcade-desert-finale.component';
import { sphinxLayout } from './desert-sphinx';
import { ArcadeCemeteryFinaleComponent } from './arcade-cemetery-finale.component';
import { ArcadeSnowFinaleComponent } from './arcade-snow-finale.component';
import { ArcadePirateFinaleComponent } from './arcade-pirate-finale.component';
import { ArcadeJapanFinaleComponent } from './arcade-japan-finale.component';
import { ArcadeLavaFinaleComponent } from './arcade-lava-finale.component';
import { ArcadeLavaCurtainComponent } from './arcade-lava-curtain.component';
import { ArcadeSpaceFinaleComponent } from './arcade-space-finale.component';
import { cemeteryShoreOffset } from './cemetery-ferryman';
import { ArcadeHudComponent } from './arcade-hud.component';
import { gapColor } from './gap-colors';
import { ArcadePromptComponent } from './arcade-prompt.component';
import { ArcadeSentMarkComponent } from './arcade-sent-mark.component';
import {
  gapOfSpot,
  HOLE_SPAN,
  maxWalkX,
  nearbyCharacter,
  nearbySpotAt,
  nextWalkTarget,
  npcXAt,
  pendingQuestions,
  spanOfSpot,
  spotOffsetsOf,
  spotXAt,
  START_X,
  TALK_RANGE,
  walkwaySlots,
  WalkLayout,
  worldWidthFor,
} from './walkway-path';

export { START_X, TALK_RANGE };

/**
 * Whether the student can go back to a character already answered. It will
 * come from the engine; until that is agreed, the attempt uses `FREE`.
 */
export type WalkwayNavigation = 'FREE' | 'FORWARD_ONLY';

/** One answer given in a dialog. */
export interface WalkwayAnswer {
  itemVersionId: number;
  response: unknown;
}

/** An empty hole of a bridge: the stretch it blocks, and the question whose bridge it is. */
type BlockedHole = Blocked & { question: number };

/** What the player carries over their head, with the word shown on it. */
export type Carried =
  | { kind: 'plank'; question: number; gap: number; option: number; label: string }
  | { kind: 'item'; question: number; left: string; label: string };

/** The least distance between two characters, for a narrow screen. */
export const NPC_SPACING = 420;

/**
 * On a wide screen the distance grows with it: each character is this share of
 * the screen away from the next one, so there is always something to walk.
 */
export const NPC_SPACING_SHARE = 0.6;

/** Where the player stops at an empty hole, as a share of its half-width from the middle: near the edge, in reach. */
const HOLE_REACH_SHARE = 0.6;

/**
 * Speed of the player, in pixels per second: a jog, not a walk. The attempt
 * has a deadline, so getting from one character to the next must never be
 * what takes the time.
 */
export const SPEED = 420;

/**
 * The speeds the student can pick for the player, as multiples of `SPEED`: ×1 is the
 * jog, and the legs keep up with the speed through the jog frame.
 */
export const SPEED_STEPS = [1, 1.25, 1.5, 1.75, 2] as const;

/**
 * Longest an automatic walk takes, in seconds, whatever the distance, so a long walkway never makes
 * the student wait. A walk keeps the speed of `SPEED` when it is already shorter than this. The
 * walk after entering has no limit of its own: a quicker first leg made the player race to the
 * first character and then slow down, so every leg follows the same rule.
 */
const AUTO_LEG_SECONDS = 4;

/** How many frames without moving the automatic walk waits before it places the player at its end. */
const AUTO_STALL_FRAMES = 20;

/**
 * The walk through the exit door when the attempt is delivered: short, because the player already
 * stands at the door.
 */
const EXIT_LEG_SECONDS = 1.2;

/**
 * The stop on each chest or bridge the student answered, so the choice can be seen. The walk to it
 * has no limit of its own: it keeps the speed the student picked, like every other walk, and a
 * far chest (the D) takes longer instead of being run to.
 */
const ANSWER_PAUSE_MS = 500;

/**
 * The closing scene of a delivery: the player goes on through the door (how far past it, in px) and
 * fades into it (how long, in ms) before the result shows.
 */
const DOOR_ENTER_PX = 90;
const DOOR_FADE_MS = 700;

/**
 * The closing scene of a delivery to a mailbox: how long the envelope takes to reach the slot (the
 * same time as the `envelope-fly` animation), and how long the lit slot stays before the result.
 */
const ENVELOPE_MS = 900;
const SLOT_LIT_HOLD_MS = 600;

/** How high over the floor the envelope leaves the player's hands, in cqh. */
const ENVELOPE_HAND_CQH = 14;

/** The localStorage key of the speed the student picked. */
const SPEED_KEY = 'arcade-walkway-speed';

/**
 * How big an art pixel of a desk is, in cqh, in a scene without props: about the size of
 * a pedestal, so the desks stand among the other mechanics as the scene's pixels do.
 */
const DESK_FALLBACK_PIXEL = 0.3;

/** The least distance between two spots of a question: doors, planks, holes (spike). */
export const SPOT_GAP = 130;

/** On a wide screen the spots spread with it, as the characters do. */
export const SPOT_GAP_SHARE = 0.15;

/**
 * How far past each edge of the screen the camera looks when it picks its height, as a share of the
 * screen: it starts dropping or rising a little before the next floor comes into view.
 */
const CAMERA_LOOK_AHEAD_SHARE = 0.25;

/**
 * How much of the lowest floor in view stays on screen, in cqh, when the camera drops
 * to follow the player up: its grass and whoever stands on it, without the fill under it.
 */
const CAMERA_GROUND_MARGIN = 6;

/** Seconds each frame of a sprite stays on screen. */
const FRAME_SECONDS = 0.15;

/** The jog plays the moving sheet faster, so the legs keep up with the speed. */
const JOG_FRAME_SECONDS = 0.07;

/** Keys that walk, by direction. */
const LEFT_KEYS = new Set(['ArrowLeft', 'a', 'A']);
const RIGHT_KEYS = new Set(['ArrowRight', 'd', 'D']);

/** Keys that talk to a character or open the door. */
const TALK_KEYS = new Set(['e', 'E', 'Enter', ' ']);

/** How far a ladder rises over the level it reaches, in levels. */
const LADDER_OVERHANG = 0.4;
const UP_KEYS = new Set(['ArrowUp', 'w', 'W']);
const DOWN_KEYS = new Set(['ArrowDown', 's', 'S']);

/** Speed of the camera on the tour back, in pixels per second: a look at the walkway, not a race. */
const TOUR_SPEED = 520;

/**
 * How far the camera may look left of the start, in px, once the attempt is delivered: the first
 * character stands near the edge of the world, and without this room the camera could not center
 * it, so the sign of the grade and the correction would only show landscape.
 */
export const REVIEW_LEFT_REACH = 520;

/** From this many characters of statement and options a question opens on the wide board. */
const LONG_QUESTION_CHARS = 700;

/** The longest the tour back travels, in seconds: a long walkway moves faster instead of running on. */
const TOUR_MAX_SECONDS = 5;

/** How long the camera stops at each character it reveals on the tour back, in ms. */
const TOUR_PAUSE_MS = 700;

/** The most the stops of the tour back add up to, in ms, however many characters there are. */
const TOUR_PAUSES_MS = 6000;

/** How long the gold of a chest takes to spill, in ms: the CSS animation lasts the same. */
const GOLD_MS = 1400;

/** The mark on a character's bubble once its answer is graded. */
const OUTCOME_MARKS: Readonly<Record<QuestionOutcome, string>> = {
  correct: '✓',
  partial: '½',
  incorrect: '✗',
  penalized: '−',
  pending: '…',
};

/** How each outcome is named for screen readers. */
const OUTCOME_NAMES: Readonly<Record<QuestionOutcome, string>> = {
  correct: 'theoretical.attempt.review.outcome.correct',
  partial: 'theoretical.attempt.review.outcome.partial',
  incorrect: 'theoretical.attempt.review.outcome.incorrect',
  penalized: 'theoretical.attempt.review.outcome.penalized',
  pending: 'theoretical.attempt.review.outcome.pending',
};

/**
 * The arcade attempt (HU74): a 2D walkway. The student walks left and right,
 * talks to one character per question, answers it in a dialog box and walks
 * on; the door at the end submits.
 *
 * The dialog uses the same answer component as the classic mode, so every
 * question type works and the answer saved is exactly the same. Talking never
 * says whether the answer was right: the grade arrives when submitting.
 *
 * The art comes from the scene of the challenge's roadmap world (see `ARCADE_SCENES`):
 * the walkway only knows layers, characters, a player and a door. With
 * `interactive` off the scene is a still picture, for the professor's preview.
 *
 * In the arcade mode walking is the answer for the questions that
 * fit (see `stationOf`): a true or false or a single answer multiple choice
 * puts one door per option after its character, and going through one answers
 * it; a missing word lays its planks on the floor before a drop, one short bridge per gap
 * with a single hole: an empty hole stops the player at its edge,
 * and a plank the player carries there fills it; an ordering lays its elements as scrolls, and the order in
 * which the player picks them up is the answer (the ones left go after, as
 * they lie), with an altar to start over; a matching puts its left elements
 * on the floor as crates, to carry each one to the pedestal of its right
 * element. A short answer, a numeric one and an open answer put a typewriter, a
 * calculator and a lectern on the walkway: using one opens it in front of the scene,
 * with the question on top. A text with blanks (`CLOZE`) lays the spots of each
 * blank in a row, one after the other, and each spot answers its own blank: the question
 * closes when every blank has its answer.
 * The question shows on a sign while the player is near.
 * Nothing says whether it was right; talking to the character still opens
 * the dialog, for whoever cannot or does not want to walk.
 */
@Component({
  selector: 'app-arcade-walkway',
  imports: [
    StatementTextPipe,
    StatementViewComponent,
    GenericButtonStyle,
    GenericButton,
    GenericConfirmModal,
    GenericModal,
    GenericRadioGroup,
    OverlayFocusDirective,
    CalculatorPadComponent,
    TypewriterPadComponent,
    ParchmentPadComponent,
    ArcadeCoinRainComponent,
    ArcadeDeliverySignComponent,
    ArcadeQuestionDialogComponent,
    ArcadeFinishSignComponent,
    ArcadeTerrainComponent,
    ArcadeBridgeComponent,
    ArcadeCarryableComponent,
    ArcadeChoiceDoorComponent,
    ArcadeCyberpunkCheckpointComponent,
    ArcadeJapanCheckpointComponent,
    ArcadeSnowCheckpointComponent,
    ArcadeLavaCheckpointComponent,
    ArcadeDeskComponent,
    ArcadeQuestionSignComponent,
    IntegrityCaptureDirective,
    ArcadeActorComponent,
    ArcadeZombieRescueComponent,
    ArcadeDesertFinaleComponent,
    ArcadeCemeteryFinaleComponent,
    ArcadeSnowFinaleComponent,
    ArcadePirateFinaleComponent,
    ArcadeJapanFinaleComponent,
    ArcadeLavaFinaleComponent,
    ArcadeLavaCurtainComponent,
    ArcadeSpaceFinaleComponent,
    ArcadeHudComponent,
    ArcadePromptComponent,
    ArcadeSentMarkComponent,
    TPipe,
  ],
  templateUrl: './arcade-walkway.component.html',
  styleUrl: './arcade-walkway.component.css',
  host: { '(document:keydown)': 'onDocumentKeyDown($event)' },
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ArcadeWalkwayComponent {
  private readonly regionalFormat = inject(RegionalFormatService);
  private readonly i18n = inject(I18nPort);

  /** How a true or false is worded on the signs, in the active language. */
  private readonly booleanWords = computed((): BooleanWords => {
    this.i18n.lang();
    return { true: this.i18n.t('arcadeWalkway.true'), false: this.i18n.t('arcadeWalkway.false') };
  });
  private readonly injector = inject(Injector);

  private readonly scene = viewChild<ElementRef<HTMLElement>>('scene');
  // `read: ElementRef`: #dialogBox sits on the arcadeQuestionDialog component.
  private readonly dialogBox = viewChild<unknown, ElementRef<HTMLElement>>('dialogBox', {
    read: ElementRef,
  });
  // `read: ElementRef`: #exitBox sits on the arcadeDeliverySign component, whose instance has no nativeElement.
  private readonly exitBox = viewChild<unknown, ElementRef<HTMLElement>>('exitBox', {
    read: ElementRef,
  });
  private readonly finishSign = viewChild<unknown, ElementRef<HTMLElement>>('finishSign', {
    read: ElementRef,
  });
  private readonly calculatorPad = viewChild(CalculatorPadComponent);
  private readonly typewriterPad = viewChild(TypewriterPadComponent);
  private readonly parchmentPad = viewChild(ParchmentPadComponent);

  /** The questions, one character each, in the student's order. */
  readonly questions = input.required<StudentQuestion[]>();

  /** The current answers, by question version. */
  readonly answers = input<Record<number, unknown>>({});

  /** Whether the answers are frozen (submitted or past the deadline). */
  readonly disabled = input(false);

  /**
   * HU102: the page locked the attempt for its closing screen (the time is up with SUBMIT or CLOSE):
   * the door never hands the attempt in from here. Unlike `disabled`, it is not set by a delivery the
   * backend still takes after the deadline (MARK_LATE).
   */
  readonly deliveryClosed = input(false);

  /** Whether the attempt was already submitted, to show the door open. */
  readonly submitted = input(false);

  /**
   * How each question went, by question version, once the attempt is graded.
   * Null until then: nothing is revealed before the grade.
   */
  readonly outcomes = input<Readonly<Record<number, QuestionOutcome>> | null>(null);

  /**
   * Whether the professor shows the correction. When not, the walkway shows no mark of right or
   * wrong, no score and no way to the answers; the grade and the reward still show.
   */
  readonly correctionVisible = input(true);

  /**
   * Whether the submitted answers can be read with the correction withheld (an attempt that did
   * not pass): the review then shows each answer without saying how it went.
   */
  readonly submittedAnswersVisible = input(false);

  /**
   * The key of each question by its version, once the attempt is graded in full: the review marks
   * the right options with it. Empty while a professor still owes a grade.
   */
  readonly keys = input<Readonly<Record<number, unknown>> | null>(null);

  /** Whether characters already talked to can be answered again. */
  readonly navigation = input<WalkwayNavigation>('FREE');

  /**
   * In `FORWARD_ONLY`, the indexes of the questions already fixed before this walkway was
   * created (the page keeps them when the student leaves the arcade and comes back). They
   * stay locked, and their confirmation is not emitted again. Ignored in `FREE`.
   */
  readonly lockedQuestions = input<ReadonlySet<number>>(new Set());

  /** Off for the professor's preview: a still picture, without controls. */
  readonly interactive = input(true);

  /**
   * The player walks by itself, from character to character, and the student only answers in the
   * dialog each one opens: no arrows, no E, no touch pad, no stepping on the doors or the bridge.
   */
  readonly autopilot = input(false);

  /** How the line is drawn on screen: flat by default. Only the drawing goes through it. */
  readonly levelLayout = input<LevelLayout>(WALKWAY_LAYOUT);

  /** The challenge's roadmap world, which gives the scene; none is the meadow. */
  readonly world = input<RoadmapWorld | null | undefined>(null);

  /** The art of the world's scene. */
  /**
   * A scene to draw instead of the world's one: a scene being made, or a fixed one for the
   * tests, which must not change when a world gets new art. Null draws the world's scene.
   */
  readonly sceneOverride = input<SceneArt | null>(null);
  readonly piratePixelPreview = input(true);

  readonly art = computed(() => this.sceneOverride() ?? sceneArt(this.world()));

  /** The paper and ink a text to read is drawn with: the scene's colors, checked for contrast. */
  readonly reading = computed(() => readingSurface(this.art().sign));

  /** The student's pet, which plays them instead of the scene's character (roadmap). */
  readonly pet = input<StudentPet | null>(null);

  /** The player's sprites: the pet when it is drawn, else the scene's character. */
  readonly player = computed(() => petArt(this.pet()) ?? this.art().player);

  /** The pet and the scene's character are each sized to the scene's pixels. */
  readonly playerSize = computed(() =>
    petArt(this.pet()) ? this.art().petSize : this.art().spriteSize,
  );

  /** Empty rows under the feet of the pet's 48 px frame; the scene's characters stand on their last row. */
  readonly playerGround = computed(() => petArt(this.pet())?.ground ?? 0);

  /** How each question is answered by walking, or null for the ones answered in the dialog. */
  readonly stations = computed(() => {
    const words = this.booleanWords();
    return this.questions().map(question =>
      this.autopilot() && question.type === 'CLOZE'
        ? { mechanic: 'CLOZE' as const, spots: [] }
        : stationOf(question, words),
    );
  });

  protected hasScenicCheckpoint(): boolean {
    return [
      'DESERT',
      'CEMETERY',
      'ZOMBIE',
      'SPACE',
      'PIRATE_ISLAND',
      'JAPAN',
      'CYBERPUNK',
      'SNOW',
      'LAVA',
    ].includes(this.art().key);
  }

  protected isClozeCheckpoint(index: number): boolean {
    return this.autopilot() && this.questions()[index]?.type === 'CLOZE';
  }

  /** A scenic question with no door or ordering altar needs its own visible checkpoint. */
  protected needsDesertCheckpoint(index: number): boolean {
    if (this.hasIndependentCheckpoint()) return true;
    return !(this.stations()[index]?.spots ?? []).some(
      spot => spot.kind === 'door' || (spot.kind === 'altar' && this.art().key !== 'PIRATE_ISLAND'),
    );
  }

  protected hasIndependentCheckpoint(): boolean {
    return ['JAPAN', 'CYBERPUNK', 'SNOW', 'LAVA'].includes(this.art().key);
  }

  /** Place the visual checkpoint after the question's last existing object. */
  protected desertCheckpointX(index: number): number {
    if (this.art().key === 'JAPAN') {
      return this.npcX(index) + (this.layout().spotOffsets?.[index]?.at(-1) ?? 0);
    }
    const spots = this.stations()[index]?.spots ?? [];
    const last = spots.length - 1;
    const clearance = last >= 0 ? spanOfSpot(spots[last]) / 2 + 0.8 : 1;
    const extraSpace = this.art().key === 'ZOMBIE' ? ZOMBIE_CHECKPOINT_SPACING : 1;
    return (
      (last >= 0 ? this.spotX(index, last) : this.npcX(index)) +
      this.spotGap() * clearance * extraSpace
    );
  }

  /** What the player carries: a plank to a hole of its bridge, or an object to a pedestal. */
  readonly carried = signal<Carried | null>(null);

  /** Objects physically placed or collected so far while the player acts out a saved answer. */
  private readonly answerReplay = signal<{
    question: number;
    response: unknown;
    collected: readonly string[];
  } | null>(null);

  /** The physical scene before edits in the dialog; draft changes must not move its objects. */
  private readonly dialogScene = signal<{
    question: number;
    response: unknown;
    collected: readonly string[];
  } | null>(null);

  /** The student answered a question in a dialog, through a door or on a bridge. */
  readonly answer = output<WalkwayAnswer>();

  /**
   * In `FORWARD_ONLY`, the index of a question whose answer is now fixed: the walkway locked it
   * (a door, a bridge, the order, a dialog or a machine). Emitted once per question.
   */
  readonly committed = output<number>();

  /** The grade already formatted for the sign, such as `60,00 / 100`; null while it is not known. */
  readonly gradeLabel = input<string | null>(null);

  /** What the delivery changed in the account: the sign tells it and, with coins, they rain. */
  readonly reward = input<AttemptSettlementStep | null>(null);

  /** The items the attempt consumed, for the sign: what the classic summary says too. */
  readonly items = input<AttemptItemsView | null>(null);

  /** The summary of the items is still being read. */
  readonly itemsLoading = input(false);

  /** The coins won, once the sign is up: they drive the rain over the scene. Only a pass rains. */
  protected readonly rainCoins = computed(() => {
    const step = this.reward();
    if (!this.tourDone() || step?.kind !== 'settled' || !step.passed) {
      return 0;
    }
    if (step.coinsStatus === 'UNKNOWN' || step.coinsStatus === 'PENDING') {
      return 0;
    }
    return step.coins !== null && step.coins !== undefined && step.coins > 0 ? step.coins : 0;
  });

  /**
   * Whether the attempt waits for the professor to grade some answers: the tour still shows
   * what was corrected, the open answers keep their `…`, and the sign says what is left.
   */
  readonly awaitingReview = input(false);

  /** Whether the attempt's course is known: the sign then leads back to it, else it leads home. */
  readonly hasCourse = input(false);

  /** The student asked to leave the delivered attempt, from the sign at the end of the tour. */
  readonly leave = output<void>();

  /** Pregunta visible en el panel de respuestas; nulo cuando está cerrado. */
  readonly reviewIndex = signal<number | null>(null);

  /** Preguntas cuyo cofre ya tiró su oro: sale una sola vez por pregunta, aunque se cambie la elección. */
  private readonly goldSpent = new Set<number>();
  private goldTimers: ReturnType<typeof setTimeout>[] = [];

  /** Preguntas cuyo cofre está tirando oro ahora mismo. */
  readonly goldPlaying = signal<ReadonlySet<number>>(new Set());

  /**
   * Cómo reacciona el jugador al resultado, una vez que el recorrido terminó: festeja si todo lo
   * corregido está bien y se sacude si todo está mal. Con resultados mezclados, o mientras algo
   * espera al profesor, no reacciona: lo dicen los personajes uno por uno.
   */
  readonly playerReaction = computed<'cheer' | 'shake' | null>(() => {
    const graded = Object.values(this.outcomes() ?? {}).filter(outcome => outcome !== 'pending');
    if (!this.tourDone() || graded.length === 0) {
      return null;
    }
    if (graded.every(outcome => outcome === 'correct')) {
      return 'cheer';
    }
    return graded.every(outcome => outcome === 'incorrect' || outcome === 'penalized')
      ? 'shake'
      : null;
  });

  /** Cofre cuyo selector está abierto; abrirlo no guarda una respuesta. */
  readonly choiceIndex = signal<number | null>(null);
  readonly choiceValue = signal<string | undefined>(undefined);

  readonly choiceView = computed(() => {
    const index = this.choiceIndex();
    if (index === null) return null;
    const spot = this.stations()[index]?.spots[0];
    return spot?.kind === 'door' && spot.options
      ? {
          index,
          options: spot.options.map((option, position) => ({
            value: String(position),
            label: `${option.letter}. ${option.label}`,
          })),
        }
      : null;
  });

  /** El estado de la pregunta que se revisa; la respuesta y las marcas las dibuja el mismo cartel. */
  readonly reviewView = computed(() => {
    const index = this.reviewIndex();
    if (index === null) return null;
    const question = this.questions()[index];
    if (!question) return null;
    this.i18n.lang();
    const outcome = this.outcomes()?.[question.itemVersionId] ?? 'pending';
    const answered = this.isAnswered(question.itemVersionId);
    return {
      index,
      status: this.i18n.t(
        this.emptySubmission() || (!this.correctionVisible() && !answered)
          ? 'theoretical.attempt.review.noAnswer'
          : this.correctionVisible()
            ? OUTCOME_NAMES[outcome]
            : 'theoretical.attempt.review.yourAnswer',
      ),
    };
  });

  /** The student confirmed at the door: the page submits. */
  readonly exit = output<void>();

  /** Where the page's delivery stands, so the sign of the door can follow it to the tick. */
  readonly delivery = input<'idle' | 'confirm' | 'sending' | 'sent'>('idle');

  /** The student pressed "Ver resultado" on the sign of a delivery that arrived. */
  readonly seeResult = output<void>();

  /** The student pressed "Ver resumen" on the final sign: the page shows the summary below. */
  readonly summary = output<void>();

  /** The step the delivery sign shows: the question at the door, then the page's delivery. */
  readonly deliveryPhase = computed<DeliveryPhase | null>(() => {
    if (this.rescueActive() || (this.art().key === 'LAVA' && this.tourDone())) return null;
    if (!this.autopilot()) {
      return null;
    }
    if (this.confirmingExit()) {
      return 'confirm';
    }
    const step = this.delivery();
    return step === 'sending' || step === 'sent' ? step : null;
  });

  /**
   * The question the walkway opens at, from 0: the one the student was on in the other view, so
   * switching views keeps the place. Read once, when the scene is laid out.
   */
  readonly startIndex = input(0);

  /** The question the player has reached, from 0: the last character they walked up to. */
  readonly current = output<number>();

  /** The scrolls picked up here for each order question, in order (see `collectedOf`). */
  private readonly collected = signal<Record<number, readonly string[]>>({});

  /** Where the player stands, in world pixels. */
  readonly playerX = signal(START_X);

  /** -1 walking left, 1 walking right, 0 standing. */
  readonly direction = signal(0);

  /** Whether the player looks to the left. */
  readonly facingLeft = signal(false);

  /** The height of the player, in levels of the walkway: 0 is the ground. */
  readonly playerLevel = signal(0);

  /** Walking, climbing a ladder or falling down an edge. */
  readonly playerMode = signal<PlayerMode>('walk');

  /** The index of the ladder the player is climbing, or null. */
  readonly playerLadder = signal<number | null>(null);

  /** -1 going down, 1 going up, 0 not climbing: the arrow keys held. */
  readonly climb = signal<-1 | 0 | 1>(0);

  /** The character whose dialog is open, or null. */
  readonly openIndex = signal<number | null>(null);

  /** The question whose typewriter or calculator is open in front of the scene, or null. */
  readonly machineIndex = signal<number | null>(null);

  /** Whether the machine that just took an answer is about to close, so a second send is ignored. */
  private readonly machineClosing = signal(false);

  private machineTimer: ReturnType<typeof setTimeout> | undefined;

  /** The spot of that machine, from 0: in a `CLOZE`, its blank is the one the machine answers. */
  readonly machineSpot = signal<number | null>(null);

  /** Whether the screen is touch: only then the on-screen arrows exist, and the rest of the time they are inert. */
  readonly touchControls = signal(
    typeof window !== 'undefined' &&
      typeof window.matchMedia === 'function' &&
      window.matchMedia('(pointer: coarse)').matches,
  );

  /** Whether the "sent" mark of a machine is showing: it lasts a moment after "Entregar" or Enter. */
  readonly sentMark = signal(false);

  private sentTimer: ReturnType<typeof setTimeout> | undefined;

  private readonly sound = inject(MechanicSound);

  /** Whether the machines make sound: the choice the student keeps in the overlay's button. */
  readonly soundOn = this.sound.enabled;

  /** The case of the machines in this world: the classic one unless the scene sets its own. */
  readonly machineSkin = computed<MachineSkin>(() => this.art().machineSkin ?? 'classic');

  /**
   * The machine open in front of the scene: its question, what it types, and whether
   * the answer is frozen (the question is answered and the walk does not change it).
   */
  readonly openMachine = computed(() => {
    const index = this.machineIndex();
    const question = index === null ? undefined : this.questions().at(index);
    const spotIndex = this.machineSpot();
    const spot = index === null ? undefined : this.stations()[index]?.spots[spotIndex ?? -1];
    const mechanic = machineMechanic(spot) ?? (index === null ? null : this.wholeMachine(index));
    if (index === null || !question || mechanic === null) {
      return null;
    }
    // A blank of a CLOZE shows its own answer; the machine of a whole question shows the answer.
    const gap = blankOf(spot) ?? null;
    const response = this.answers()[question.itemVersionId];
    const own = gap === null ? response : clozeBlankResponse(response, gap);
    const value =
      mechanic === 'CALCULATOR' ? responseField(own, 'value') : responseField(own, 'answer');
    return {
      index,
      question,
      mechanic,
      gap,
      locked: this.machineLocked(index),
      value: typeof value === 'number' || typeof value === 'string' ? String(value) : null,
    };
  });

  /**
   * The picture of a desk with its machine, in the scene's case; the `-done` one once answered.
   * @param kind the machine
   * @param answered whether the question has an answer
   * @returns its CSS `url(...)`
   */
  deskArt(kind: 'typewriter' | 'calculator', answered: boolean): string {
    const folder =
      kind === 'typewriter' ? this.machineSkin() : calculatorCasing(this.machineSkin());
    const file = kind === 'typewriter' ? 'desk-typewriter' : 'desk-calculator';
    return `url(${MECHANICS_ART}/desk/${folder}/${file}${answered ? '-done' : ''}.png)`;
  }

  /**
   * The picture of a lectern in the scene's case; the `-answered` one, sealed, once answered.
   * @param answered whether the question has an answer
   * @returns its CSS `url(...)`
   */
  lecternArt(answered: boolean): string {
    return `url(${MECHANICS_ART}/lectern/${this.machineSkin()}/lectern${answered ? '-answered' : ''}.png)`;
  }

  /**
   * How big a pixel of the desks is, in cqh: the scene's pixel when it has props, so the
   * desks match the other mechanics, and a fixed size for a scene without them.
   */
  readonly deskPixel = computed(() => this.art().props?.pixel ?? DESK_FALLBACK_PIXEL);

  /** Whether the door is asking to confirm the submission. */
  readonly confirmingExit = signal(false);

  /**
   * The autopilot stopped at the door after "Seguir jugando" with no question left to go back to
   * (one question, or the rest fixed in `FORWARD_ONLY`): E, Enter or Space ask again.
   */
  readonly waitingAtDoor = signal(false);

  /**
   * After "Seguir jugando" with nothing left to answer, the player stands at the station of the last
   * question and waits there, with no dialog: E, Enter or Space walk to the door and ask again.
   */
  readonly standingAtLast = signal(false);

  /** The camera position during the tour back, in px; null when there is no tour. */
  readonly tourX = signal<number | null>(null);

  /** Whether the tour back is over: from then on every outcome is revealed. */
  readonly tourDone = signal(false);
  readonly emptySubmission = signal(false);

  /** How many questions were answered right: the partial ones do not count. */
  readonly correctCount = computed(() => {
    const outcomes = this.outcomes();
    if (!outcomes) {
      return 0;
    }
    return this.questions().filter(question => outcomes[question.itemVersionId] === 'correct')
      .length;
  });

  /** How many questions still wait for the professor's grade, once the attempt has outcomes. */
  readonly reviewPendingCount = computed(() => {
    const outcomes = this.outcomes();
    return outcomes
      ? this.questions().filter(question => outcomes[question.itemVersionId] === 'pending').length
      : 0;
  });

  /** The questions the sign counts its score over: all of them, but the ones not graded yet. */
  readonly signTotal = computed(() =>
    this.awaitingReview()
      ? this.questions().length - this.reviewPendingCount()
      : this.questions().length,
  );

  /**
   * A picture of the scene's sign art, as a CSS url.
   * @param part the board or the title ribbon
   * @returns the url, or null when the scene's sign is drawn in colors only
   */
  signArt(
    part: 'board' | 'ribbon' | 'question' | 'questionRibbon' | 'resultsBoard' | 'resultsRibbon',
  ): string | null {
    const art = this.art().sign.art;
    const ribbon = part === 'questionRibbon' || part === 'resultsRibbon';
    return art ? `url(${art[part] ?? (ribbon ? art.ribbon : art.board)})` : null;
  }

  /** Whether the camera stays at the start after the tour, until the player walks again. */
  private readonly tourHold = signal(false);

  /** Whether a box is open or the tour runs, so the player stands still. */
  readonly busy = computed(
    () =>
      this.openIndex() !== null ||
      this.machineIndex() !== null ||
      this.choiceIndex() !== null ||
      this.confirmingExit() ||
      this.rescuePending() ||
      this.rescueActive() ||
      this.answerReplay() !== null ||
      this.tourX() !== null,
  );

  /** Index in `SPEED_STEPS` of the speed the student picked for the player: ×1 unless saved. */
  readonly speedStep = signal(this.readSavedSpeedStep());

  /** How many times the normal speed the player walks at. */
  readonly speedFactor = computed(() => SPEED_STEPS[this.speedStep()]);

  /** The speed on the button, with a decimal comma, such as `×1,25`. */
  readonly speedLabel = computed(() => `×${this.regionalFormat.number(this.speedFactor())}`);

  /** Frame time of the jog, for the template: the legs keep up with the speed. */
  readonly jogFrameSeconds = computed(() => JOG_FRAME_SECONDS / this.speedFactor());

  /** Characters whose dialog was already closed. */
  readonly visited = signal<ReadonlySet<number>>(new Set());

  /**
   * The questions that cannot be answered again: in `FORWARD_ONLY`, the ones closed here and the
   * ones locked before; in `FREE`, only the ones closed here (the walk ignores the locks).
   */
  readonly fixedQuestions = computed<ReadonlySet<number>>(() =>
    this.navigation() === 'FORWARD_ONLY'
      ? new Set([...this.visited(), ...this.lockedQuestions()])
      : this.visited(),
  );

  /** The visible width of the scene, to move the camera. */
  protected readonly viewportWidth = signal(640);

  /** The visible height of the scene, to size the ship. */
  readonly viewportHeight = signal(360);

  /** Distance between two characters: a share of the screen, never less than the minimum. */
  readonly spacing = computed(() =>
    Math.max(NPC_SPACING, Math.round(this.viewportWidth() * NPC_SPACING_SHARE)),
  );

  /** Distance between two spots of a question (doors, planks, holes), and from its character to the first one. */
  readonly spotGap = computed(() =>
    Math.max(SPOT_GAP, Math.round(this.viewportWidth() * SPOT_GAP_SHARE)),
  );

  /** Half the width of a hole, in px: stopped at its edge, the player is still in reach of it. */
  readonly holeHalf = computed(() => Math.min(TALK_RANGE, this.spotGap() / 2) * HOLE_REACH_SHARE);

  /** The empty holes of the bridges, as stretches the player cannot enter, each with its question. */
  readonly blocked = computed<BlockedHole[]>(() =>
    this.stations().flatMap((station, question) =>
      (station?.spots ?? []).flatMap((spot, k): BlockedHole[] => {
        // A locked bridge takes no more planks: blocking it would leave the student stuck.
        if (
          spot.kind !== 'hole' ||
          this.plankIn(question, spot.gap) !== null ||
          this.isLocked(question)
        ) {
          return [];
        }
        const x = this.spotX(question, k);
        return [{ question, from: x - this.holeHalf(), to: x + this.holeHalf() }];
      }),
    ),
  );

  /** The fixed positions of the walkway: the characters, the door and the spots. */
  /**
   * How far from a character the player stands to talk to it: side by side, the sprites apart.
   * It follows the rendered size because the sprites grow with the height of the scene and the
   * world pixels do not, so a fixed distance would put one on top of the other.
   */
  readonly talkDistance = computed(() =>
    Math.max(
      TALK_RANGE * 0.75,
      // The sprites are much narrower than tall, so half of both heights left a wide gap: this
      // keeps them side by side, close, and still far from overlapping.
      ((this.playerSize() + this.art().spriteSize) * this.viewportHeight()) / 260 + 12,
    ),
  );

  /** How close the player has to be to talk: the standing distance with some room to spare. */
  readonly talkReach = computed(() => Math.max(TALK_RANGE, this.talkDistance() + 20));

  private readonly layout = computed<WalkLayout>(() => {
    const spotCounts = this.stations().map(station => station?.spots.length ?? 0);
    // A hole takes the room of a whole bridge, so the planks of the next gap lie past its end.
    const spotOffsets = this.stations().map((station, index) => {
      const spots = station?.spots ?? [];
      const offsets = spotOffsetsOf(spots.map(spanOfSpot), this.spotGap());
      if (this.art().key === 'ZOMBIE') {
        const checkpoint = spots.findIndex(spot => spot.kind === 'door' || spot.kind === 'altar');
        if (checkpoint >= 0) {
          for (let i = checkpoint; i < offsets.length; i++) {
            offsets[i] += this.spotGap() * (ZOMBIE_CHECKPOINT_SPACING - 1);
          }
        }
      }
      if (
        (this.hasScenicCheckpoint() || this.isClozeCheckpoint(index)) &&
        this.needsDesertCheckpoint(index)
      ) {
        const last = spots.length - 1;
        const extraSpace = this.art().key === 'ZOMBIE' ? ZOMBIE_CHECKPOINT_SPACING : 1;
        offsets.push(
          (offsets[last] ?? 0) +
            this.spotGap() * (last >= 0 ? spanOfSpot(spots[last]) / 2 + 0.8 : 1) * extraSpace,
        );
      }
      return offsets;
    });
    if (this.art().key === 'JAPAN') {
      // The village artwork repeats every 353 × 180 scene pixels. Its building-free gap
      // is centered at x=166; the 38cqh shrine fits between the pagoda and the house.
      const height = this.viewportHeight();
      const period = (height * 353) / 180;
      const gapCenter = (height * 166) / 180;
      let npc = START_X + this.spacing();
      spotOffsets.forEach(offsets => {
        const last = offsets.length - 1;
        const minimum = npc + (offsets[last] ?? 0);
        const cycle = Math.ceil((minimum - gapCenter) / period);
        offsets[last] = gapCenter + cycle * period - npc;
        npc += this.spacing() + offsets[last];
      });
    }
    return {
      slots: walkwaySlots(this.spacing(), this.spotGap(), spotCounts, spotOffsets),
      spotGap: this.spotGap(),
      spotCounts,
      spotOffsets,
      reach: this.talkReach(),
      // One pixel of margin: the player stands exactly there and that character is not ahead.
      stand: this.talkDistance() + 1,
    };
  });

  /** How wide the stretch of bridge of a hole is, in px. */
  readonly bridgeWidth = computed(() => this.spotGap() * HOLE_SPAN);

  /** Where the door is: one spacing after the last character (and its spots). */
  readonly doorX = computed(() => this.npcX(this.questions().length));

  /** The finale's size on screen, in px: its share of the scene height. */
  readonly finalePx = computed(() => {
    const finale = this.art().finale;
    return finale ? (finale.size * this.viewportHeight()) / 100 : 0;
  });

  /** Where the ship's deck starts, in px: the helm stands at the door. Null without a ship. */
  readonly pirateShoreX = computed(
    () => this.doorX() + Math.max(48, Math.min(this.viewportWidth(), this.viewportHeight()) * 0.16),
  );

  readonly exitStandX = computed(() => {
    if (this.art().key === 'DESERT') {
      const { standX } = sphinxLayout(
        this.viewportWidth(),
        this.viewportHeight(),
        (this.playerSize() * this.viewportHeight()) / 100,
      );
      return this.doorX() + standX;
    }
    return this.art().key === 'PIRATE_ISLAND'
      ? this.doorX() - Math.min(this.talkDistance(), this.viewportWidth() * 0.18)
      : this.doorX();
  });

  readonly deckFrom = computed<number | null>(() => {
    if (this.art().key === 'PIRATE_ISLAND') return this.pirateShoreX();
    const finale = this.art().finale;
    if (!finale) {
      return null;
    }
    return this.doorX() - finale.helmAt * this.finalePx() + finale.deckFrom * this.finalePx();
  });

  /** The heights of the walkway: its platforms, its ladders and the ship's deck, if any. */
  readonly terrain = computed<Terrain>(() => {
    const stations = this.stations();
    return buildTerrain({
      startX: START_X,
      questions: this.questions().map((_, index) => {
        const spots = stations[index]?.spots.length ?? 0;
        return {
          npcX: this.npcX(index),
          lastX:
            this.hasScenicCheckpoint() && this.needsDesertCheckpoint(index)
              ? this.desertCheckpointX(index)
              : spots > 0
                ? this.spotX(index, spots - 1)
                : this.npcX(index),
        };
      }),
      doorX: this.doorX(),
      pattern: this.art().terrain?.pattern ?? [],
      deckFrom: this.deckFrom(),
      deckLevel: this.art().finale?.deckLevel ?? 0,
      ladderInset: this.ladderPx() / 2,
    });
  });

  /** The width of a ladder on screen, in px: it stands against its wall, never inside it. */
  readonly ladderPx = computed(() => {
    const ladder = this.art().terrain?.ladderWidth ?? 0;
    return (this.pixels(ladder) * this.viewportHeight()) / 100;
  });

  /** Where the player is, as the walkway's rules see it. */
  readonly playerState = computed<PlayerState>(() => ({
    x: this.playerX(),
    level: this.playerLevel(),
    mode: this.playerMode(),
    ladder: this.playerLadder(),
  }));

  /** Whether the player stands on the walkway, so they can talk, use a spot or submit. */
  readonly grounded = computed(() => onGround(this.terrain(), this.playerState()));

  /** The height of one level of the walkway, in cqh; 0 in a scene without a terrain. */
  readonly levelStep = computed(() => this.art().terrain?.levelStep ?? 0);

  /**
   * The stretches above the ground, clipped to the world, to draw as platforms.
   * The ship's deck is not one: the ship is drawn there.
   */
  readonly platforms = computed(() => {
    const world = this.worldWidth();
    const deck = this.deckFrom();
    return this.terrain()
      .segments.filter(segment => segment.level > 0 && segment.from !== deck)
      .map(segment => {
        const left = Math.max(segment.from, 0);
        return {
          left,
          width: Math.min(segment.to, world) - left,
          height: segment.level * this.levelStep(),
        };
      })
      .filter(platform => platform.width > 0);
  });

  /** The finale, with where its picture starts and where its dock and deck start, in px. Null without one. */
  readonly finaleView = computed(() => {
    const finale = this.art().finale;
    const deckFrom = this.deckFrom();
    if (!finale || deckFrom === null) {
      return null;
    }
    // The dock is the ground that ends where the deck starts.
    const dock = this.terrain().segments.find(segment => segment.to === deckFrom)?.from ?? deckFrom;
    return { finale, left: this.doorX() - finale.helmAt * this.finalePx(), dock, deckFrom };
  });

  /** What fills the drops of the scene, or null for the dark gradient. */
  readonly pitArt = computed(() => this.art().terrain?.pit ?? null);

  /**
   * Every place the player can stand at on purpose: the start, each character,
   * each spot and the exit. A hole also has its edges, where the player stops
   * at it, so a resize keeps a player at the edge of an empty hole at that edge.
   */
  private readonly anchors = computed(() => [
    START_X,
    ...this.stations().flatMap((station, i) => [
      this.npcX(i),
      ...(station?.spots ?? []).flatMap((spot, k) => {
        const x = this.spotX(i, k);
        return spot.kind === 'hole' ? [x - this.holeHalf(), x, x + this.holeHalf()] : [x];
      }),
    ]),
    this.doorX(),
  ]);

  /** The spot the player stands at, if any: the nearest one in reach. */
  readonly nearbySpot = computed<{ question: number; spot: number } | null>(() =>
    nearbySpotAt(this.layout(), this.playerX(), this.grounded(), x => this.atPlayerLevel(x)),
  );

  /** The last character the player walked up to, from 0: the question they are on. */
  private readonly reachedQuestion = computed(() => {
    const x = this.playerX();
    let reached = 0;
    this.questions().forEach((_question, i) => {
      if (this.npcX(i) - this.talkReach() <= x) {
        reached = i;
      }
    });
    return reached;
  });

  /** The gap of the plank or hole the player stands at, to light it on the sign. */
  readonly nearbyGap = computed(() => {
    const near = this.nearbySpot();
    return gapOfSpot(near && this.stations()[near.question]?.spots[near.spot]);
  });

  /**
   * The station whose spots the player is among, from 0, or -1 when they are away from all. A
   * station with no spots (a machine for the whole question) reaches only up to its character.
   */
  private readonly stationInReach = computed(() => {
    const x = this.playerX();
    return this.stations().findIndex((station, i) => {
      if (station === null || x < this.npcX(i) - this.talkReach()) {
        return false;
      }
      const last = station.spots.length - 1;
      const reachEnd =
        last < 0
          ? this.npcX(i) + this.talkReach()
          : this.spotX(i, last) + (this.spotGap() * spanOfSpot(station.spots[last])) / 2;
      return x <= reachEnd;
    });
  });

  /**
   * The question the student asked about by talking to its character (E), from 0, or null. Its
   * sign shows only then: coming near the doors shows nothing, so the question is never twice
   * on screen. It closes when the player walks away from the station.
   */
  readonly signIndex = signal<number | null>(null);

  /** The question of the sign over the scene: the one the student talked to, while in reach. */
  readonly sign = computed<(Station & { index: number; question: StudentQuestion }) | null>(() => {
    const index = this.signIndex();
    const station = index === null ? null : this.stations()[index];
    return index === null || !station || index !== this.stationInReach()
      ? null
      : { ...station, index, question: this.questions()[index] };
  });

  /** The question sign's display data; interaction state and answer calculations stay here. */
  readonly questionSignView = computed<ArcadeQuestionSignView | null>(() => {
    const station = this.sign();
    if (!station) {
      return null;
    }
    const { index, question, mechanic, spots } = station;
    if (mechanic === 'DOORS') {
      return {
        index,
        statement: question.statement,
        content: {
          kind: 'choices',
          entries: spots.flatMap((spot, spotIndex) =>
            spot.kind === 'door'
              ? (spot.options ?? [spot]).map(option => ({
                  letter: option.letter,
                  label: option.label,
                  near: this.isNear(index, spotIndex),
                  chosen:
                    JSON.stringify(option.response) ===
                    JSON.stringify(this.answers()[question.itemVersionId]),
                }))
              : [],
          ),
        },
      };
    }
    if (mechanic === 'DELIVERY') {
      return {
        index,
        statement: question.statement,
        content: {
          kind: 'delivery',
          items: spots.flatMap((spot, k) =>
            spot.kind === 'item' ? [{ letter: this.propCode(index, k), label: spot.left }] : [],
          ),
          entries: spots.flatMap((spot, spotIndex) =>
            spot.kind === 'pedestal'
              ? [
                  {
                    letter: spot.letter,
                    label: spot.right,
                    carried: this.occupant(index, spot.right) ?? '___',
                    near: this.isNear(index, spotIndex),
                    chosen: this.occupant(index, spot.right) !== null,
                  },
                ]
              : [],
          ),
        },
      };
    }
    if (mechanic === 'SCROLLS') {
      return {
        index,
        statement: question.statement,
        content: {
          kind: 'order',
          entries: this.scrollOrder(index).map(entry => ({
            ...entry,
            letter: optionLetter(this.orderItems(index).indexOf(entry.item)),
          })),
        },
      };
    }
    if (mechanic === 'BRIDGE') {
      return {
        index,
        statement: question.statement,
        content: {
          kind: 'bridge',
          choices: spots.flatMap((spot, k) =>
            spot.kind === 'plank'
              ? [{ gap: spot.gap + 1, letter: this.propCode(index, k), label: spot.label }]
              : [],
          ),
          segments: this.bridgeText(question).map((segment, gapIndex) => ({
            before: segment.textBefore,
            gap: segment.gap ? `${gapIndex + 1}: ${this.plankIn(index, gapIndex) ?? '___'}` : null,
            near: this.nearbyGap() === gapIndex,
            color: gapColor(gapIndex + 1),
          })),
        },
      };
    }
    return {
      index,
      statement: question.statement,
      content: {
        kind: 'cloze',
        segments: this.clozeSegments(question).map(segment => ({
          before: segment.textBefore,
          gap:
            segment.blankIndex === undefined
              ? null
              : (this.blankText(index, segment.blankIndex, segment.blank) ?? '___'),
          near: segment.blankIndex !== undefined && this.nearBlank(index, segment.blankIndex),
        })),
        choices: this.blankChoices(index, question, spots),
      },
    };
  });

  /**
   * The answers the doors of the blank the player stands at give, so each letter says what it
   * answers. Nothing for a blank that is answered at a machine, or when no blank is near.
   * @param index the question, from 0
   * @param question the question
   * @param spots the spots of its station
   * @returns the doors of that blank, with their letter and answer
   */
  private blankChoices(
    index: number,
    question: StudentQuestion,
    spots: readonly Spot[],
  ): readonly { letter: string; label: string; near: boolean; chosen: boolean }[] {
    const near = this.nearbySpot();
    const gap = near?.question === index ? blankOf(spots[near.spot]) : undefined;
    if (gap === undefined) {
      return [];
    }
    return spots.flatMap((spot, spotIndex) =>
      spot.kind === 'door' && spot.gap === gap
        ? [
            {
              letter: spot.letter,
              label: spot.label,
              near: this.isNear(index, spotIndex),
              chosen: this.isChosen(spot, this.answers()[question.itemVersionId]),
            },
          ]
        : [],
    );
  }

  readonly worldWidth = computed(() =>
    ['DESERT', 'CEMETERY', 'SNOW', 'JAPAN', 'LAVA', 'PIRATE_ISLAND'].includes(this.art().key)
      ? Math.max(worldWidthFor(this.doorX()), this.doorX() + this.viewportWidth() * 0.72)
      : worldWidthFor(this.doorX()),
  );

  /** The camera follows the player, a third into the screen, inside the world; the tour moves it on its own. */
  readonly cameraX = computed(() => {
    const maxCamera = Math.max(this.worldWidth() - this.viewportWidth(), 0);
    const tour = this.tourX();
    if (tour !== null) {
      return Math.min(Math.max(tour, 0), maxCamera);
    }
    if (this.tourHold()) {
      // After the delivery the camera stays on a character: the one being corrected, or the first.
      const focus = this.npcX(this.reviewIndex() ?? 0) - this.viewportWidth() / 2;
      return Math.min(Math.max(focus, -REVIEW_LEFT_REACH), maxCamera);
    }
    return Math.min(Math.max(this.playerX() - this.viewportWidth() / 3, 0), maxCamera);
  });

  /** Whether the camera glides between characters (after the delivery) instead of following the walk. */
  readonly panning = computed(() => this.tourHold() && this.tourX() === null);

  /** Stable between viewport boundaries, so NPC animation membership is not rebuilt per frame. */
  private readonly cameraBand = computed(() =>
    Math.floor(this.cameraX() / Math.max(1, this.viewportWidth())),
  );

  readonly animatedNpcs = computed(() => {
    const width = this.viewportWidth();
    const band = this.cameraBand();
    const margin = (this.art().spriteSize * this.viewportHeight()) / 100;
    const from = (band - 1) * width - margin;
    const to = (band + 3) * width + margin;
    const gliding = this.panning();
    return this.questions().map((_, index) => {
      const x = this.npcX(index);
      return gliding || (x >= from && x <= to);
    });
  });

  /** Background surfaces stay bounded while their artwork keeps its original world alignment. */
  readonly renderedLayers = computed(() =>
    this.art().layers.map(layer => {
      const villageBuildings =
        this.art().key === 'JAPAN' && /\/japan\/background\/layer-[56]\.png$/.test(layer.image);
      const horizontalDepth = villageBuildings ? 1 : layer.depth;
      const camera = Math.round(this.cameraX() * horizontalDepth);
      const fullWidth = this.layerWidth(horizontalDepth);
      const window = layerRenderWindow(camera, this.viewportWidth(), fullWidth, REVIEW_LEFT_REACH);
      // CSS glides interpolate the camera between two positions. Keep the whole path covered
      // during review; changing the window's left edge must never animate its texture origin.
      const gliding = this.panning();
      return {
        ...layer,
        width: gliding ? fullWidth : window.width,
        left: gliding ? -REVIEW_LEFT_REACH : window.left,
        transform: `translate3d(${window.translate}px, 0, 0)`,
        backgroundPosition: `${gliding ? REVIEW_LEFT_REACH : window.backgroundPosition}px`,
      };
    }),
  );

  /**
   * How far the world drops, in cqh: it follows the height of the player, so a high floor
   * does not leave the screen full of the fill under it, but never so far that the lowest
   * floor in view goes under the bottom edge. The camera looks a little past each edge of
   * the screen, so it moves before a lower floor comes in. On the tour back it follows
   * the floor in the middle of the screen. It is 0 in a scene without a terrain.
   */
  readonly cameraY = computed(() => {
    const step = this.levelStep();
    if (step === 0) {
      return 0;
    }
    const look = this.viewportWidth() * CAMERA_LOOK_AHEAD_SHARE;
    const from = this.cameraX() - look;
    const to = this.cameraX() + this.viewportWidth() + look;
    const levels = this.terrain()
      .segments.filter(segment => segment.from < to && segment.to > from)
      .map(segment => segment.level);
    const lowest = levels.length > 0 ? Math.min(...levels) : 0;
    const touring = this.tourX() !== null || this.tourHold();
    const level = touring
      ? levelAt(this.terrain(), this.cameraX() + this.viewportWidth() / 2)
      : this.playerLevel();
    const keepLowest = this.art().floor + lowest * step - CAMERA_GROUND_MARGIN;
    // Whole floors only: the ship's deck, half a level up, keeps the sea in sight, and a
    // climb pans once the player is up instead of dragging the camera rung by rung.
    return Math.max(0, Math.min(Math.floor(level + 0.001) * step, keepLowest));
  });

  /**
   * What the status line says about the tour, for screen readers; empty before it. It counts over
   * the same questions as the sign (`signTotal`), and says what is left for the professor, so the
   * two never disagree on the score.
   */
  readonly tourStatus = computed(() => {
    this.i18n.lang();
    if (this.tourDone()) {
      const correct = this.correctCount();
      const total = this.signTotal();
      const pending = this.reviewPendingCount();
      if (pending > 0) {
        const left = this.i18n.t(
          pending === 1 ? 'arcadeWalkway.finishReviewOne' : 'arcadeWalkway.finishReviewMany',
          { count: pending },
        );
        if (!this.correctionVisible()) {
          return `${this.i18n.t('arcadeWalkway.finishReviewTitle')} ${left}`;
        }
        const score = this.i18n.t('arcadeWalkway.finishScore', { correct, total });
        return `${this.i18n.t('arcadeWalkway.finishReviewTitle')} ${score}. ${left}`;
      }
      if (!this.correctionVisible()) return this.i18n.t('arcadeWalkway.finishTitle');
      return this.i18n.t('arcadeWalkway.tourDone', { correct, total });
    }
    return this.tourX() !== null ? this.i18n.t('arcadeWalkway.tourLook') : '';
  });

  /**
   * In `FORWARD_ONLY` the player cannot walk past the first character not
   * talked to yet; in `FREE` only the end of the world stops them.
   */
  readonly maxX = computed(() => {
    const end = maxWalkX(
      this.layout(),
      this.navigation(),
      pendingQuestions(this.questions().length, this.fixedQuestions()),
      this.worldWidth(),
    );
    return this.art().key === 'PIRATE_ISLAND'
      ? Math.min(end, this.pirateShoreX() - (this.playerSize() * this.viewportHeight()) / 200)
      : end;
  });

  /** What the player is next to: a character's index, the door, or nothing. */
  readonly nearby = computed<number | 'door' | null>(() =>
    nearbyCharacter(this.layout(), this.playerX(), this.grounded(), x => this.atPlayerLevel(x)),
  );

  /**
   * The floating hint over the player: the ladder in reach when nothing else is near. The autopilot
   * walks and talks on its own, so the student presses nothing and no hint is shown.
   */
  readonly promptLabel = computed(() => {
    this.i18n.lang();
    if (
      this.autopilot() &&
      (this.waitingAtDoor() || this.standingAtLast()) &&
      !this.submitted() &&
      !this.disabled()
    ) {
      return this.i18n.t('arcadeWalkway.prompt.submit');
    }
    if (this.autopilot() || this.submitted()) {
      return null;
    }
    const near = this.nearby();
    if (near === 'door') {
      return this.disabled() ? null : this.i18n.t('arcadeWalkway.prompt.submit');
    }
    const at = this.nearbySpot();
    if (at !== null) {
      return this.spotPrompt(at.question, at.spot);
    }
    if (near === null) {
      const ladder = ladderPrompt(this.terrain(), this.playerState());
      return ladder === null
        ? null
        : this.i18n.t(
            ladder === 'up' ? 'arcadeWalkway.prompt.ladderUp' : 'arcadeWalkway.prompt.ladderDown',
          );
    }
    return this.i18n.t(
      this.isLocked(near) ? 'arcadeWalkway.prompt.answered' : 'arcadeWalkway.prompt.talk',
    );
  });

  /** The question of the open dialog. */
  readonly openQuestion = computed(() => {
    const reviewing = this.reviewIndex();
    const index = reviewing ?? (this.submitted() ? null : this.openIndex());
    if (index === null) {
      return null;
    }
    const question = this.questions().at(index);
    return question ? { index, question, review: reviewing !== null } : null;
  });

  /**
   * Whether a question needs the wide board: it has code, or its statement and options together
   * run long. The board then takes about half of the screen instead of a third.
   * @param question the question of the open board
   * @returns true when the board should open wide
   */
  isLongQuestion(question: StudentQuestion): boolean {
    const size = question.statement.length + JSON.stringify(question.payload ?? {}).length;
    return question.statement.includes('```') || size > LONG_QUESTION_CHARS;
  }

  /** What the buttons under the question board do: deliver it, or walk the review. */
  dialogActions(review: boolean): readonly DialogAction[] {
    return dialogActionsOf(review);
  }

  /** Whether a button of the board is off: the review stops at its first and last question. */
  dialogActionOff(action: DialogAction, index: number): boolean {
    return isDialogActionOff(action, index, this.questions().length);
  }

  /** The i18n key of the label of a button of the board. */
  dialogActionLabel(action: DialogAction): string {
    return dialogActionLabelOf(action);
  }

  /**
   * Runs a button of the board. O-8: delivering a question with no answer is a skip, so it goes
   * through «Omitir» and its warning instead of moving on in silence.
   */
  runDialogAction(action: DialogAction): void {
    if (action === 'previous') this.moveReview(-1);
    else if (action === 'next') this.moveReview(1);
    else if (action === 'deliver' && this.openUnanswered()) this.skipQuestion();
    else this.closeDialog();
  }

  /** Whether the question on the board (not the review) still has no answer. */
  private openUnanswered(): boolean {
    const index = this.openIndex();
    if (index === null || this.reviewIndex() !== null) return false;
    const question = this.questions()[index];
    return question !== undefined && !this.isAnswered(question.itemVersionId);
  }

  /** The key of a question for the review, undefined when it is not revealed. */
  keyOf(question: StudentQuestion): unknown {
    return this.keys()?.[question.itemVersionId];
  }

  readonly answeredCount = computed(
    () => this.questions().filter(question => this.isAnswered(question.itemVersionId)).length,
  );

  /** Questions still without an answer, for the warning at the door. */
  readonly pendingCount = computed(() => this.questions().length - this.answeredCount());

  /** H-59: nothing is answered yet, so delivering now would go out empty; the door warns about it. */
  readonly noneAnswered = computed(() => this.questions().length > 0 && this.answeredCount() === 0);

  /** The jump button: to the next character still to talk to, or to the door. */
  readonly nextLabel = computed(() =>
    this.nextTarget() === 'door' ? 'Ir a la salida' : 'Ir al siguiente personaje',
  );

  private frame: number | null = null;
  private lastTime = 0;
  private tourFrame: number | null = null;
  private tourLastTime = 0;

  /** Pixels per second of the tour back: set when it starts, so a long walkway still ends in time. */
  private tourSpeed = TOUR_SPEED;

  /** Whether the tour back already ran: it runs once per attempt. */
  private tourStarted = false;

  /** Frame time until which the camera stands still on the tour back, in ms. */
  private tourPauseUntil = 0;

  /** The characters the tour back already revealed, so each one stops the camera only once. */
  private readonly tourRevealed = new Set<number>();

  constructor() {
    const destroyRef = inject(DestroyRef);
    destroyRef.onDestroy(() => {
      clearTimeout(this.sentTimer);
      clearTimeout(this.machineTimer);
      this.goldTimers.forEach(timer => clearTimeout(timer));
      this.stopWalking();
      this.stopAutoWalk();
      this.stopTour();
    });
    // The walk starts once the scene is interactive (after the student picked the view).
    effect(() => {
      if (this.autopilot() && this.interactive() && !this.submitted() && !this.autoStarted) {
        untracked(() => {
          this.autoStarted = true;
          afterNextRender(
            () => {
              const start = this.startIndex();
              // O-6: an answer saved before (a reload, or the other view) is not opened again:
              // the walk goes on to the first question still unanswered.
              const fresh =
                start >= 0 &&
                start < this.questions().length &&
                !this.isLocked(start) &&
                !this.isAnswered(this.questions()[start].itemVersionId);
              if (fresh) {
                this.goToQuestion(start);
              } else this.resumeAutopilot();
            },
            { injector: this.injector },
          );
        });
      }
    });
    // Walking away from the station of an open sign closes it.
    effect(() => {
      const open = this.signIndex();
      if (open !== null && open !== this.stationInReach()) {
        untracked(() => this.signIndex.set(null));
      }
    });
    // An automatic submission can arrive while a question is open. Discard the panel without
    // replaying an answer; the review panel remains available after the result is shown.
    effect(() => {
      if (!this.submitted() || this.openIndex() === null) return;
      untracked(() => {
        this.openIndex.set(null);
        this.skipWarning.set(null);
        this.dialogScene.set(null);
      });
    });
    // The tour starts once, when the attempt is submitted and its grade has arrived.
    effect(() => {
      if (!this.rescuePending()) return;
      if (this.delivery() === 'sending') this.rescueSawSending = true;
      if (this.submitted()) {
        if (this.art().key === 'LAVA' && this.outcomes() === null && !this.emptySubmission())
          return;
        untracked(() => {
          this.rescuePending.set(false);
          if (this.prefersReducedMotion() || this.lavaCurtainSkipped()) this.finishSpecialFinale();
          else {
            this.rescueActive.set(true);
            afterNextRender(() => this.rescueSkipButton()?.nativeElement.focus(), {
              injector: this.injector,
            });
          }
        });
      } else if (this.delivery() === 'idle' && this.rescueSawSending) {
        untracked(() => {
          this.rescuePending.set(false);
          this.rescueActive.set(false);
          this.lavaCurtainSkipped.set(false);
          this.closing.set(false);
        });
      }
    });
    effect(() => {
      if (!this.submitted() || this.tourStarted || this.closing() || this.delivery() !== 'idle')
        return;
      if (this.emptySubmission()) {
        untracked(() => {
          this.tourStarted = true;
          this.finishTour();
        });
      } else if (this.outcomes() !== null) {
        untracked(() => this.startTour());
      }
    });
    // Tells the page where the player is, so the classic view can open on the same question.
    effect(() => {
      const index = this.reachedQuestion();
      untracked(() => this.current.emit(index));
    });
    afterNextRender(() => {
      const element = this.scene()?.nativeElement;
      if (!element) {
        return;
      }
      if (typeof ResizeObserver !== 'undefined') {
        this.measure(element.clientWidth, element.clientHeight);
      }
      const start = this.startIndex();
      if (start > 0 && start < this.questions().length) {
        this.placeOnGround(this.questionStandX(start, -1));
      }
      // The keys work as soon as the scene shows: nobody has to click it first.
      if (this.interactive()) {
        element.focus({ preventScroll: true });
      }
      if (typeof ResizeObserver === 'undefined') {
        return;
      }
      const observer = new ResizeObserver(([entry]) =>
        this.measure(entry.contentRect.width, entry.contentRect.height),
      );
      observer.observe(element);
      destroyRef.onDestroy(() => observer.disconnect());
    });
  }

  /**
   * Where a character stands on the walkway.
   * @param index the question, from 0
   * @returns the x position in world pixels
   */
  npcX(index: number): number {
    return npcXAt(this.layout(), index);
  }

  /**
   * Where a spot of a question stands: one spot gap after the character, and
   * one more for each spot before it.
   * @param index the question, from 0
   * @param spot the spot, from 0
   * @returns the x position in world pixels
   */
  spotX(index: number, spot: number): number {
    return spotXAt(this.layout(), index, spot);
  }

  /**
   * Whether the player stands at a spot, to light it.
   * @param index the question, from 0
   * @param spot the spot, from 0
   * @returns true when it is the nearest spot in reach
   */
  isNear(index: number, spot: number): boolean {
    const near = this.nearbySpot();
    return near?.question === index && near.spot === spot;
  }

  /**
   * Whether a door is the one the saved answer went through, for the template.
   * @param door the door
   * @param response the saved answer of its question
   * @returns true when the answer is this door's
   */
  isChosen(door: DoorSpot, response: unknown): boolean {
    return isChosen(door, response);
  }

  /**
   * The chests (`<question>:<spot>`) whose answer was set in the question dialog and that the player
   * has not opened yet: they stay closed until the character walks to them, so changing the option
   * in the dialog does not open anything by itself.
   */
  private readonly unopenedChests = signal<ReadonlySet<string>>(new Set());

  /**
   * Whether a chest shows open in the scene: it is the one the saved answer went through, and the
   * character already opened it (or the attempt is over). An answer given by walking to the chest
   * opens it at once, because the player is standing there.
   * @param index the question, from 0
   * @param spotIndex the chest's spot in its station
   * @param door the chest
   * @returns true when the chest is open
   */
  chestOpen(index: number, spotIndex: number, door: DoorSpot): boolean {
    return (
      isChosen(door, this.answers()[this.questions()[index].itemVersionId]) &&
      (this.submitted() || !this.unopenedChests().has(`${index}:${spotIndex}`))
    );
  }

  /**
   * Saves the answer given in the question dialog and leaves the chests of that question closed:
   * the character opens them when the dialog closes.
   * @param index the question, from 0
   * @param response the answer of the dialog
   */
  protected answerFromDialog(index: number, response: unknown): void {
    if (this.dialogScene()?.question !== index) {
      this.dialogScene.set({
        question: index,
        response: this.visibleSceneAnswer(index),
        collected: this.collectedOf(index),
      });
    }
    this.setChestsUnopened(index, true);
    this.emitAnswer(index, response);
  }

  /**
   * Marks every chest of a question as waiting to be opened, or as opened.
   * @param index the question, from 0
   * @param unopened true to leave them closed, false to let them show their answer
   */
  private setChestsUnopened(index: number, unopened: boolean): void {
    const keys = (this.stations()[index]?.spots ?? []).flatMap((spot, k) =>
      spot.kind === 'door' ? [`${index}:${k}`] : [],
    );
    if (
      (this.hasScenicCheckpoint() || this.isClozeCheckpoint(index)) &&
      (this.hasIndependentCheckpoint() ||
        !(this.stations()[index]?.spots ?? []).some(spot => spot.kind === 'door'))
    ) {
      keys.push(`${index}:checkpoint`);
    }
    if (keys.length === 0) {
      return;
    }
    this.unopenedChests.update(current => {
      const next = new Set(current);
      keys.forEach(key => (unopened ? next.add(key) : next.delete(key)));
      return next;
    });
  }

  /**
   * Lets the chests of a question that stand at a point show their answer: the character just
   * arrived there.
   * @param index the question, from 0
   * @param x where the player stopped, in world pixels
   */
  private openChestsAt(index: number, x: number): void {
    const keys = (this.stations()[index]?.spots ?? []).flatMap((spot, k) =>
      spot.kind === 'door' && this.spotX(index, k) === x ? [`${index}:${k}`] : [],
    );
    if (keys.length === 0) {
      return;
    }
    this.unopenedChests.update(current => {
      const next = new Set(current);
      keys.forEach(key => next.delete(key));
      return next;
    });
    // The walking player opened a chest: its gold flies out now.
    if (!this.hasIndependentCheckpoint()) this.spillGold(index);
  }

  private hasCheckpointAnswer(index: number): boolean {
    const question = this.questions()[index];
    if (!this.isClozeCheckpoint(index)) return this.isAnswered(question.itemVersionId);
    const response = this.answers()[question.itemVersionId];
    const blanks = responseField(question.payload, 'blanks');
    return (
      Array.isArray(blanks) && blanks.some((_, gap) => clozeBlankResponse(response, gap) != null)
    );
  }

  protected desertCheckpointAnswered(index: number): boolean {
    return this.hasCheckpointAnswer(index) && !this.unopenedChests().has(`${index}:checkpoint`);
  }

  /** The blank a spot answers in a `CLOZE`, for the template (see `blankOf`). */
  readonly blankOf = blankOf;

  /**
   * The "Espacio N" tag over a spot of a `CLOZE`, for the template.
   * @param spot the spot
   * @returns the tag, or null for a spot of a whole question
   */
  gapLabel(spot: Spot): string | null {
    const gap = blankOf(spot);
    return gap === undefined ? null : `Espacio ${gap + 1}`;
  }

  /**
   * The "Espacio N" tag of a door, only on the first door of its blank: the doors of one blank
   * share a single tag instead of repeating it over each one (H4).
   * @param index the question, from 0
   * @param spotIndex the spot, from 0
   * @returns the tag, or null for a door that is not the first of its blank
   */
  firstOfGapLabel(index: number, spotIndex: number): string | null {
    const spots = this.stations()[index]?.spots ?? [];
    const gap = blankOf(spots[spotIndex]);
    const repeated = spots.slice(0, spotIndex).some(spot => blankOf(spot) === gap);
    return gap === undefined || repeated ? null : `Espacio ${gap + 1}`;
  }

  /**
   * The text of a `CLOZE` question split around its blanks, for the sign.
   * @param question the question
   * @returns the text chunks, each with the blank that follows, if any
   */
  clozeSegments(question: StudentQuestion): ClozeSegment[] {
    const payload = question.payload as Partial<ClozePayloadView> | null;
    return splitClozeSegments(payload?.text ?? '', payload?.blanks ?? []);
  }

  /**
   * What a blank of a `CLOZE` shows on the sign: its answer, or null while it has none.
   * @param index the question, from 0
   * @param gap the blank, from 0
   * @param blank the blank, as the student gets it
   * @returns the answer's text, or null
   */
  blankText(index: number, gap: number, blank: ClozeSegment['blank']): string | null {
    const response = this.answers()[this.questions()[index].itemVersionId];
    return blankAnswerText(blank, clozeBlankResponse(response, gap), this.booleanWords());
  }

  /**
   * Whether the player stands at the spot of a blank, to light it on the sign.
   * @param index the question, from 0
   * @param gap the blank, from 0
   * @returns true when the nearest spot in reach belongs to that blank
   */
  nearBlank(index: number, gap: number): boolean {
    const near = this.nearbySpot();
    return near?.question === index && blankOf(this.stations()[index]?.spots[near.spot]) === gap;
  }

  /**
   * The word of the plank placed in a hole of a bridge.
   * @param index the question, from 0
   * @param gap the hole
   * @returns the word, or null when the hole is empty
   */
  plankIn(index: number, gap: number): string | null {
    const option = placedPlank(this.visibleSceneAnswer(index), gap);
    const plank = this.stations()[index]?.spots.find(
      spot => spot.kind === 'plank' && spot.gap === gap && spot.option === option,
    );
    return plank?.kind === 'plank' ? plank.label : null;
  }

  /** The reference painted on an inserted plank, or null while the hole is empty. */
  plankCode(index: number, gap: number): string | null {
    return this.plankIn(index, gap) === null
      ? null
      : optionLetter(placedPlank(this.visibleSceneAnswer(index), gap));
  }

  /** Only short references belong on scenery; full labels remain in the reading panels. */
  propCode(index: number, spotIndex: number): string {
    const spots = this.stations()[index]?.spots ?? [];
    const spot = spots[spotIndex];
    if (spot?.kind === 'door') return spot.letter;
    if (spot?.kind === 'plank') return optionLetter(spot.option);
    if (spot?.kind === 'item') return this.itemCode(index, spot.left) ?? '';
    if (spot?.kind === 'scroll') return optionLetter(this.orderItems(index).indexOf(spot.item));
    return '';
  }

  itemCode(index: number, item: string | null): string | null {
    if (item === null) return null;
    const items = (this.stations()[index]?.spots ?? []).flatMap(spot =>
      spot.kind === 'item' ? [spot.left] : [],
    );
    return optionLetter(items.indexOf(item));
  }

  carriedCode(load: Carried): string {
    return load.kind === 'plank'
      ? optionLetter(load.option)
      : (this.itemCode(load.question, load.left) ?? '');
  }

  /** Whether a plank still lies on the floor, outside its hole and the player's hands. */
  plankOnFloor(index: number, plank: PlankSpot): boolean {
    const inHands = this.carriesPlank(index, plank.gap, plank.option);
    const placed = placedPlank(this.visibleSceneAnswer(index), plank.gap);
    return !inHands && placed !== plank.option;
  }

  /**
   * The text of a `MISSING_WORD` question split around its gaps, for the sign.
   * @param question the question
   * @returns the text chunks, each with the gap that follows it, if any
   */
  bridgeText(question: StudentQuestion): MissingWordSegment[] {
    const payload = question.payload as Partial<MissingWordPayload> | null;
    return splitMissingWordText(payload?.text ?? '', payload?.gaps ?? []);
  }

  /**
   * The character that asks a question; the scene's characters take turns.
   * @param index the question, from 0
   * @returns its sprite and portrait
   */
  character(index: number): SceneCharacter {
    const { characters, finalCharacter } = this.art();
    if (finalCharacter && index === this.questions().length - 1) return finalCharacter;
    return characters[index % characters.length];
  }

  /**
   * The style that plays a sheet: its image, its frames and how long they last.
   * @param sheet the sheet to play
   * @param frameSeconds how long each frame stays on screen
   * @returns the style for the sprite element
   */
  spriteStyle(sheet: SpriteSheet, frameSeconds = FRAME_SECONDS): Record<string, string> {
    return {
      'background-image': `url(${sheet.image})`,
      '--frames': String(sheet.frames),
      '--duration': `${sheet.frames * (sheet.frameSeconds ?? frameSeconds)}s`,
    };
  }

  /**
   * Moves a layer against the camera; slower layers look farther away.
   * @param depth 1 moves with the world, less than 1 moves slower
   * @returns the CSS transform
   */
  parallax(depth: number): string {
    return `translate3d(${-Math.round(this.cameraX() * depth)}px, 0, 0)`;
  }

  /**
   * How wide a layer is, so it still covers the screen with the camera at the end of the world.
   * The layer moves whole: moving its background instead repaints it on every frame.
   * @param depth how fast it moves, as in `parallax`
   * @returns its width in px
   */
  layerWidth(depth: number): number {
    if (this.art().key === 'CEMETERY' && depth === 1) {
      // End the actual grass/soil layer at the same shore where the dock's water starts.
      return Math.max(
        0,
        this.doorX() +
          cemeteryShoreOffset(this.viewportWidth(), this.viewportHeight()) +
          REVIEW_LEFT_REACH,
      );
    }
    const travel = Math.max(this.worldWidth() - this.viewportWidth(), 0) * depth;
    return Math.ceil(travel + this.viewportWidth()) + REVIEW_LEFT_REACH + 2;
  }

  /**
   * Whether a question already has its answer. A `CLOZE` only counts once every blank has one:
   * with some left it keeps its question mark and stays out of the counter (H2).
   * @param itemVersionId the question
   * @returns true when the answer is complete
   */
  isAnswered(itemVersionId: number): boolean {
    const response = this.answers()[itemVersionId];
    if (response === undefined || response === null) {
      return false;
    }
    const index = this.questions().findIndex(question => question.itemVersionId === itemVersionId);
    const station = this.stations()[index];
    if (station?.mechanic !== 'CLOZE') return true;
    const blanks = responseField(this.questions()[index].payload, 'blanks');
    const count =
      this.isClozeCheckpoint(index) && Array.isArray(blanks)
        ? blanks.length
        : blankCountOf(station.spots);
    return count > 0 && clozeComplete(response, count);
  }

  /**
   * In `FORWARD_ONLY`, a character already talked to cannot be answered again.
   * @param index the question, from 0
   * @returns true when its dialog can no longer open
   */
  isLocked(index: number): boolean {
    return this.navigation() === 'FORWARD_ONLY' && this.fixedQuestions().has(index);
  }

  /**
   * Whether a machine of a question is frozen: the walkway is over, the question was
   * answered in `FORWARD_ONLY`, or the character is locked. A frozen machine shows the
   * answer and takes no input.
   * @param index the question, from 0
   * @returns true when the machine only shows the answer
   */
  machineLocked(index: number): boolean {
    const forwardAnswered = this.navigation() === 'FORWARD_ONLY' && this.answeredInFull(index);
    return this.disabled() || this.isLocked(index) || forwardAnswered;
  }

  /**
   * Whether a question has its whole answer: every blank of a `CLOZE`, or any answer otherwise.
   * A `CLOZE` with some blanks left stays open, so its other blanks can still be answered.
   * @param index the question, from 0
   * @returns true when nothing is left to answer
   */
  private answeredInFull(index: number): boolean {
    return this.isAnswered(this.questions()[index].itemVersionId);
  }

  /**
   * Keys pressed while nothing has the focus (the shell moves it to the page content after a
   * navigation, which takes it from the scene): the scene takes it back and plays the key, so the
   * student never has to click the game first.
   * @param event the key pressed anywhere on the page
   */
  onDocumentKeyDown(event: KeyboardEvent): void {
    // A key held at the door repeats into the confirmation that just opened: it must neither
    // press its focused button nor, closing it, reach the door again and loop the question.
    if (this.confirmingExit() && event.repeat && (event.key === 'Enter' || event.key === ' ')) {
      event.preventDefault();
      return;
    }
    const scene = this.scene()?.nativeElement;
    const active = document.activeElement;
    const nothingFocused = active === null || active === document.body || active.id === 'main';
    if (!scene || !this.interactive() || !nothingFocused || event.defaultPrevented) {
      return;
    }
    scene.focus({ preventScroll: true });
    this.onKeyDown(event);
  }

  /**
   * Whether a key came from the control the page puts over the scene.
   * @param event the key
   * @returns true when it is not the player's
   */
  private fromSceneCorner(event: KeyboardEvent): boolean {
    return event.target instanceof Element && event.target.closest('.scene-corner') !== null;
  }

  /**
   * Walks, talks and closes the dialog from the keyboard. While a dialog is
   * open, every key belongs to the question except Escape.
   * @param event the key pressed on the scene
   */
  onKeyDown(event: KeyboardEvent): void {
    if (this.rescueActive()) {
      if (event.key === 'Escape') {
        event.preventDefault();
        this.finishSpecialFinale();
      }
      return;
    }
    // The keys of the page's own control over the scene (the view switch) are not the player's.
    if (!this.interactive() || this.fromSceneCorner(event)) {
      return;
    }
    // In the correction the side arrows walk the questions, whoever is walking the scene.
    if (this.reviewIndex() !== null && (LEFT_KEYS.has(event.key) || RIGHT_KEYS.has(event.key))) {
      event.preventDefault();
      this.moveReview(LEFT_KEYS.has(event.key) ? -1 : 1);
      return;
    }
    if (this.busy()) {
      if (event.key === 'Escape') {
        event.preventDefault();
        if (this.confirmingExit()) {
          this.cancelExit();
        } else if (this.machineIndex() !== null) {
          this.closeMachine();
        } else if (this.choiceIndex() !== null) {
          this.closeChoiceSelector();
        } else {
          this.closeDialog();
        }
      }
      return;
    }
    if (this.autopilot()) {
      // The player walks by itself: the arrows do nothing. Waiting at the door, E asks again; standing
      // at the last question after "Seguir jugando", E walks to the door and asks from there.
      if (TALK_KEYS.has(event.key) && !this.disabled()) {
        if (this.waitingAtDoor()) {
          event.preventDefault();
          this.askToExit();
        } else if (this.standingAtLast()) {
          event.preventDefault();
          this.resumeAutopilot(this.questions().length - 1);
        }
      }
      return;
    }
    if (event.key === 'Escape' && this.signIndex() !== null) {
      event.preventDefault();
      this.closeSign();
      return;
    }
    if (LEFT_KEYS.has(event.key) || RIGHT_KEYS.has(event.key)) {
      event.preventDefault();
      if (this.submitted()) {
        return;
      }
      this.direction.set(LEFT_KEYS.has(event.key) ? -1 : 1);
      this.startWalking();
    } else if (UP_KEYS.has(event.key) || DOWN_KEYS.has(event.key)) {
      event.preventDefault();
      if (this.submitted()) {
        return;
      }
      this.climb.set(UP_KEYS.has(event.key) ? 1 : -1);
      this.startWalking();
    } else if (TALK_KEYS.has(event.key)) {
      event.preventDefault();
      this.interact();
    }
  }

  /**
   * Keeps Enter and Space, pressed on the speed button, from reaching the scene: they
   * press the button, not talk to a character. The arrows still walk.
   * @param event the key pressed on the button
   */
  keepEnterAndSpaceOffScene(event: KeyboardEvent): void {
    if (event.key === 'Enter' || event.key === ' ') {
      event.stopPropagation();
    }
  }

  /** Applies one touch-control direction and starts the existing movement frame loop. */
  setTouchDirection(direction: number): void {
    if (this.submitted() || this.choiceIndex() !== null) {
      return;
    }
    this.direction.set(direction);
    this.startWalking();
  }

  /** Applies one touch-control climb direction and starts the existing movement frame loop. */
  setTouchClimb(direction: -1 | 0 | 1): void {
    if (this.submitted()) {
      return;
    }
    this.climb.set(direction);
    this.startWalking();
  }

  /** Releases the horizontal touch control when its pointer leaves or lifts. */
  stopTouchDirection(): void {
    this.direction.set(0);
  }

  /** Releases the ladder touch control when its pointer leaves or lifts. */
  stopTouchClimb(): void {
    this.climb.set(0);
  }

  /** Moves the player to the next speed step, and after ×2 back to ×1; the choice is remembered. */
  cycleSpeed(): void {
    const next = (this.speedStep() + 1) % SPEED_STEPS.length;
    this.speedStep.set(next);
    this.saveSpeedStep(next);
  }

  /**
   * The speed the student picked last time. Without it, or when the stored value is not
   * a step, or when the storage fails, the player jogs at ×1.
   * @returns the index in `SPEED_STEPS`
   */
  private readSavedSpeedStep(): number {
    try {
      const saved = Number(localStorage.getItem(SPEED_KEY));
      return Math.max(
        SPEED_STEPS.findIndex(step => step === saved),
        0,
      );
    } catch {
      return 0;
    }
  }

  /**
   * Remembers the speed the student picked. Without storage, the choice lasts until the page is left.
   * @param index the index in `SPEED_STEPS`
   */
  private saveSpeedStep(index: number): void {
    try {
      localStorage.setItem(SPEED_KEY, String(SPEED_STEPS[index]));
    } catch {
      // Nothing to do: the choice still applies to this page.
    }
  }

  /**
   * Puts the scene back at its origin when the browser scrolls it. The camera moves the world, not
   * the scene, but focusing something far along the walkway (a machine's pad) makes the browser
   * scroll the hidden overflow, and the dialogs, which lie over the scene, would slide out of sight.
   * @param event the scroll of the scene
   */
  keepUnscrolled(event: Event): void {
    const scene = event.currentTarget as HTMLElement;
    scene.scrollLeft = 0;
    scene.scrollTop = 0;
  }

  /**
   * Stops walking when the key of the current direction is released, and stops
   * climbing when the key of the current climb is released.
   * @param event the key released
   */
  onKeyUp(event: KeyboardEvent): void {
    if (this.fromSceneCorner(event)) {
      return;
    }
    const releasedLeft = LEFT_KEYS.has(event.key) && this.direction() === -1;
    const releasedRight = RIGHT_KEYS.has(event.key) && this.direction() === 1;
    if (releasedLeft || releasedRight) {
      this.direction.set(0);
    }
    const releasedUp = UP_KEYS.has(event.key) && this.climb() === 1;
    const releasedDown = DOWN_KEYS.has(event.key) && this.climb() === -1;
    if (releasedUp || releasedDown) {
      this.climb.set(0);
    }
  }

  /**
   * Talks to the character next to the player, uses a spot, or uses the exit. Once the
   * attempt is submitted nothing opens: the finish sign would cover it, and the detail
   * is where the answers are reviewed.
   */
  interact(): void {
    if (this.submitted() || this.choiceIndex() !== null) {
      return;
    }
    const near = this.nearby();
    if (near === 'door') {
      if (!this.disabled()) {
        this.askToExit();
      }
      return;
    }
    const at = this.nearbySpot();
    if (at !== null) {
      this.useSpot(at.question, at.spot);
      return;
    }
    if (near !== null && (!this.isLocked(near) || this.wholeMachine(near) !== null)) {
      this.talkOrShowSign(near);
    }
  }

  /**
   * The machine that answers the whole question of a character, when it has one: a typewriter, a
   * calculator or a lectern, opened by talking to the character instead of walking to a desk.
   * @param index the question, from 0
   * @returns the machine, or null when the question is answered another way
   */
  private wholeMachine(index: number): 'TYPEWRITER' | 'CALCULATOR' | 'LECTERN' | null {
    const station = this.stations()[index];
    const mechanic = station?.mechanic;
    return station?.spots.length === 0 &&
      (mechanic === 'TYPEWRITER' || mechanic === 'CALCULATOR' || mechanic === 'LECTERN')
      ? mechanic
      : null;
  }

  /**
   * Puts the sign away with Escape. As closing the dialog does, it counts the character as talked
   * to, so in `FORWARD_ONLY` a question can be left without an answer.
   */
  closeSign(): void {
    const index = this.signIndex();
    if (index !== null) {
      this.signIndex.set(null);
      this.markVisited(index);
    }
  }

  /**
   * Talking to a character with a station shows its question on the sign, and the student answers
   * on the doors, the bridge or the machine. A question with no station keeps the dialog.
   * @param index the question, from 0
   */
  private talkOrShowSign(index: number): void {
    if (this.autopilot()) {
      this.openDialog(index);
    } else if (this.wholeMachine(index) !== null) {
      // A machine for the whole question opens from its character, with no desk to walk to.
      // Frozen when it is locked, so the answer can still be read.
      this.machineIndex.set(index);
      this.machineSpot.set(null);
    } else if (this.stations()[index]) {
      this.signIndex.set(index);
    } else {
      this.openDialog(index);
    }
  }

  /**
   * Uses a spot of a question: goes through a door, picks up or drops a
   * plank, puts a plank in a hole or takes it out, picks up a scroll, or
   * puts the scrolls back at the altar. Everything can be
   * changed afterwards, except in `FORWARD_ONLY` once the question is answered.
   * @param index the question, from 0
   * @param spotIndex the spot, from 0
   */
  useSpot(index: number, spotIndex: number): void {
    const spot = this.stations()[index]?.spots[spotIndex];
    if (spot?.kind === 'typewriter' || spot?.kind === 'calculator' || spot?.kind === 'lectern') {
      // A machine always opens: frozen when it is locked, so the answer can still be read.
      this.machineIndex.set(index);
      this.machineSpot.set(spotIndex);
      return;
    }
    if (!spot || this.disabled() || this.isLocked(index)) {
      return;
    }
    if (spot.kind === 'door') {
      if (spot.options) this.openChoiceSelector(index);
      else this.answerSpot(index, blankOf(spot), spot.response);
    } else if (spot.kind === 'plank') {
      this.carried.set(
        this.carriesPlank(index, spot.gap, spot.option)
          ? null
          : {
              kind: 'plank',
              question: index,
              gap: spot.gap,
              option: spot.option,
              label: spot.label,
            },
      );
    } else if (spot.kind === 'scroll') {
      this.collect(index, spot.item);
    } else if (spot.kind === 'altar') {
      this.setCollected(index, []);
    } else if (spot.kind === 'item') {
      if (this.itemOnFloor(index, spot.left) || this.carriesItem(index, spot.left)) {
        this.carried.set(
          this.carriesItem(index, spot.left)
            ? null
            : { kind: 'item', question: index, left: spot.left, label: spot.left },
        );
      }
    } else if (spot.kind === 'pedestal') {
      this.usePedestal(index, spot.right);
    } else {
      this.useHole(index, spot.gap);
    }
  }

  /**
   * Whether the player carries a plank of a hole, or one plank in particular.
   * @param index the question, from 0
   * @param gap the hole
   * @param option the plank, or any plank of that hole when left out
   * @returns true when it is in the player's hands
   */
  private carriesPlank(index: number, gap: number, option?: number): boolean {
    const carried = this.carried();
    return (
      carried?.kind === 'plank' &&
      carried.question === index &&
      carried.gap === gap &&
      (option === undefined || carried.option === option)
    );
  }

  /**
   * Whether the player carries an object of a matching question.
   * @param index the question, from 0
   * @param left the object
   * @returns true when it is in the player's hands
   */
  private carriesItem(index: number, left: string): boolean {
    const carried = this.carried();
    return carried?.kind === 'item' && carried.question === index && carried.left === left;
  }

  /**
   * Whether an object still lies on the floor: on no pedestal, nor in the player's hands.
   * @param index the question, from 0
   * @param left the object
   * @returns true when it is drawn on the floor
   */
  itemOnFloor(index: number, left: string): boolean {
    const response = this.visibleSceneAnswer(index);
    const onPedestal = this.pedestals(index).some(right => occupantOf(response, right) === left);
    return !onPedestal && !this.carriesItem(index, left);
  }

  /**
   * The object on a pedestal, for the template and the sign.
   * @param index the question, from 0
   * @param right the pedestal
   * @returns the left element on it, or null when it is empty
   */
  occupant(index: number, right: string): string | null {
    return occupantOf(this.visibleSceneAnswer(index), right);
  }

  /** Keeps the saved answer intact while the scene reveals its objects one at a time. */
  private visibleSceneAnswer(index: number): unknown {
    const replay = this.answerReplay() ?? this.dialogScene();
    return replay?.question === index
      ? replay.response
      : this.answers()[this.questions()[index].itemVersionId];
  }

  /**
   * Puts the carried object on a pedestal, sending the one it held back to the
   * floor, or takes the object off it when the hands are empty. In
   * `FORWARD_ONLY` the question locks once every object is on a pedestal.
   * @param index the question, from 0
   * @param right the pedestal
   */
  private usePedestal(index: number, right: string): void {
    const response = this.answers()[this.questions()[index].itemVersionId];
    const carried = this.carried();
    if (carried) {
      if (carried.kind !== 'item' || carried.question !== index) {
        return;
      }
      const next = withDelivery(response, carried.left, right);
      this.carried.set(null);
      this.emitAnswer(index, next);
      const lefts = this.stations()[index]?.spots.filter(spot => spot.kind === 'item') ?? [];
      const placed = lefts.filter(
        spot =>
          spot.kind === 'item' &&
          this.pedestals(index).some(r => occupantOf(next, r) === spot.left),
      );
      if (placed.length === lefts.length) {
        this.markVisited(index);
      }
      return;
    }
    const holder = occupantOf(response, right);
    if (holder !== null) {
      this.carried.set({ kind: 'item', question: index, left: holder, label: holder });
      this.emitAnswer(index, withDelivery(response, holder, ''));
    }
  }

  /**
   * The letter of the pedestal an object is on.
   * @param index the question, from 0
   * @param left the object
   * @returns the pedestal's letter, or null when it is on none
   */
  pedestalOf(index: number, left: string): string | null {
    const spot = this.stations()[index]?.spots.find(
      candidate => candidate.kind === 'pedestal' && this.occupant(index, candidate.right) === left,
    );
    return spot?.kind === 'pedestal' ? spot.letter : null;
  }

  /** The right elements of a matching question, one per pedestal. */
  private pedestals(index: number): string[] {
    return (this.stations()[index]?.spots ?? []).flatMap(spot =>
      spot.kind === 'pedestal' ? [spot.right] : [],
    );
  }

  /**
   * The scrolls of an order picked up so far, in order. Without one picked up
   * here, a saved full order (from a draft or from the dialog) counts as all of
   * them collected.
   * @param index the question, from 0
   * @returns the elements collected, in order
   */
  collectedOf(index: number): readonly string[] {
    const replay = this.answerReplay() ?? this.dialogScene();
    if (replay?.question === index) {
      return replay.collected;
    }
    const items = this.orderItems(index);
    const saved = savedOrder(this.answers()[this.questions()[index].itemVersionId], items);
    const local = this.collected()[index];
    // The dialog may have changed the order since: the local one only holds while it matches.
    return local?.every((item, i) => saved[i] === item) ? local : saved;
  }

  /**
   * The order the sign shows: the scrolls collected, then the ones left, in
   * the order they lie on the floor, which is where they go if not collected.
   * @param index the question, from 0
   * @returns each element in its place, and whether it was collected
   */
  scrollOrder(index: number): { item: string; collected: boolean }[] {
    const collected = this.collectedOf(index);
    return [
      ...collected.map(item => ({ item, collected: true })),
      ...this.orderItems(index)
        .filter(item => !collected.includes(item))
        .map(item => ({ item, collected: false })),
    ];
  }

  /**
   * Picks up a scroll: it goes next in the order. In `FORWARD_ONLY` the
   * question locks once every scroll was picked up.
   * @param index the question, from 0
   * @param item the element on the scroll
   */
  private collect(index: number, item: string): void {
    const collected = this.collectedOf(index);
    if (collected.includes(item)) {
      return;
    }
    const next = [...collected, item];
    this.setCollected(index, next);
    if (next.length === this.orderItems(index).length) {
      this.markVisited(index);
    }
  }

  private setCollected(index: number, collected: readonly string[]): void {
    this.collected.update(current => ({ ...current, [index]: collected }));
    this.emitAnswer(index, withCollected(this.orderItems(index), collected));
  }

  /** The elements of an order, in the order they lie on the floor. */
  private orderItems(index: number): string[] {
    return (this.stations()[index]?.spots ?? []).flatMap(spot =>
      spot.kind === 'scroll' ? [spot.item] : [],
    );
  }

  /**
   * Puts the carried plank in a hole of its own gap, or takes out the plank in
   * it when the hands are empty. A plank of another hole does not fit.
   * @param index the question, from 0
   * @param gap the hole
   */
  private useHole(index: number, gap: number): void {
    const station = this.stations()[index];
    const response = this.answers()[this.questions()[index].itemVersionId];
    const holes = station?.spots.filter(spot => spot.kind === 'hole').length ?? 0;
    const carried = this.carried();
    if (carried) {
      if (carried.kind !== 'plank' || carried.question !== index || carried.gap !== gap) {
        return;
      }
      const next = withPlank(response, holes, gap, carried.option);
      this.carried.set(null);
      this.emitAnswer(index, next);
      const filled = Array.from({ length: holes }, (_, hole) => placedPlank(next, hole));
      if (filled.every(option => option !== -1)) {
        this.markVisited(index);
      }
      return;
    }
    const placed = placedPlank(response, gap);
    const plank = station?.spots.find(
      spot => spot.kind === 'plank' && spot.gap === gap && spot.option === placed,
    );
    if (plank?.kind === 'plank') {
      this.carried.set({ kind: 'plank', question: index, gap, option: placed, label: plank.label });
      this.emitAnswer(index, withPlank(response, holes, gap, -1));
    }
  }

  /**
   * The hint over the player at a spot.
   * @param index the question, from 0
   * @param spotIndex the spot, from 0
   * @returns what pressing E would do there
   */
  private spotPrompt(index: number, spotIndex: number): string | null {
    const spot = this.stations()[index]?.spots[spotIndex];
    if (!spot) {
      return null;
    }
    const say = (key: string, params?: Record<string, string | number>): string =>
      this.i18n.t(`arcadeWalkway.prompt.${key}`, params);
    if (spot.kind === 'typewriter' || spot.kind === 'calculator' || spot.kind === 'lectern') {
      if (this.machineLocked(index)) {
        return say('answered');
      }
      return say(spot.kind);
    }
    if (this.isLocked(index) || this.disabled()) {
      return say('answered');
    }
    const response = this.answers()[this.questions()[index].itemVersionId];
    const carried = this.carried();
    if (spot.kind === 'door') {
      if (spot.options) {
        return say(isChosen(spot, response) ? 'checkpointChange' : 'checkpointOpen');
      }
      return isChosen(spot, response)
        ? say('doorChosen', { letter: spot.letter, label: this.propCode(index, spotIndex) })
        : say('doorEnter', { letter: spot.letter, label: this.propCode(index, spotIndex) });
    }
    if (spot.kind === 'plank') {
      return this.carriesPlank(index, spot.gap, spot.option)
        ? say('plankDrop', { label: this.propCode(index, spotIndex) })
        : say('plankGrab', { label: this.propCode(index, spotIndex) });
    }
    if (spot.kind === 'item') {
      if (this.carriesItem(index, spot.left)) {
        return say('itemDrop', { item: this.propCode(index, spotIndex) });
      }
      const on = this.pedestalOf(index, spot.left);
      return on
        ? say('itemOn', { place: on })
        : say('itemGrab', { item: this.propCode(index, spotIndex) });
    }
    if (spot.kind === 'pedestal') {
      const holder = this.occupant(index, spot.right);
      if (carried) {
        if (carried.kind !== 'item' || carried.question !== index) {
          return say('wrongPlace');
        }
        return holder
          ? say('pedestalSwap', {
              holder: this.itemCode(index, holder) ?? '',
              carried: this.carriedCode(carried),
              letter: spot.letter,
            })
          : say('pedestalPut', { carried: this.carriedCode(carried), letter: spot.letter });
      }
      return holder
        ? say('pedestalTake', { holder: this.itemCode(index, holder) ?? '', letter: spot.letter })
        : say('pedestalBring');
    }
    if (spot.kind === 'scroll') {
      const collected = this.collectedOf(index);
      const place = collected.indexOf(spot.item);
      return place === -1
        ? say('scrollCollect', { item: this.propCode(index, spotIndex), n: collected.length + 1 })
        : say('scrollDone', { n: place + 1 });
    }
    if (spot.kind === 'altar') {
      return say(this.collectedOf(index).length > 0 ? 'altarReturn' : 'altarCollect');
    }
    if (carried) {
      if (carried.kind !== 'plank') {
        return say('wrongPlace');
      }
      return carried.question === index && carried.gap === spot.gap
        ? say('plankPut', { carried: this.carriedCode(carried) })
        : say('plankOther');
    }
    const word = this.plankIn(index, spot.gap);
    return word
      ? say('plankTake', { word: this.plankCode(index, spot.gap) ?? '' })
      : say('plankBring');
  }

  private emitAnswer(index: number, response: unknown): void {
    this.answer.emit({ itemVersionId: this.questions()[index].itemVersionId, response });
  }

  /**
   * Closes a question for good: its character counts as talked to. In `FORWARD_ONLY` it also
   * tells the page the answer is fixed.
   * @param index the question, from 0
   */
  private markVisited(index: number): void {
    if (this.fixedQuestions().has(index)) {
      return;
    }
    this.visited.update(current => new Set(current).add(index));
    if (this.navigation() === 'FORWARD_ONLY') {
      this.committed.emit(index);
    }
  }

  /** The door asks whether to submit; the player stops. */
  askToExit(): void {
    if (this.deliveryClosed()) return;
    this.waitingAtDoor.set(false);
    this.standingAtLast.set(false);
    this.direction.set(0);
    this.climb.set(0);
    this.stopWalking();
    // The kit's confirmation moves the focus in by itself, onto "Seguir jugando"; the panel of
    // the autopilot is ours, so the focus goes in by hand.
    this.confirmingExit.set(true);
    afterNextRender(() => this.exitBox()?.nativeElement.focus(), { injector: this.injector });
  }

  /** Whether the student can go back to any question: only in `FREE`, and while the attempt is open. */
  readonly canJump = computed(
    () =>
      this.autopilot() &&
      this.navigation() === 'FREE' &&
      !this.submitted() &&
      !this.disabled() &&
      this.answerReplay() === null,
  );

  /** One chip of the HUD per question: answered or not, and the one the player is at. */
  readonly questionChips = computed(() => {
    const at = this.openIndex() ?? this.reachedQuestion();
    return this.questions().map((question, index) => ({
      number: index + 1,
      answered: this.isAnswered(question.itemVersionId),
      current: index === at,
      // Each chip takes its mark when the tour reaches its character, not all at once.
      outcome: this.outcomeOf(index),
    }));
  });

  /**
   * Walks to any question by itself from wherever the player is: closes the dialog or the exit
   * panel that is open and stops the walk in progress. Only in `FREE`.
   * @param index the question, from 0
   */
  jumpTo(index: number): void {
    if (!this.canJump() || this.isLocked(index)) {
      return;
    }
    const open = this.openIndex();
    if (open !== null) {
      this.markVisited(open);
      this.openIndex.set(null);
    }
    this.confirmingExit.set(false);
    this.stopAutoWalk();
    // HUD numbers are direct shortcuts, independent of ladders and intermediate platforms.
    this.placeOnGround(this.questionStandX(index, -1));
    this.facingLeft.set(false);
    this.openDialog(index);
  }

  /** Whether the closing scene of the delivery is playing: the result waits for it. */
  readonly closing = signal(false);

  readonly rescuePending = signal(false);
  readonly hasSpecialFinale = computed(() =>
    ['ZOMBIE', 'DESERT', 'CEMETERY', 'SNOW', 'PIRATE_ISLAND', 'JAPAN', 'LAVA', 'SPACE'].includes(
      this.art().key,
    ),
  );
  readonly rescueActive = signal(false);
  private readonly lavaCurtainSkipped = signal(false);
  private rescueSawSending = false;
  private readonly rescueSkipButton = viewChild<ElementRef<HTMLButtonElement>>('rescueSkip');
  /** Whole art pixels, capped so the helicopter fits narrow viewports. */
  readonly rescuePixel = computed(() =>
    Math.max(1, Math.floor(Math.min(this.viewportHeight() / 176, this.viewportWidth() / 230))),
  );

  finishSpecialFinale(): void {
    if (
      this.art().key === 'LAVA' &&
      this.rescuePending() &&
      (!this.submitted() || (this.outcomes() === null && !this.emptySubmission()))
    ) {
      this.lavaCurtainSkipped.set(true);
      this.rescueActive.set(false);
      this.scene()?.nativeElement.focus();
      return;
    }
    this.rescueActive.set(false);
    this.rescuePending.set(false);
    this.entering.set(true);
    this.closing.set(false);
    this.scene()?.nativeElement.focus();
  }

  /** Where the envelope starts, for the template. */
  protected readonly handHeight = ENVELOPE_HAND_CQH;

  /** Whether the envelope is on its way to the slot of the finale. */
  readonly posting = signal(false);

  /** Whether the envelope already went in, so the finale is lit. */
  private readonly landed = signal(false);

  /**
   * Whether the finale shows its lit picture: after the envelope went in, or once the quiz is handed
   * in. A finale without an envelope lights as soon as the delivery starts, as the door opens.
   */
  readonly finaleLit = computed(() => {
    const finale = this.art().finale;
    if (!finale?.imageLit) {
      return false;
    }
    if (finale.envelope) {
      return this.landed() || (this.submitted() && !this.posting() && !this.closing());
    }
    return this.submitted() || this.closing();
  });

  /** Whether the player already went into the door. */
  private readonly entering = signal(false);

  /** Whether the player is out of sight, gone through the door of a delivery. */
  readonly playerGone = computed(() => this.entering() && (this.closing() || this.submitted()));

  /**
   * "Entregar": the page submits. With the autopilot the player also goes on through the door and
   * fades into it, and the result waits for that, so the scene closes before the grade shows.
   */
  confirmExit(): void {
    if (this.deliveryClosed()) {
      this.confirmingExit.set(false);
      return;
    }
    if (
      this.hasSpecialFinale() &&
      (this.rescuePending() || this.rescueActive() || this.submitted())
    )
      return;
    this.confirmingExit.set(false);
    this.emptySubmission.set(this.questions().length > 0 && this.answeredCount() === 0);
    if (this.hasSpecialFinale()) {
      this.stopWalking();
      this.stopAutoWalk();
      this.rescueSawSending = false;
      this.closing.set(true);
      this.rescuePending.set(true);
      this.lavaCurtainSkipped.set(false);
      if (this.art().key === 'LAVA' && !this.prefersReducedMotion()) {
        this.rescueActive.set(true);
        afterNextRender(() => this.rescueSkipButton()?.nativeElement.focus(), {
          injector: this.injector,
        });
      }
      this.exit.emit();
      afterNextRender(
        () => {
          if (this.rescuePending() && !this.submitted() && this.delivery() === 'idle') {
            this.rescuePending.set(false);
            this.rescueActive.set(false);
            this.lavaCurtainSkipped.set(false);
            this.closing.set(false);
          }
        },
        { injector: this.injector },
      );
      return;
    }
    this.exit.emit();
    if (this.autopilot()) {
      this.closing.set(true);
      if (this.art().finale?.envelope) {
        this.postEnvelope();
        return;
      }
      this.autoWalkTo(
        this.doorX() + DOOR_ENTER_PX,
        () => {
          this.entering.set(true);
          this.enactTimer = setTimeout(() => this.closing.set(false), DOOR_FADE_MS);
        },
        EXIT_LEG_SECONDS,
      );
      return;
    }
    this.scene()?.nativeElement.focus();
  }

  /**
   * The delivery to a mailbox: the player stays where it is and posts the envelope, the slot lights
   * when it goes in, and the result waits a moment for the lit slot to be seen.
   */
  private postEnvelope(): void {
    this.landed.set(false);
    this.posting.set(true);
    this.enactTimer = setTimeout(() => {
      this.landed.set(true);
      this.posting.set(false);
      this.enactTimer = setTimeout(() => this.closing.set(false), SLOT_LIT_HOLD_MS);
    }, ENVELOPE_MS);
  }

  /** "Seguir jugando" or Esc: back to the walkway, in front of the door. */
  cancelExit(): void {
    this.confirmingExit.set(false);
    this.scene()?.nativeElement.focus();
    if (this.autopilot()) {
      // Back to the first question left without an answer, when there is one to go back to.
      const unanswered = this.questions().findIndex(
        (question, index) => !this.isAnswered(question.itemVersionId) && !this.isLocked(index),
      );
      if (unanswered !== -1) {
        this.goToQuestion(unanswered);
      } else {
        // Everything is answered: the player still goes back to the last question it can reach and
        // opens its dialog by itself, so "Seguir jugando" never leaves the student pressing E. Closing
        // the dialog sends the player on to the door again, as after any other question.
        let reachable = this.questions().length - 1;
        while (reachable >= 0 && this.isLocked(reachable)) {
          reachable--;
        }
        if (reachable !== -1) {
          this.goToQuestion(reachable);
        } else {
          // No question can be gone back to (they are all fixed): wait at the door.
          this.waitingAtDoor.set(true);
        }
      }
    }
  }

  /**
   * The student typed a number on the calculator: it is the answer, and the machine closes.
   * @param value the number on the display
   */
  confirmCalculator(value: number): void {
    this.answerMachine({ value });
  }

  /**
   * The student typed a text on the typewriter: it is the answer, and the machine closes.
   * An empty sheet is no answer, as in the dialog.
   * @param text the text on the sheet
   */
  confirmTypewriter(text: string): void {
    this.answerMachine(text.trim() === '' ? undefined : { answer: text });
  }

  /**
   * Saves the answer typed on a machine through the same path as the dialog, marks the
   * question as answered, and closes the machine.
   * @param response the answer, in the shape the corrector reads, or undefined to clear it
   */
  private answerMachine(response: unknown): void {
    const index = this.machineIndex();
    if (index === null || this.machineLocked(index)) {
      return;
    }
    if (this.machineClosing()) {
      return;
    }
    const spotIndex = this.machineSpot();
    this.answerSpot(index, blankOf(this.stations()[index]?.spots[spotIndex ?? -1]), response);
    if (response === undefined) {
      this.closeMachine();
      return;
    }
    // The answer is in: the machine stays for a moment, with the "sent" mark over it, and then it
    // and the character's sign go away by themselves, so nothing is left to dismiss.
    this.showSentMark();
    this.machineClosing.set(true);
    this.machineTimer = setTimeout(() => {
      this.closeMachine();
      this.closeSign();
    }, MACHINE_CLOSE_MS);
  }

  /** Shows the "sent" mark over the scene for a moment, so the student knows the answer left. */
  private showSentMark(): void {
    clearTimeout(this.sentTimer);
    this.sentMark.set(true);
    this.sentTimer = setTimeout(() => this.sentMark.set(false), SENT_MARK_MS);
  }

  /** The "Entregar" button of a machine: the open pad sends what it holds, as Enter does. */
  deliverMachine(): void {
    (this.calculatorPad() ?? this.typewriterPad() ?? this.parchmentPad())?.send();
  }

  /**
   * Saves the answer a spot gives: the whole answer of its question, or only the blank it
   * belongs to in a `CLOZE` (the other blanks keep theirs). A question closes once its whole
   * answer is there: at once for a whole question, at its last blank for a `CLOZE`.
   * @param index the question, from 0
   * @param gap the blank of a `CLOZE`, or undefined for a whole question
   * @param response the answer of the spot, in the shape the corrector reads
   */
  private answerSpot(index: number, gap: number | undefined, response: unknown): void {
    if (gap === undefined) {
      this.emitAnswer(index, response);
      this.markVisited(index);
      return;
    }
    const next = withClozeBlank(
      this.answers()[this.questions()[index].itemVersionId],
      gap,
      response,
    );
    this.emitAnswer(index, next);
    if (clozeComplete(next, blankCountOf(this.stations()[index]?.spots ?? []))) {
      this.markVisited(index);
    }
  }

  /** Abre el selector del cofre sin crear ni modificar una respuesta. */
  openChoiceSelector(index: number): void {
    const spot = this.stations()[index]?.spots[0];
    if (spot?.kind !== 'door' || !spot.options || this.disabled() || this.isLocked(index)) return;
    const saved = this.answers()[this.questions()[index].itemVersionId];
    const position = spot.options.findIndex(
      option => JSON.stringify(option.response) === JSON.stringify(saved),
    );
    this.choiceValue.set(position < 0 ? undefined : String(position));
    this.direction.set(0);
    this.stopWalking();
    this.choiceIndex.set(index);
    // The chest spills its gold as it opens, not when the answer is confirmed.
    if (this.art().key !== 'CEMETERY' && !this.hasIndependentCheckpoint()) this.spillGold(index);
  }

  /** Confirma la opción por la misma ruta de guardado de las puertas anteriores. */
  confirmChoice(): void {
    const index = this.choiceIndex();
    const position = Number(this.choiceValue());
    const spot = index === null ? undefined : this.stations()[index]?.spots[0];
    if (
      index === null ||
      this.choiceValue() === undefined ||
      spot?.kind !== 'door' ||
      !spot.options?.[position] ||
      this.disabled() ||
      this.isLocked(index)
    )
      return;
    this.setChestsUnopened(index, false);
    this.answerSpot(index, undefined, spot.options[position].response);
    if (this.art().key === 'CEMETERY') this.spillGold(index);
    this.closeChoiceSelector();
  }

  /**
   * Hace que el cofre de la pregunta tire su oro. Pasa una sola vez por pregunta: si en modo libre
   * el alumno reabre el selector y cambia la elección, el cofre cambia pero no vuelve a tirar oro.
   * @param index la pregunta, desde 0
   */
  private spillGold(index: number): void {
    if (this.goldSpent.has(index)) {
      return;
    }
    this.goldSpent.add(index);
    if (
      this.art().key !== 'MEADOW' &&
      this.art().key !== 'DESERT' &&
      this.art().key !== 'CEMETERY'
    ) {
      this.sound.coins();
    }
    this.goldPlaying.update(current => new Set(current).add(index));
    this.goldTimers.push(
      setTimeout(() => {
        this.goldPlaying.update(current => {
          const next = new Set(current);
          next.delete(index);
          return next;
        });
      }, GOLD_MS),
    );
  }

  /** Cierra el selector sin responder cuando no hubo confirmación. */
  closeChoiceSelector(): void {
    this.choiceIndex.set(null);
    this.choiceValue.set(undefined);
  }

  /**
   * The student sealed a text on the lectern: it is the answer, and the parchment closes.
   * A blank parchment is no answer, as in the dialog.
   * @param text the text on the parchment
   */
  confirmParchment(text: string): void {
    this.answerMachine(text.trim() === '' ? undefined : { answer: text });
  }

  /**
   * Closes the machine without answering: the question stays as it was. E opens it with no sign
   * first, so a stray Escape must not lock the question in `FORWARD_ONLY`.
   */
  closeMachine(): void {
    clearTimeout(this.machineTimer);
    this.machineClosing.set(false);
    this.machineIndex.set(null);
    this.machineSpot.set(null);
    this.scene()?.nativeElement.focus();
  }

  /** Switches the machines' sound on or off, and remembers the choice. */
  toggleSound(): void {
    this.sound.setEnabled(!this.soundOn());
  }

  /** The question whose "Omitir" is waiting for confirmation (only in `FORWARD_ONLY`), or null. */
  readonly skipWarning = signal<number | null>(null);

  /**
   * Skips the open question without answering it. In `FREE` it only moves on: the student can come
   * back whenever they want. In `FORWARD_ONLY` the first press warns that the question stays
   * incomplete and is worth 0, and the second one moves on for good.
   */
  skipQuestion(): void {
    const index = this.openIndex();
    if (index === null || this.isAnswered(this.questions()[index].itemVersionId)) {
      return;
    }
    if (this.navigation() === 'FORWARD_ONLY' && this.skipWarning() !== index) {
      this.skipWarning.set(index);
      return;
    }
    this.skipWarning.set(null);
    this.closeDialog();
  }

  /** Goes back to the question from the warning of "Omitir". */
  cancelSkip(): void {
    this.skipWarning.set(null);
  }

  /** Closes the dialog: the character counts as talked to. */
  closeDialog(): void {
    if (this.reviewIndex() !== null) {
      this.closeReview();
      return;
    }
    // Escape on the warning of "Omitir" goes back to the question instead of locking it.
    if (this.skipWarning() !== null) {
      this.skipWarning.set(null);
      return;
    }
    const index = this.openIndex();
    if (index === null) {
      return;
    }
    this.markVisited(index);
    this.openIndex.set(null);
    this.scene()?.nativeElement.focus();
    this.enactAnswer(index, () => this.resumeAutopilot(index));
  }

  /**
   * Jumps in front of the next character still to talk to and talks to it as
   * E does, or goes to the door. It is the way through for whoever does not
   * want to, or cannot, walk. A question answered on the scene (doors, a
   * bridge, scrolls, crates, a machine) shows its sign, not the dialog: the
   * student answers it on the scene. An empty hole of a bridge on the way is
   * not jumped over: its character comes first.
   */
  goToNext(): void {
    // The button is gone once submitted; this keeps a stale click from opening a question.
    if (this.submitted()) {
      return;
    }
    const target = this.nextTarget();
    const destination = target === 'door' ? this.doorX() : this.npcX(target);
    // An empty hole ahead stops the jump: the character whose bridge it is comes first.
    const hole = this.blocked().find(
      stretch => stretch.from >= this.playerX() && stretch.from < destination,
    );
    if (hole) {
      this.talkTo(hole.question);
    } else if (target === 'door') {
      this.placeOnGround(this.exitStandX());
      this.scene()?.nativeElement.focus();
    } else {
      this.talkTo(target);
    }
  }

  /** Salta al lado del personaje desde el lado de llegada y abre su cartel o diálogo. */
  private talkTo(index: number): void {
    const npc = this.npcX(index);
    const side = this.playerX() <= npc ? -1 : 1;
    this.placeOnGround(this.questionStandX(index, side));
    this.facingLeft.set(side > 0);
    this.talkOrShowSign(index);
    if (this.signIndex() === index) {
      this.scene()?.nativeElement.focus();
    }
  }

  /**
   * Keeps the visible width for the camera and the spacing. A zero comes from
   * a scene that is not laid out (a hidden tab): keeping the last width avoids a
   * stuck camera. When the layout changes, the player stays at the same
   * distance from the nearest character or door, so a resize never takes them
   * out of reach.
   * @param width the scene width in pixels
   * @param height the scene height in pixels, to size the ship; the last one when omitted
   */
  measure(width: number, height = this.viewportHeight()): void {
    if (width <= 0) {
      return;
    }
    const before = this.anchors();
    const x = this.playerX();
    const conversation = this.openIndex();
    const conversationX = conversation === null ? null : this.npcX(conversation);
    this.viewportWidth.set(width);
    if (height > 0) {
      this.viewportHeight.set(height);
    }
    if (conversation !== null && conversationX !== null) {
      const side = x <= conversationX ? -1 : 1;
      this.placeOnGround(this.questionStandX(conversation, side));
      return;
    }
    const after = this.anchors();
    let nearest = 0;
    before.forEach((anchor, i) => {
      if (Math.abs(x - anchor) < Math.abs(x - before[nearest])) {
        nearest = i;
      }
    });
    this.placeOnGround(after[nearest] + (x - before[nearest]));
  }

  /**
   * The level of the walkway at `x`, for the points that stand on it.
   * @param x the position on the line, in px
   * @returns the level, where 1 is one step of the walkway
   */
  protected levelOf(x: number): number {
    return levelAt(this.terrain(), x);
  }

  /**
   * Where a point of the line is drawn, from the left of the world.
   * @param x the position on the line, in px
   * @param level the level of the point on the line
   * @returns the CSS `left` in px
   */
  protected screenLeft(x: number, level = 0): number {
    return this.levelLayout().project(x, level).left;
  }

  /**
   * The CSS height of a point of the line: the floor, raised by where the layout draws it.
   * @param x the position on the line, in px
   * @param level the level of the point on the line
   * @returns a CSS `calc()` in `cqh`
   */
  protected screenLift(x: number, level: number): string {
    return this.liftLevel(this.levelLayout().project(x, level).bottomLevel);
  }

  /**
   * The CSS height of something standing at a screen level: the floor, raised by the levels.
   * @param level the level, where 1 is one step of the walkway
   * @returns a CSS `calc()` in `cqh`
   */
  liftLevel(level: number): string {
    return `calc(var(--floor) + ${level * this.levelStep()}cqh)`;
  }

  /**
   * The CSS bottom of the hint over the player: above their head, raised by where they are drawn.
   * @returns a CSS `calc()` in `cqh`
   */
  promptBottom(): string {
    const drawn = this.levelLayout().project(this.playerX(), this.playerLevel()).bottomLevel;
    // Never above 46cqh: the question sign takes the top 43cqh, and the hint must not cover it (H4).
    return `min(calc(43cqh + ${drawn * this.levelStep()}cqh), ${PROMPT_CEILING}cqh)`;
  }

  /**
   * A length of the scene's pixels, for the art that is drawn at its own scale.
   * @param count how many background pixels
   * @returns the length in `cqh`, without its unit
   */
  pixels(count: number): number {
    return count * (this.art().props?.pixel ?? 0);
  }

  /**
   * Whether a hole ends its bridge on one side: no hole stands next to it there.
   * @param index the question, from 0
   * @param spot the hole
   * @param side -1 for the start of the bridge, 1 for its end
   * @returns true when the stretch of this hole meets the cliff on that side
   */
  isBridgeEnd(index: number, spot: number, side: -1 | 1): boolean {
    return this.stations()[index]?.spots[spot + side]?.kind !== 'hole';
  }

  /**
   * A picture of the scene's pit art, as a CSS url.
   * @param part the animated surface or its glints
   * @returns the url, or null in a scene without that art
   */
  pitImage(part: 'surface' | 'sparkle'): string | null {
    const image = this.pitArt()?.[part];
    return image ? `url(${image})` : null;
  }

  /** Whether the mechanics wear the scene's own art instead of the CSS drawing. */
  readonly skinned = computed(() => this.art().props !== undefined);

  /**
   * The background of one mechanic, when the scene brings its art.
   * @param name which image of the scene's props
   * @returns its CSS `url(...)`, or null to keep the CSS drawing
   */
  prop(name: Exclude<keyof SceneProps, 'pixel'>): string | null {
    const props = this.art().props;
    return props ? `url(${props[name]})` : null;
  }

  /**
   * The CSS `background-size` of several square tiles of one level each.
   * @param count how many background images share it
   * @returns one `auto <level>cqh` per image
   */
  tileSizes(count: number): string {
    return Array.from({ length: count }, () => `auto ${this.levelStep()}cqh`).join(', ');
  }

  /**
   * How tall a ladder is drawn: from its low level to a bit over its high one, to show where to climb.
   * @param ladder the ladder
   * @returns its height in cqh
   */
  ladderHeight(ladder: Ladder): number {
    return (ladder.high - ladder.low + LADDER_OVERHANG) * this.levelStep();
  }

  /**
   * The mark of a character's bubble: its outcome once revealed, else ✓ when answered and ? when not.
   * @param index the question, from 0
   * @returns the mark to show
   */
  bubbleMark(index: number): string {
    const outcome = this.outcomeOf(index);
    if (outcome) {
      return OUTCOME_MARKS[outcome];
    }
    return this.isAnswered(this.questions()[index].itemVersionId) ? '✓' : '?';
  }

  /**
   * The outcome of a character's question, once the tour has revealed it. Nothing
   * shows before the grade.
   * @param index the question, from 0
   * @returns the outcome, or null while it is hidden
   */
  outcomeOf(index: number): QuestionOutcome | null {
    const outcomes = this.outcomes();
    const question = this.questions()[index];
    if (!outcomes || !question || !this.revealed(index) || !this.correctionVisible()) {
      return null;
    }
    return outcomes[question.itemVersionId] ?? null;
  }

  /**
   * The accessible name of a revealed bubble.
   * @param index the question, from 0
   * @returns the name, or null while the outcome is hidden
   */
  outcomeLabel(index: number): string | null {
    const outcome = this.outcomeOf(index);
    return outcome
      ? this.i18n.t('theoretical.attempt.walkway.outcomeLabel', {
          number: index + 1,
          outcome: this.i18n.t(OUTCOME_NAMES[outcome]),
        })
      : null;
  }

  /**
   * Whether the tour has reached a character: its answer shows once the character is
   * in the middle of the screen or past it, so the student does not see the mark of
   * the answer they are looking at before the camera gets there. The characters too
   * close to the start to reach the middle show when the camera arrives there.
   * @param index the question, from 0
   * @returns true when its outcome is revealed
   */
  revealed(index: number): boolean {
    if (this.tourDone()) {
      return true;
    }
    const camera = this.tourX();
    return camera !== null && camera <= Math.max(this.npcX(index) - this.viewportWidth() / 2, 0);
  }

  /**
   * Starts the tour back from the camera's place, once. Under reduced motion, or
   * without animation frames, the camera stays where it is and every outcome shows.
   */
  private startTour(): void {
    this.tourStarted = true;
    if (this.prefersReducedMotion() || typeof requestAnimationFrame === 'undefined') {
      this.finishTour();
      return;
    }
    const start = this.cameraX();
    this.tourX.set(start);
    this.tourSpeed = Math.max(TOUR_SPEED, start / TOUR_MAX_SECONDS);
    this.tourLastTime = performance.now();
    this.tourFrame = requestAnimationFrame(time => this.stepTour(time));
  }

  /**
   * Moves the camera toward the start of the walkway, one frame at a time, until it arrives.
   * It stands still for a while at each character it reveals.
   * @param time the frame time, in ms
   */
  private stepTour(time: number): void {
    const camera = this.tourX();
    if (camera === null) {
      return;
    }
    // A long pause (a hidden tab) must not jump the camera across the walkway.
    const seconds = Math.min(Math.max((time - this.tourLastTime) / 1000, 0), 0.05);
    this.tourLastTime = time;
    if (time < this.tourPauseUntil) {
      this.tourFrame = requestAnimationFrame(later => this.stepTour(later));
      return;
    }
    const next = Math.max(camera - this.tourSpeed * seconds, 0);
    this.tourX.set(next);
    this.pauseAtNewReveals(time);
    // At the start the camera still waits for the last characters it revealed, then the sign falls.
    if (next === 0 && time >= this.tourPauseUntil) {
      this.finishTour();
      return;
    }
    this.tourFrame = requestAnimationFrame(later => this.stepTour(later));
  }

  /**
   * Stops the camera for a while at the characters the last move revealed. With many
   * questions each stop is shorter, so all the stops together stay within a few seconds.
   * @param time the frame time, in ms
   */
  private pauseAtNewReveals(time: number): void {
    const pauseMs = Math.min(TOUR_PAUSE_MS, TOUR_PAUSES_MS / this.questions().length);
    this.questions().forEach((_, index) => {
      if (!this.tourRevealed.has(index) && this.revealed(index)) {
        this.tourRevealed.add(index);
        this.tourPauseUntil = time + pauseMs;
      }
    });
  }

  /** Abre las respuestas enviadas encima de la escena, desde el cartel final. */
  seeDetail(): void {
    if (!this.correctionVisible() && !this.submittedAnswersVisible()) return;
    if (!this.rescueActive() && this.tourDone() && this.questions().length > 0)
      this.reviewIndex.set(0);
  }

  /** Cierra el panel; la directiva de foco devuelve el teclado al cartel final. */
  closeReview(): void {
    this.reviewIndex.set(null);
  }

  /** Navega sin salir de la lista de preguntas. */
  moveReview(step: -1 | 1): void {
    const index = this.reviewIndex();
    if (index !== null)
      this.reviewIndex.set(Math.max(0, Math.min(this.questions().length - 1, index + step)));
  }

  /** Ends the tour: the camera follows the player again and every outcome shows. */
  private finishTour(): void {
    this.tourFrame = null;
    this.tourX.set(null);
    this.tourDone.set(true);
    // Jumping back to the ship would hide the outcomes the tour just showed.
    this.tourHold.set(true);
    if (this.emptySubmission()) {
      afterNextRender(() => this.finishSign()?.nativeElement.focus({ preventScroll: true }), {
        injector: this.injector,
      });
    }
  }

  private stopTour(): void {
    if (this.tourFrame !== null) {
      cancelAnimationFrame(this.tourFrame);
      this.tourFrame = null;
    }
  }

  /** Whether the student asked the system for less motion. */
  private prefersReducedMotion(): boolean {
    return (
      typeof window.matchMedia === 'function' &&
      window.matchMedia('(prefers-reduced-motion: reduce)').matches
    );
  }

  /** Starts the walking loop, if it is not running yet. Once submitted the player stays put. */
  startWalking(): void {
    if (this.submitted()) {
      return;
    }
    this.tourHold.set(false);
    if (this.frame !== null || typeof requestAnimationFrame === 'undefined') {
      return;
    }
    this.lastTime = performance.now();
    this.frame = requestAnimationFrame(time => this.step(time));
  }

  private step(time: number): void {
    const moving = this.direction() !== 0 || this.climb() !== 0 || this.playerMode() !== 'walk';
    if (!moving || this.busy() || this.submitted()) {
      this.frame = null;
      return;
    }
    // A long pause (a hidden tab) must not teleport the player.
    this.advance(Math.min((time - this.lastTime) / 1000, 0.05));
    this.lastTime = time;
    this.frame = requestAnimationFrame(next => this.step(next));
  }

  /**
   * Moves the player in the current direction, inside the walkway, never into
   * an empty hole and, in `FORWARD_ONLY`, never past the next character to talk to.
   * @param seconds how much time passed since the last move
   */
  advance(seconds: number): void {
    const direction = this.direction();
    const x = this.playerX();
    const reach =
      direction === 0
        ? x
        : Math.min(
            Math.max(x + direction * SPEED * this.speedFactor() * seconds, START_X),
            this.maxX(),
          );
    const targetX = stopAtBlocked(x, reach, this.blocked());
    const next = stepPlayer(
      this.terrain(),
      this.playerState(),
      { targetX, climb: this.climb() },
      seconds,
    );
    this.playerX.set(next.x);
    this.playerLevel.set(next.level);
    this.playerMode.set(next.mode);
    this.playerLadder.set(next.ladder);
    if (direction !== 0 && next.mode === 'walk') {
      this.facingLeft.set(direction < 0);
    }
  }

  /**
   * Puts the player on the walkway at `x`, walking, on the level under it.
   * @param x where the player stands, in px
   */
  private placeOnGround(x: number): void {
    this.playerX.set(x);
    this.playerLevel.set(levelAt(this.terrain(), x));
    this.playerMode.set('walk');
    this.playerLadder.set(null);
  }

  /** Keeps the standing point on the character's platform, even with large sprites on tall screens. */
  private questionStandX(index: number, side: -1 | 1): number {
    const npc = this.npcX(index);
    const desired = npc + side * this.talkDistance();
    const platform = this.terrain().segments.find(
      segment => segment.from <= npc && npc < segment.to,
    );
    return platform ? Math.max(platform.from + 1, Math.min(platform.to - 1, desired)) : desired;
  }

  /**
   * Whether the player is at the height of a point of the walkway, so the point is in reach.
   * @param x the point, in px
   * @returns true when the walkway at `x` is the level the player stands on
   */
  private atPlayerLevel(x: number): boolean {
    return levelAt(this.terrain(), x) === this.playerLevel();
  }

  private stopWalking(): void {
    if (this.frame !== null) {
      cancelAnimationFrame(this.frame);
      this.frame = null;
    }
  }

  /**
   * The first character not talked to after the player, else the first one left, else the door.
   * O-6: a question already answered is not pending either, so a reload (which forgets who was
   * talked to) walks to the first question still unanswered, not back to the first one.
   */
  private nextTarget(): number | 'door' {
    const done = new Set(this.fixedQuestions());
    this.questions().forEach((question, index) => {
      if (this.isAnswered(question.itemVersionId)) done.add(index);
    });
    return nextWalkTarget(
      pendingQuestions(this.questions().length, done),
      this.layout(),
      this.playerX(),
      this.navigation(),
    );
  }

  /** Whether the automatic walk already started: it starts once, then the dialogs resume it. */
  private autoStarted = false;

  private autoFrame: number | null = null;

  private enactTimer: ReturnType<typeof setTimeout> | undefined;

  /**
   * Walks to the next character still to talk to, or to the door. The start, the dialogs and the
   * exit confirmation call it to keep the player going by itself.
   */
  private resumeAutopilot(afterIndex?: number): void {
    if (!this.autopilot() || this.submitted() || this.busy() || this.autoFrame !== null) {
      return;
    }
    // Finishing the last question leads to submission; earlier omissions remain in its warning.
    const target = afterIndex === this.questions().length - 1 ? 'door' : this.nextTarget();
    if (target === 'door') {
      this.autoWalkTo(this.exitStandX(), () => this.askToExit());
    } else {
      this.goToQuestion(target);
    }
  }

  /**
   * Walks to a character by itself and opens its dialog there. A question already fixed (in
   * `FORWARD_ONLY`) cannot be gone back to.
   * @param index the question, from 0
   */
  goToQuestion(index: number): void {
    if (this.submitted() || this.isLocked(index) || this.autoFrame !== null) {
      return;
    }
    this.autoWalkTo(
      this.questionStandX(index, -1),
      () => {
        // The walk may have come from the door, facing the start: it talks looking at the character.
        this.facingLeft.set(this.playerX() > this.npcX(index));
        this.openDialog(index);
      },
      undefined,
      () => this.questionStandX(index, -1),
    );
  }

  /**
   * Moves the player along the walkway to a point, jogging, then runs `arrive`. The walk keeps
   * the student's speed but never lasts longer than its limit, so a far character is not far.
   * @param x where the player ends, in world pixels
   * @param arrive what happens once there
   * @param seconds the longest the walk takes; the leg's usual limit when left out
   * @param target recalculates an anchored destination when the scene is resized during the walk
   */
  private autoWalkTo(x: number, arrive: () => void, seconds?: number, target?: () => number): void {
    this.stopAutoWalk();
    this.standingAtLast.set(false);
    const limit = seconds ?? AUTO_LEG_SECONDS;
    const distance = Math.abs(x - this.playerX());
    if (
      distance < 1 ||
      typeof requestAnimationFrame === 'undefined' ||
      this.prefersReducedMotion()
    ) {
      this.placeOnGround(x);
      arrive();
      return;
    }
    const speed = Math.max(SPEED * this.speedFactor(), distance / limit);
    let last = performance.now();
    let stalled = 0;
    const step = (time: number): void => {
      // A long pause (a hidden tab) must not teleport the player.
      const seconds = Math.min((time - last) / 1000, 0.05);
      last = time;
      const before = this.playerX();
      const destination = target?.() ?? x;
      const moved = this.autoStep(destination, speed, seconds);
      stalled = moved ? 0 : stalled + 1;
      if (moved === null || stalled > AUTO_STALL_FRAMES) {
        // Nothing can bring the player there (no ladder, a wall): it is placed, not left stuck.
        this.autoFrame = null;
        this.direction.set(0);
        this.placeOnGround(destination);
        arrive();
        return;
      }
      this.direction.set(
        moved ? (this.playerX() === before ? 0 : Math.sign(destination - before)) : 0,
      );
      if (
        this.playerMode() === 'walk' &&
        this.playerLevel() === levelAt(this.terrain(), destination) &&
        Math.abs(destination - this.playerX()) < 0.5
      ) {
        this.autoFrame = null;
        this.direction.set(0);
        this.placeOnGround(destination);
        arrive();
        return;
      }
      this.autoFrame = requestAnimationFrame(step);
    };
    this.autoFrame = requestAnimationFrame(step);
  }

  /**
   * One frame of the automatic walk: the player walks along their level, goes to the foot of the
   * ladder that leads up to the level of the goal and climbs it rung by rung, and falls down an
   * edge when the goal is lower: the same rules as walking by hand, only the input is decided here.
   * @param x where the walk ends, in world pixels
   * @param speed the pace of the walk, in px per second
   * @param seconds the time of the frame
   * @returns whether the player moved (or is climbing or falling), or null when they cannot get there
   */
  private autoStep(x: number, speed: number, seconds: number): boolean | null {
    const terrain = this.terrain();
    const state = this.playerState();
    const here = state.x;
    const next = stepAutopilot(terrain, state, x, speed * seconds, seconds * this.speedFactor());
    if (next === null) return null;
    this.playerX.set(next.x);
    this.playerLevel.set(next.level);
    this.playerMode.set(next.mode);
    this.playerLadder.set(next.ladder);
    if (next.mode === 'walk' && next.x !== here) {
      this.facingLeft.set(next.x < here);
    }
    return next.mode !== 'walk' || next.x !== here || next.level !== state.level;
  }

  private stopAutoWalk(): void {
    clearTimeout(this.enactTimer);
    if (this.autoFrame !== null) {
      cancelAnimationFrame(this.autoFrame);
      this.autoFrame = null;
    }
    this.direction.set(0);
  }

  /**
   * Shows the answer of a question on the scene once its dialog closes: the player walks to the
   * door (the chest) the student chose, or across the bridge they filled, stops a moment there, and
   * then goes on. Scrolls are collected in the chosen order; crates and planks are carried to their places.
   * @param index the question, from 0
   * @param then what happens once the answer was shown
   */
  private enactAnswer(index: number, then: () => void): void {
    const stops = this.answerStops(index);
    const spots = this.stations()[index]?.spots ?? [];
    const stopSpots = stops.map(x => spots.findIndex((_, spot) => this.spotX(index, spot) === x));
    const response = this.answers()[this.questions()[index]?.itemVersionId];
    const replaying = stops.length > 0;
    if (replaying) {
      this.carried.set(null);
      this.answerReplay.set({ question: index, response: undefined, collected: [] });
    }
    this.dialogScene.set(null);
    const visit = (k: number): void => {
      if (k >= stops.length) {
        if (replaying) {
          if (spots.some(spot => spot.kind === 'scroll')) {
            this.collected.update(current => ({
              ...current,
              [index]: savedOrder(response, this.orderItems(index)),
            }));
          }
          this.carried.set(null);
          this.answerReplay.set(null);
        }
        this.setChestsUnopened(index, false);
        then();
        return;
      }
      this.autoWalkTo(
        stops[k],
        () => {
          if (replaying) {
            const spot = spots[stopSpots[k]];
            if (spot?.kind === 'item') {
              this.carried.set({
                kind: 'item',
                question: index,
                left: spot.left,
                label: spot.left,
              });
            } else if (spot?.kind === 'pedestal') {
              const left = occupantOf(response, spot.right);
              if (left !== null) {
                this.answerReplay.update(replay => ({
                  question: index,
                  response: withDelivery(replay?.response, left, spot.right),
                  collected: replay?.collected ?? [],
                }));
                this.carried.set(null);
              }
            } else if (spot?.kind === 'plank') {
              this.carried.set({
                kind: 'plank',
                question: index,
                gap: spot.gap,
                option: spot.option,
                label: spot.label,
              });
            } else if (spot?.kind === 'hole') {
              const holes = spots.filter(candidate => candidate.kind === 'hole').length;
              this.answerReplay.update(replay => ({
                question: index,
                response: withPlank(
                  replay?.response,
                  holes,
                  spot.gap,
                  placedPlank(response, spot.gap),
                ),
                collected: replay?.collected ?? [],
              }));
              this.carried.set(null);
            } else if (spot?.kind === 'scroll') {
              this.answerReplay.update(replay => ({
                question: index,
                response: replay?.response,
                collected: [...(replay?.collected ?? []), spot.item],
              }));
            }
          }
          if (
            stopSpots[k] === -1 ||
            (spots[stopSpots[k]]?.kind === 'altar' && !this.hasIndependentCheckpoint())
          ) {
            this.setChestsUnopened(index, false);
            if (this.art().key === 'CEMETERY') this.spillGold(index);
          } else {
            this.openChestsAt(index, stops[k]);
          }
          this.enactTimer = setTimeout(() => visit(k + 1), ANSWER_PAUSE_MS / this.speedFactor());
        },
        undefined,
        () =>
          stopSpots[k] === -1 ? this.desertCheckpointX(index) : this.spotX(index, stopSpots[k]),
      );
    };
    visit(0);
  }

  /**
   * Whether a machine took its own answer: the whole one, or the one of its blank in a `CLOZE`.
   * @param spot the machine's spot
   * @param response the saved answer of the question
   * @returns true when the machine has its answer
   */
  private machineAnswered(spot: Spot, response: unknown): boolean {
    const gap = blankOf(spot);
    return (gap === undefined ? response : clozeBlankResponse(response, gap)) !== undefined;
  }

  /**
   * Where the player stops to show the answer of a question: each door the student chose and each
   * hole of a bridge that has its plank, from left to right; then, for an ordering, each scroll in
   * the order they gave; and for a matching, each object followed by the pedestal they put it on.
   * @param index the question, from 0
   * @returns the x of each stop, in world pixels, in the order the player visits them
   */
  private answerStops(index: number): number[] {
    const station = this.stations()[index];
    const response = this.answers()[this.questions()[index]?.itemVersionId];
    if (this.submitted() || response === undefined) {
      return [];
    }
    const spots = station?.spots ?? [];
    const at = (spot: number): number => this.spotX(index, spot);
    const crossed: number[] = [];
    spots.forEach((spot, k) => {
      if (
        (spot.kind === 'door' && !this.hasIndependentCheckpoint() && isChosen(spot, response)) ||
        (spot.kind === 'plank' && placedPlank(response, spot.gap) === spot.option) ||
        (spot.kind === 'hole' && placedPlank(response, spot.gap) !== -1) ||
        (machineMechanic(spot) !== null && this.machineAnswered(spot, response))
      ) {
        crossed.push(at(k));
      }
    });
    const scrolls = spots.some(spot => spot.kind === 'scroll')
      ? savedOrder(response, this.orderItems(index)).flatMap(item => {
          const k = spots.findIndex(spot => spot.kind === 'scroll' && spot.item === item);
          return k === -1 ? [] : [at(k)];
        })
      : [];
    const delivered: number[] = [];
    spots.forEach((spot, k) => {
      const holder = spot.kind === 'pedestal' ? occupantOf(response, spot.right) : null;
      if (holder === null) {
        return;
      }
      const object = spots.findIndex(other => other.kind === 'item' && other.left === holder);
      if (object !== -1) {
        delivered.push(at(object));
      }
      delivered.push(at(k));
    });
    const checkpoint =
      (this.hasScenicCheckpoint() || this.isClozeCheckpoint(index)) &&
      this.hasCheckpointAnswer(index)
        ? this.needsDesertCheckpoint(index)
          ? [this.desertCheckpointX(index)]
          : spots.some(spot => spot.kind === 'altar')
            ? [at(spots.findIndex(spot => spot.kind === 'altar'))]
            : []
        : [];
    return [...crossed.sort((a, b) => a - b), ...scrolls, ...delivered, ...checkpoint];
  }

  private openDialog(index: number): void {
    this.standingAtLast.set(false);
    this.direction.set(0);
    this.climb.set(0);
    this.stopWalking();
    this.openIndex.set(index);
    afterNextRender(() => this.dialogBox()?.nativeElement.focus(), { injector: this.injector });
  }
}
