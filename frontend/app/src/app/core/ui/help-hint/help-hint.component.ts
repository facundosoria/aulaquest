import { OverlayContainer } from '@angular/cdk/overlay';
import { DOCUMENT } from '@angular/common';
import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  ElementRef,
  computed,
  effect,
  inject,
  input,
  linkedSignal,
  signal,
  untracked,
  viewChild,
} from '@angular/core';

import {
  AppearanceService,
  GenericButton,
  GenericIcon,
  GenericPopover,
  GenericStatusIcon,
  GenericTitle,
  PopoverPlacement,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe, type I18nParams } from '../../i18n';
import { TokenStoreService } from '../../services/token-store.service';
import { HELP_MASCOT_SOURCE, HelpMascot, HelpTopic } from './help-hint.models';
import { HelpMascotStage } from './mascot/help-mascot-stage.service';
import { petSpec } from './mascot/help-mascot.catalog';
import type { StageArea } from './mascot/help-mascot.renderer';
import { StaffHintComponent } from './staff-hint.component';

/** Width in px of the place where the mascot stands. */
const MASCOT_WIDTH = 112;
/**
 * Free strip in px between the mascot and the pop. A wide model (the drone) is drawn wider than
 * `MASCOT_WIDTH` and would cover the text of the pop without it.
 */
const MASCOT_CLEARANCE = 40;
/** Width in px of the free column beside the pop: the place of the mascot plus the free strip. */
const MASCOT_COLUMN = MASCOT_WIDTH + MASCOT_CLEARANCE;
/** The pop sits this far from the button when there is a mascot, so the mascot fits between. */
const MASCOT_GAP = MASCOT_COLUMN + 8;
const DEFAULT_GAP = 8;
/**
 * Height in px of the place where the mascot stands. It is fixed: the mascot is scaled to this
 * height, so it looks the same size whatever the height of the pop (more text, longer steps).
 */
const MASCOT_HEIGHT = 220;

/** Below this screen width there is no room beside the pop: the help shows without mascot. */
const MIN_WIDTH_FOR_MASCOT = 560;
/** Width in px of the pop. */
const POP_WIDTH = 288;

/**
 * Info button next to a concept that opens a short help, step by step.
 *
 * Built only from the library: `GenericPopover` (placement, focus, `Esc`, outside click),
 * `GenericStatusIcon` (the "i"), `GenericButton` and `GenericTitle`. The topic comes from the
 * feature (`help-topics.ts`) and every text goes through the translation dictionaries.
 *
 * Keyboard: `Enter` or `→` goes forward, `←` goes back, `Esc` closes and the focus returns to
 * the button. The document is listened to only while the help is open.
 *
 * When an authenticated student has an equipped pet in the 20-pet catalog (`HELP_MASCOT_SOURCE`),
 * the 3D mascot flies in from the info button to stand beside the popover and reacts to each step.
 *
 * The step-by-step help with the mascot is for the student. Whoever has a staff role (professor,
 * manager or admin) gets `StaffHintComponent` instead: all the steps joined in one text, in a quiet
 * tooltip. The screens do not choose: they all write `<app-help-hint>` and this decides by role.
 */
@Component({
  selector: 'app-help-hint',
  standalone: true,
  imports: [
    GenericButton,
    GenericIcon,
    GenericPopover,
    GenericStatusIcon,
    GenericTitle,
    StaffHintComponent,
    TPipe,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  // The pop is opened by a click or a key press, and a mouse over, a touch or the focus always come
  // first: that is when the position of the button is read.
  host: {
    '(pointerenter)': 'refreshAlignment()',
    '(pointerdown)': 'refreshAlignment()',
    '(focusin)': 'refreshAlignment()',
  },
  templateUrl: './help-hint.component.html',
  styleUrl: './help-hint.component.css',
})
export class HelpHintComponent {
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly document = inject(DOCUMENT);
  private readonly overlays = inject(OverlayContainer);
  private readonly root = viewChild<ElementRef<HTMLElement>>('root');

  private readonly i18n = inject(I18nPort);
  private readonly mascotSource = inject(HELP_MASCOT_SOURCE);
  private readonly stage = inject(HelpMascotStage);
  private readonly appearance = inject(AppearanceService);
  private readonly tokenStore = inject(TokenStoreService);

  /**
   * True for anyone with a staff role. It matches the role the shell picks (`primaryRole`: ADMIN,
   * GESTOR, PROFESSOR, then STUDENT): a session with any role besides STUDENT is staff. A student,
   * or a page with no session (e.g. the 2FA step), keeps the full help.
   */
  protected readonly staff = computed(() => {
    // A screen's spec may replace the session with a stub that has no roles: that reads as a student.
    const roles: readonly string[] | undefined =
      typeof this.tokenStore?.roles === 'function' ? this.tokenStore.roles() : undefined;
    return Array.isArray(roles) && roles.some(role => role !== 'STUDENT');
  });

  /** What to explain, as translation keys. Leave it unset to pass `title` and `steps` instead. */
  readonly topic = input<HelpTopic | null>(null);

  /** Values for the placeholders of the topic's title and steps, e.g. `{ max: 3 }`. */
  readonly params = input<I18nParams>({});

  /** Already translated title, used when there is no `topic` (e.g. a field help built in code). */
  readonly title = input('');

  /** Already translated steps, used when there is no `topic`. */
  readonly steps = input<readonly string[]>([]);

  /** Size of the "i" in px; 12 by default. Its touch target stays at least 24 x 24 px. */
  readonly iconSize = input(12);

  /** Accessible name of the button; by default "Ayuda: <title>". */
  readonly buttonLabel = input('');

  /**
   * Side of the button where the pop opens (it flips by itself when there is no room). A screen
   * that places the button at the right edge can ask for `left`.
   */
  readonly placement = input<PopoverPlacement>('right');

  /** Alignment along the side: 'auto' (default) picks 'end' when in the bottom half of the viewport so side placement fits without falling back to top. */
  readonly alignment = input<'start' | 'center' | 'end' | 'auto'>('auto');

  /**
   * Where the button sits when the person is about to open the help: 'end' in the lower part of the
   * window, 'start' in the upper part. It is measured at that moment (see `refreshAlignment`)
   * because the position of a button is not a signal: it changes with the scroll and the layout.
   */
  private readonly autoAlignment = signal<'start' | 'end'>('start');

  protected readonly effectiveAlignment = computed<'start' | 'center' | 'end'>(() => {
    const align = this.alignment();
    return align === 'auto' ? this.autoAlignment() : align;
  });

  protected readonly open = signal(false);
  /** Current step. It goes back to the first one when the topic changes. */
  protected readonly index = linkedSignal<readonly string[], number>({
    source: () => this.stepTexts(),
    computation: () => 0,
  });
  protected readonly popWidth = POP_WIDTH;
  private readonly wide = signal(this.hasRoomForMascot());
  /** True while this hint put its mascot on stage and has not taken it down yet. */
  private mascotShown = false;
  private currentPet: HelpMascot | null = null;
  /** The pet this hint already asked the stage to load, so it asks once per pet. */
  private warmedPet: string | null = null;
  /** Cancels the early load that waits for the browser to be idle, if one is waiting. */
  private cancelIdleWarmUp: (() => void) | null = null;
  /** The pop is fading out: it closes when that finishes. */
  private closing = false;
  /** Counts the closings: a fade-out that ends late must not close a help opened again meanwhile. */
  private closeRun = 0;

  /**
   * Equipped pet of the student when it belongs to the 20-pet catalog; `null` otherwise.
   * The mascot belongs to the arcade look: in the sober appearance there is none.
   */
  private readonly pet = computed<HelpMascot | null>(() => {
    if (this.appearance.appearance() !== 'arcade') return null;
    const mascot = this.mascotSource.mascot();
    return mascot && petSpec(mascot.kind, mascot.variant) ? mascot : null;
  });

  /**
   * Distance between the button and the pop: wider when the mascot stands in between. The
   * library uses the same distance when it flips the pop to the other side of the button.
   */
  protected readonly gap = computed(() =>
    this.pet() !== null && this.wide() ? MASCOT_GAP : DEFAULT_GAP,
  );

  /** Title of the pop, from the topic key or the given text. */
  protected readonly titleText = computed(() => {
    this.i18n.lang();
    const topic = this.topic();
    return topic ? this.i18n.t(topic.titleKey, this.params()) : this.title();
  });
  /** Text of every step, from the topic keys or the given texts. */
  protected readonly stepTexts = computed<readonly string[]>(() => {
    this.i18n.lang();
    const topic = this.topic();
    return topic ? topic.stepKeys.map(key => this.i18n.t(key, this.params())) : this.steps();
  });
  protected readonly triggerText = computed(() => {
    this.i18n.lang();
    return this.buttonLabel() || this.i18n.t('core.helpHint.trigger', { topic: this.titleText() });
  });
  /**
   * What staff reads in the tooltip: the short text of the topic (`staffKey`) when it has one, or
   * else every step joined in one text, in order.
   */
  protected readonly staffText = computed(() => {
    this.i18n.lang();
    const key = this.topic()?.staffKey;
    if (key) return this.i18n.t(key, this.params());
    return this.stepTexts()
      .map(text => text.trim())
      .filter(text => text.length > 0)
      .join(' ');
  });
  protected readonly total = computed(() => this.stepTexts().length);
  protected readonly stepText = computed(() => this.stepTexts()[this.index()]);
  protected readonly isFirst = computed(() => this.index() === 0);
  protected readonly isLast = computed(() => this.index() === this.total() - 1);

  constructor() {
    // Asked as soon as the "i" is drawn, so the pet is there when the help opens. The source asks
    // the server once per user however many helps do this.
    this.mascotSource.load?.();

    // The mascot stands beside the open pop while there is a pet and room for it. It goes back
    // when the help closes or the window gets too narrow, and it never enters twice in a row.
    // With no pet, nothing runs.
    effect(() => {
      const isOpen = this.open();
      const hasRoot = !!this.root();
      const isWide = this.wide();
      if (isOpen && hasRoot && isWide) {
        // Does not ask the server again: it only picks up a pet the student changed in the dock.
        untracked(() => this.mascotSource.load?.());
      }
      const pet = this.pet();
      const wanted = isOpen && hasRoot && pet !== null && isWide;
      untracked(() => {
        if (!wanted || pet === null) {
          this.takeMascotDown();
          return;
        }
        if (this.closing) return;
        const samePet =
          this.mascotShown &&
          this.currentPet?.kind === pet.kind &&
          this.currentPet?.variant === pet.variant;
        if (samePet) return;

        this.mascotShown = true;
        this.currentPet = pet;
        void this.stage
          .show({
            kind: pet.kind,
            variant: pet.variant,
            area: () => this.stageArea(),
            origin: () => this.buttonRect(),
          })
          .then(() => this.stage.speak(this.readingTime()));
      });
    });

    // The document is listened to only while the help is open: the keys of the steps, and the
    // Escape and the click outside, which the library would close at once (see `requestClose`).
    // The click outside is a `click`, like the CDK: scrolling or dragging on a phone does not close it.
    effect(onCleanup => {
      if (!this.open()) return;
      this.wide.set(this.hasRoomForMascot());
      const view = this.document.defaultView;
      const onResize = (): void => this.wide.set(this.hasRoomForMascot());
      const onEscape = (event: KeyboardEvent): void => {
        if (event.key !== 'Escape' || event.defaultPrevented || event.isComposing) return;
        // Only the Escape of the help, of its button or of a page with nothing focused is ours: the
        // one of another overlay, a native <dialog>, a drawer or a shortcut belongs to them.
        if (!this.isOwnEscape(event.target)) return;
        event.stopImmediatePropagation();
        event.preventDefault();
        this.requestClose();
      };
      const onPointer = (event: MouseEvent): void => {
        const target = event.target as Node | null;
        const panel = this.panelElement();
        if (!target || !panel) return;
        if (panel.contains(target) || this.host.nativeElement.contains(target)) return;

        // A click on the mascot makes it jump instead of closing the help. Only while it is really
        // on stage (`stage.active`): with no WebGL, a model that did not load or a lost context
        // there is no mascot, and that column is just page, so a click there closes as usual. The
        // canvas lets pointer events through, so the click is stopped here (this listener runs
        // first, in the capture phase): what is under the mascot must not be activated too.
        if (this.mascotShown && this.stage.active && this.isOnMascot(event)) {
          event.preventDefault();
          event.stopPropagation();
          this.stage.poke();
          return;
        }

        // Like the library: a click inside another overlay (a toast, a select) does not close it.
        if (this.fromAnotherOverlay(target)) return;
        this.requestClose();
      };
      const onSteps = (event: KeyboardEvent): void => this.onStepsKeydown(event);
      view?.addEventListener('resize', onResize);
      this.document.addEventListener('keydown', onEscape, true);
      this.document.addEventListener('click', onPointer, true);
      this.document.addEventListener('keydown', onSteps);
      onCleanup(() => {
        view?.removeEventListener('resize', onResize);
        this.document.removeEventListener('keydown', onEscape, true);
        this.document.removeEventListener('click', onPointer, true);
        this.document.removeEventListener('keydown', onSteps);
      });
    });

    // The 3D library and the model are heavy: they load while the browser is idle, as soon as the
    // "i" is drawn with a pet and room for it, so the first time the help opens there is no wait.
    effect(() => {
      if (this.pet() === null || !this.wide()) return;
      untracked(() => this.warmUpWhenIdle());
    });

    inject(DestroyRef).onDestroy(() => {
      this.cancelIdleWarmUp?.();
      this.takeMascotDown();
    });
  }

  /**
   * Loads the mascot now, without showing it. Called when the pointer or the focus reaches the
   * "i" (the help is about to open) and when the browser is idle. Does nothing without a pet or
   * without room for it, and asks the stage only once per pet.
   */
  protected warmUp(): void {
    const pet = this.pet();
    if (pet === null || !this.wide()) return;
    const key = `${pet.kind}:${pet.variant ?? 'A'}`;
    if (this.warmedPet === key) return;
    this.warmedPet = key;
    void this.stage.preload(pet.kind, pet.variant);
  }

  /** Waits for the browser to be idle (or a short delay where it cannot tell) and then warms up. */
  private warmUpWhenIdle(): void {
    this.cancelIdleWarmUp?.();
    const view = this.document.defaultView;
    if (!view) return;
    let finished = false;
    const run = (): void => {
      finished = true;
      this.cancelIdleWarmUp = null;
      this.warmUp();
    };
    if (typeof view.requestIdleCallback === 'function') {
      const id = view.requestIdleCallback(run, { timeout: 3000 });
      if (!finished) this.cancelIdleWarmUp = (): void => view.cancelIdleCallback(id);
    } else {
      const id = view.setTimeout(run, 1500);
      if (!finished) this.cancelIdleWarmUp = (): void => view.clearTimeout(id);
    }
  }

  /** Reads where the button is now and keeps the side the pop should grow towards. */
  protected refreshAlignment(): void {
    if (this.alignment() !== 'auto') return;
    const button = this.buttonRect();
    const view = this.document.defaultView;
    if (!button || !view) return;
    this.autoAlignment.set(button.top > view.innerHeight * 0.55 ? 'end' : 'start');
  }

  /** Forward; on the last step it closes (the Enter key; the right arrow is disabled there). */
  protected next(): void {
    if (this.closing) return;
    if (this.isLast()) {
      this.requestClose();
      return;
    }
    if (this.index() === this.total() - 2) this.handFocusTo('previous');
    this.index.update(value => value + 1);
    this.react();
  }

  /** Back, never past the first step. */
  protected previous(): void {
    if (this.closing || this.isFirst()) return;
    if (this.index() === 1) this.handFocusTo('next');
    this.index.update(value => value - 1);
    this.react();
  }

  /**
   * An arrow is disabled on the first or last step. If it has the focus, hand it to the other
   * arrow before it goes: otherwise the focus falls to <body> and the keyboard stops working in the pop.
   */
  private handFocusTo(target: 'previous' | 'next'): void {
    const buttons = this.panelElement()?.querySelectorAll<HTMLButtonElement>('.nav button');
    if (!buttons || buttons.length < 2) return;
    const [previous, next] = [buttons[0], buttons[1]];
    if (target === 'previous' && this.document.activeElement === next) previous.focus();
    if (target === 'next' && this.document.activeElement === previous) next.focus();
  }

  /** Always starts from the first step the next time it opens, and the mascot goes back. */
  protected onClosed(): void {
    this.closeRun++;
    this.closing = false;
    this.index.set(0);
    this.takeMascotDown();
  }

  /**
   * Closes the way the approved mock does: the pop fades out for 200 ms while the mascot flies
   * back to the button. Without motion (or without a panel to animate) it closes at once.
   *
   * While the help is open, its Escape listener runs in the capture phase of the document and
   * stops the event (`stopImmediatePropagation`), so no other Escape listener of the page hears it.
   * It only does so when the Escape comes from the help, from its button or from a page with nothing
   * focused (see `isOwnEscape`): the Escape of another overlay, a native <dialog>, a drawer or a
   * shortcut on a focused element is never taken. It lets go as soon as the help closes.
   *
   * TODO(ui-kit#140): replace this by the exit animation of `GenericPopover` when it has one.
   * Until then only Escape, the click outside and the close cross fade out; the other ways
   * of closing (Tab out, the "i" button, scroll) are closed at once by the library.
   */
  protected requestClose(): void {
    if (!this.open() || this.closing) return;
    const panel = this.panelElement();
    if (!panel || typeof panel.animate !== 'function' || this.prefersReducedMotion()) {
      this.open.set(false);
      return;
    }
    this.closing = true;
    this.takeMascotDown();
    const run = ++this.closeRun;
    const finish = (): void => {
      if (run !== this.closeRun) return;
      this.closing = false;
      this.open.set(false);
    };
    panel
      .animate(
        [
          { opacity: 1, transform: 'none' },
          { opacity: 0, transform: 'scale(0.97)' },
        ],
        { duration: 200, easing: 'ease-in', fill: 'forwards' },
      )
      .finished.then(finish, finish);
  }

  /** True when an Escape is for this help: from its panel, its button, or a page with nothing focused. */
  private isOwnEscape(target: EventTarget | null): boolean {
    if (!(target instanceof Node)) return true;
    const { body, documentElement } = this.document;
    if (target === body || target === documentElement) return true;
    return !!this.panelElement()?.contains(target) || this.host.nativeElement.contains(target);
  }

  /** True when the event comes from an overlay that is not this help (not ours to close). */
  private fromAnotherOverlay(target: EventTarget | null): boolean {
    if (!(target instanceof Node)) return false;
    const panel = this.panelElement();
    return this.overlays.getContainerElement().contains(target) && !panel?.contains(target);
  }

  private prefersReducedMotion(): boolean {
    const view = this.document.defaultView;
    return !!view?.matchMedia && view.matchMedia('(prefers-reduced-motion: reduce)').matches;
  }

  /**
   * The panel lives in the overlay (outside this component's DOM), so the keys are read from the
   * document and only count when the event comes from inside this hint's own panel.
   */
  private onStepsKeydown(event: KeyboardEvent): void {
    if (!this.open() || this.closing || event.defaultPrevented || event.isComposing) return;
    const panel = this.panelElement();
    const target = event.target as HTMLElement | null;
    if (!panel || !target || !panel.contains(target)) return;

    // A focused control (a button, a link) handles Enter by itself: do not do it twice.
    const onControl = target.closest('button, a, input, select, textarea') !== null;
    if (event.key === 'Enter' && !onControl) {
      event.preventDefault();
      this.next();
    } else if (event.key === 'ArrowRight' && !this.isLast()) {
      event.preventDefault();
      this.next();
    } else if (event.key === 'ArrowLeft') {
      event.preventDefault();
      this.previous();
    }
  }

  /** The mascot reacts to a step change: a hop, or a cheer on the last one, and talks. */
  private react(): void {
    if (!this.mascotShown || !this.stage.active) return;
    if (this.isLast()) this.stage.cheer();
    else this.stage.hop();
    this.stage.speak(this.readingTime());
  }

  private takeMascotDown(): void {
    if (!this.mascotShown) return;
    this.mascotShown = false;
    this.currentPet = null;
    void this.stage.hide();
  }

  /** Seconds the mascot "talks": about as long as it takes to read the current step. */
  private readingTime(): number {
    const text = this.stepText() ?? '';
    return Math.min(2.4, Math.max(0.8, text.length * 0.028));
  }

  /**
   * True when the mascot has a column between the button and the pop: a screen wide enough, the pop
   * asked on a side, and room on at least one side for the column and the pop (the library flips
   * the pop to the other side when the preferred one is full). When it would open above or below,
   * there is no column and the distance of the mascot must not push the pop away from the button.
   */
  private hasRoomForMascot(): boolean {
    const view = this.document.defaultView;
    if (!view) return true;
    if (view.innerWidth < MIN_WIDTH_FOR_MASCOT) return false;
    const side = this.placement();
    if (side !== 'left' && side !== 'right') return false;
    const button = this.buttonRect();
    if (!button) return true;
    const needed = MASCOT_GAP + POP_WIDTH;
    return view.innerWidth - button.right >= needed || button.left >= needed;
  }

  private panelElement(): HTMLElement | null {
    return this.root()?.nativeElement.closest<HTMLElement>('[role="dialog"]') ?? null;
  }

  /**
   * The free column between the button and the pop, on whichever side the pop opened (right, or
   * left when it does not fit). `null` when the pop opened above or below, or when the column
   * would fall outside the screen: then there is no mascot, and nothing is drawn across the pop.
   */
  private stageArea(): StageArea | null {
    const pop = this.panelElement()?.getBoundingClientRect();
    const button = this.buttonRect();
    if (!pop || !button) return null;
    const popOnRight = pop.left >= button.right;
    let columnLeft: number;
    if (popOnRight) columnLeft = pop.left - MASCOT_COLUMN;
    else if (pop.right <= button.left) columnLeft = pop.right;
    else return null;
    const view = this.document.defaultView;
    const screen = view?.innerWidth ?? Number.POSITIVE_INFINITY;
    if (columnLeft < 0 || columnLeft + MASCOT_COLUMN > screen) return null;
    // The mascot stands at the end of the column that is far from the pop, so the free strip
    // stays next to the pop.
    const left = popOnRight ? columnLeft : columnLeft + MASCOT_CLEARANCE;
    // Fixed height, centred on the pop and kept inside the screen: the size of the mascot must not
    // follow the size of the pop.
    const screenHeight = view?.innerHeight ?? Number.POSITIVE_INFINITY;
    const centred = pop.top + (pop.height - MASCOT_HEIGHT) / 2;
    const top = Math.max(0, Math.min(centred, screenHeight - MASCOT_HEIGHT));
    return { left, top, width: MASCOT_WIDTH, height: MASCOT_HEIGHT };
  }

  /** True when the click fell on the column where the mascot stands. */
  private isOnMascot(event: MouseEvent): boolean {
    const area = this.stageArea();
    if (!area) return false;
    const { clientX: x, clientY: y } = event;
    return (
      x >= area.left && x <= area.left + area.width && y >= area.top && y <= area.top + area.height
    );
  }

  private buttonRect(): DOMRect | null {
    const button = this.host.nativeElement.querySelector('button[aria-haspopup="dialog"]');
    return button ? button.getBoundingClientRect() : null;
  }
}
