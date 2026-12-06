import {
  afterNextRender,
  booleanAttribute,
  ChangeDetectionStrategy,
  Component,
  computed,
  DOCUMENT,
  effect,
  ElementRef,
  inject,
  Injector,
  input,
  output,
  signal,
  TemplateRef,
  untracked,
  viewChild,
} from '@angular/core';
import { NgTemplateOutlet } from '@angular/common';
import { GenericButton } from '../button/button';
import { GenericProgress } from '../progress/progress';
import {
  GenericHelpGuide,
  GenericHelpImageContext,
  GenericHelpStep,
  GenericHelpSuggestion,
} from './steps-carousel.models';
import { buildHelpStepText, canShowHelpHighlights } from './steps-carousel.text';
import { GenericStepViewer } from './step-viewer';
import { stepProgressText } from './step-progress';

/** Horizontal pointer travel (px) that counts as a swipe. */
const SWIPE_THRESHOLD = 40;

/**
 * Step-by-step help card. Shows one step at a time with its capture, rings the highlighted zone,
 * announces the progress and lets the user walk the guide with the buttons, the arrow keys or a
 * horizontal swipe. After the last step, "Next" becomes "Done" and opens a final panel with the
 * suggestion chips and a restart action.
 *
 * A capture opens the full-screen {@link GenericStepViewer}; the viewer traps focus and returns
 * it to the image when it closes.
 *
 * @example
 * ```html
 * <generic-steps-carousel
 *   [guide]="guide"
 *   showHelpCenterLink
 *   (suggestionSelected)="search($event)"
 *   (openScreen)="goTo($event)"
 *   (viewInHelpCenter)="openHelpCenter()"
 * />
 * ```
 */
@Component({
  selector: 'generic-steps-carousel',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [GenericButton, GenericProgress, GenericStepViewer, NgTemplateOutlet],
  templateUrl: './steps-carousel.html',
  styleUrls: ['./steps-carousel.css', './capture-highlight.css'],
})
export class GenericStepsCarousel {
  /** Guide to present. Its `locationSteps` come before its `steps`. */
  readonly guide = input.required<GenericHelpGuide>();
  /** Shows the link to the Help Center; works as a bare boolean attribute. */
  readonly showHelpCenterLink = input(false, { transform: booleanAttribute });
  /** Visible and accessible text of the previous button. */
  readonly previousLabel = input('Anterior');
  /** Visible and accessible text of the next button. */
  readonly nextLabel = input('Siguiente');
  /** Text of the next button on the last step, which opens the done panel. */
  readonly doneLabel = input('Listo');
  /** Text of the restart button on the done panel. */
  readonly restartLabel = input('Reiniciar');
  /** Accessible name of the viewer's close button. */
  readonly closeLabel = input('Cerrar');
  /** Visible text of the button that opens the guide's screen. */
  readonly openScreenLabel = input('Ver pantalla');
  /** Visible text of the Help Center link. */
  readonly viewInHelpCenterLabel = input('Ver en el Centro de Ayuda');
  /** Accessible name prefix of the capture button; the image alt is appended after a colon. */
  readonly viewerLabel = input('Ampliar captura');
  /** Heading of the done panel. */
  readonly doneTitle = input('¡Guía completada!');
  /** Message shown when the guide has no steps. */
  readonly emptyLabel = input('No hay pasos para mostrar.');
  /** Accessible label announced when an image capture is unavailable. */
  readonly imageUnavailableLabel = input('Captura no disponible');
  /** Custom template for rendering step captures; receives {@link GenericHelpImageContext}. */
  readonly imageTemplate = input<TemplateRef<GenericHelpImageContext> | null>(null);
  /**
   * Progress template. `{current}` and `{total}` are replaced with the current step number and the
   * number of steps, e.g. `'Paso {current} de {total}'`.
   */
  readonly progressLabel = input('Paso {current} de {total}');
  /** Accessible name of the breadcrumb landmark. */
  readonly breadcrumbsLabel = input('Ruta de la guía');

  /**
   * Emits the text of the suggestion chip picked on the done panel: the string itself, or the
   * `message` of a {@link GenericHelpSuggestion}.
   */
  readonly suggestionSelected = output<string>();
  /** Emits the suggestion exactly as given in `guide.suggestions` (string or object). */
  readonly suggestionPicked = output<string | GenericHelpSuggestion>();
  /** Emits `guide.screen` when the user asks to open the screen. */
  readonly openScreen = output<string>();
  /** Emits when the user asks to open the Help Center. */
  readonly viewInHelpCenter = output<void>();

  /** Index in the combined location-then-task sequence. */
  protected readonly index = signal(0);
  /** Whether the done panel is shown. */
  protected readonly done = signal(false);
  /** Whether the viewer is open. */
  protected readonly viewerOpen = signal(false);
  /** Step the viewer opened at. */
  protected readonly viewerIndex = signal(0);
  /** Sources of captures whose image failed to load; their highlight rings are hidden. */
  protected readonly failedImages = signal<ReadonlySet<string>>(new Set());

  private readonly injector = inject(Injector);
  private readonly document = inject(DOCUMENT);
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly card = viewChild<ElementRef<HTMLElement>>('card');
  private readonly doneHeading = viewChild<ElementRef<HTMLElement>>('doneHeading');

  /** Displayed sequence: location steps, then task steps. */
  protected readonly sequence = computed<GenericHelpStep[]>(() => {
    const guide = this.guide();
    return [...(guide.locationSteps ?? []), ...guide.steps];
  });
  /** Number of displayed steps. */
  protected readonly total = computed(() => this.sequence().length);
  /** Step at `index`, if the guide is not empty. */
  protected readonly current = computed(() => this.sequence()[this.index()]);
  /** Pre-resolved text of the current step. */
  protected readonly stepText = computed(() => {
    const step = this.current();
    return step ? buildHelpStepText(step) : null;
  });
  /** Whether highlight rings are drawn over the current capture. */
  protected readonly showHighlights = computed(() =>
    canShowHelpHighlights(this.current()?.image, this.failedImages()),
  );
  /** Whether the current step is the last one. */
  protected readonly isLast = computed(() => this.index() >= this.total() - 1);
  /** Spoken and visible progress, e.g. "Paso 2 de 4". */
  protected readonly progressText = computed(() =>
    stepProgressText(this.progressLabel(), this.index() + 1, this.total()),
  );

  private pressX: number | null = null;
  private pressY: number | null = null;
  private pressOnShot = false;
  private swiped = false;

  constructor() {
    // A different guide starts from the beginning, even if it arrives while the card is open.
    effect(() => {
      this.guide();
      untracked(() => {
        const viewerWasOpen = this.viewerOpen();
        this.index.set(0);
        this.done.set(false);
        this.viewerOpen.set(false);
        this.viewerIndex.set(0);
        // A programmatic close does not emit `closed`, so return focus here as well.
        if (viewerWasOpen) this.focusCurrentCaptureOrCard();
      });
    });
  }

  /** Moves to the previous step, unless already at the first one or on the done panel. */
  protected previous(): void {
    if (this.done() || this.index() === 0) return;
    const target = this.index() - 1;
    const captureFocused = this.isCaptureFocused();
    const previousFocused = this.isFocused('.prev');
    this.index.set(target);
    // The previous button disables itself on the first step, so focus moves back to the card.
    if (target === 0 && previousFocused) this.focusAfterRender(() => this.card()?.nativeElement);
    // The focused capture disappears when the new step has no image.
    else if (captureFocused) this.focusCurrentCaptureOrCard();
  }

  /** Advances one step, or shows the done panel after the last one. */
  protected next(): void {
    if (this.done() || this.total() === 0) return;
    if (this.isLast()) {
      this.done.set(true);
      // The done title receives focus so the change is announced and the next action is reachable.
      this.focusAfterRender(() => this.doneHeading()?.nativeElement);
    } else {
      const captureFocused = this.isCaptureFocused();
      this.index.update(value => value + 1);
      // The focused capture disappears when the new step has no image.
      if (captureFocused) this.focusCurrentCaptureOrCard();
    }
  }

  /** Returns to the first step and leaves the done panel. */
  protected restart(): void {
    this.index.set(0);
    this.done.set(false);
    this.focusAfterRender(() => this.card()?.nativeElement);
  }

  /** Records a failed capture so its highlight rings are hidden. */
  protected onImageError(src?: string): void {
    if (src) this.failedImages.update(current => new Set(current).add(src));
  }

  /**
   * Copies the step reached in the viewer back into the carousel, clamped to the new sequence.
   * Focus returns to the capture of that step, or to the card when the step has no image.
   */
  protected onViewerClosed(): void {
    const total = this.total();
    this.index.set(total === 0 ? 0 : Math.min(Math.max(this.viewerIndex(), 0), total - 1));
    this.focusCurrentCaptureOrCard();
  }

  /** Gets the visible label of a suggestion. */
  protected getSuggestionLabel(suggestion: string | GenericHelpSuggestion): string {
    return typeof suggestion === 'string' ? suggestion : suggestion.label;
  }

  /** Emits a picked suggestion chip. */
  protected selectSuggestion(suggestion: string | GenericHelpSuggestion): void {
    this.suggestionSelected.emit(typeof suggestion === 'string' ? suggestion : suggestion.message);
    this.suggestionPicked.emit(suggestion);
  }

  /** Emits `guide.screen` when the guide names one. */
  protected requestOpenScreen(): void {
    const screen = this.guide().screen;
    if (screen) this.openScreen.emit(screen);
  }

  /** Emits the Help Center request. */
  protected requestHelpCenter(): void {
    this.viewInHelpCenter.emit();
  }

  /**
   * Opens the viewer on the current step. A residual pointer click from the swipe that just
   * ended on the capture is ignored, but keyboard activation (`detail === 0`) always opens.
   */
  protected openViewer(event?: MouseEvent): void {
    const pointerClick = (event?.detail ?? 0) > 0;
    if (this.swiped && pointerClick) {
      this.swiped = false;
      return;
    }
    this.swiped = false;
    if (!this.current()?.image) return;
    this.viewerIndex.set(this.index());
    this.viewerOpen.set(true);
  }

  /** Arrow keys walk the guide while the card has focus. */
  protected onKeydown(event: KeyboardEvent): void {
    if (this.done() || this.total() === 0) return;
    if (event.key === 'ArrowRight') {
      event.preventDefault();
      this.next();
    } else if (event.key === 'ArrowLeft') {
      event.preventDefault();
      this.previous();
    }
  }

  /** Starts tracking a possible swipe, ignoring presses that start on buttons (except the capture). */
  protected onPointerDown(event: PointerEvent): void {
    if (event.button > 0) return;
    const target = event.target as Element | null;
    if (target?.closest('button') && !target.closest('.shot')) {
      this.pressX = null;
      this.pressY = null;
      return;
    }
    this.pressX = event.clientX;
    this.pressY = event.clientY;
    this.pressOnShot = Boolean(target?.closest('.shot'));
    this.swiped = false;
  }

  /**
   * Captures the pointer once the press turns into a horizontal drag, so a release outside the card
   * still ends the swipe. Not on pointerdown: capture retargets the click, and a plain tap on the
   * capture must still reach its button. Optional call: jsdom lacks the method.
   */
  protected onPointerMove(event: PointerEvent): void {
    if (this.pressX === null || Math.abs(event.clientX - this.pressX) < SWIPE_THRESHOLD / 4) return;
    const card = event.currentTarget as Element | null;
    if (card?.hasPointerCapture?.(event.pointerId)) return;
    card?.setPointerCapture?.(event.pointerId);
  }

  /** Steps on a horizontal swipe long enough to count. */
  protected onPointerUp(event: PointerEvent): void {
    if (this.pressX === null || this.pressY === null) return;
    const dx = event.clientX - this.pressX;
    const dy = event.clientY - this.pressY;
    this.pressX = null;
    this.pressY = null;
    if (Math.abs(dx) < SWIPE_THRESHOLD || Math.abs(dx) <= Math.abs(dy)) return;
    // Only the capture keeps the flag: other swipe targets have no residual button click to eat.
    // Read from the press, since pointer capture retargets the release to the card.
    this.swiped = this.pressOnShot;
    if (dx < 0) this.next();
    else this.previous();
  }

  /** Drops a cancelled swipe. */
  protected onPointerCancel(): void {
    this.pressX = null;
    this.pressY = null;
  }

  /** Whether the focused element is the capture button that a step change may remove. */
  private isCaptureFocused(): boolean {
    return this.isFocused('.shot');
  }

  /** Whether focus is inside the first element of this carousel matching `selector`. */
  private isFocused(selector: string): boolean {
    const active = this.document.activeElement;
    const element = this.host.nativeElement.querySelector<HTMLElement>(selector);
    return Boolean(element && active && element.contains(active));
  }

  /** Focuses the current capture, or the card when the step has no image or no steps exist. */
  private focusCurrentCaptureOrCard(): void {
    this.focusAfterRender(
      () =>
        this.host.nativeElement.querySelector<HTMLElement>('.shot') ?? this.card()?.nativeElement,
    );
  }

  /** Focuses an element after the next render, once the target exists or stops being disabled. */
  private focusAfterRender(target: () => HTMLElement | undefined): void {
    afterNextRender(() => target()?.focus(), { injector: this.injector });
  }
}
