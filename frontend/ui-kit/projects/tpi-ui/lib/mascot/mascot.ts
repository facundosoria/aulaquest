import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  ElementRef,
  booleanAttribute,
  computed,
  effect,
  inject,
  input,
  viewChild,
} from '@angular/core';
import { DOCUMENT, NgTemplateOutlet } from '@angular/common';
import { GENERIC_MASCOTS, GenericMascotKind, GenericMascotMood } from './mascot.models';

/** Distance (px) at which the mascot looks fully towards the pointer. */
const FULL_LOOK_DISTANCE = 260;
/** Easing factor applied each animation frame while the gaze catches up. */
const EASING = 0.18;
/** Characters after which the gaze reaches the right edge of a text field. */
const FIELD_CHARS = 22;
/** Space (px) at each side of a text field that the gaze never reaches. */
const FIELD_INSET = 24;
/** How far (px) the pupils travel at full gaze: horizontal and vertical. */
const PUPIL_TRAVEL_X = 7;
const PUPIL_TRAVEL_Y = 5.5;
/** How far (px) the eyes and the face travel at full gaze: horizontal and vertical. */
const LOOK_TRAVEL_X = 5;
const LOOK_TRAVEL_Y = 3;
/** How far (degrees) the head tilts at full horizontal gaze. */
const HEAD_TILT_DEG = 5;

/** Where, as a fraction of the height of the face, the lines of the back of the head go. */
const NAPE_LINES: readonly number[] = [0.33, 0.53, 0.72];
/** Where, as a fraction of the height of the face, the dot of the back of the head goes. */
const NAPE_DOT = 0.86;
/** Space (px) between the sides of the face and the lines of the back of the head. */
const NAPE_INSET = 18;

/** Where the containers on the back of the Docker whale go: a row of four and a row of three. */
const DOCKER_STACK: readonly { readonly x: number; readonly y: number }[] = [
  { x: 40, y: 42 },
  { x: 66, y: 42 },
  { x: 92, y: 42 },
  { x: 118, y: 42 },
  { x: 66, y: 26 },
  { x: 92, y: 26 },
  { x: 118, y: 26 },
];
/** Offsets (px) of the three stripes of a container, from its left side. */
const CONTAINER_STRIPES: readonly number[] = [7, 13, 19];

/** Rounds to one decimal, the precision the drawings use. */
const round = (value: number): number => Math.round(value * 10) / 10;

const KNOWN_KINDS: ReadonlySet<GenericMascotKind> = new Set(GENERIC_MASCOTS.map(o => o.kind));

/**
 * Decorative mascot that peeks over a card (a sign-in stage, a purchase dialog). Its eyes and
 * head follow the pointer (or the end of the text of the field being typed in) unless the user
 * prefers reduced motion. `kind` picks the drawing; every drawing has the same six moods and
 * size, so a container never needs to know which one it holds.
 */
@Component({
  selector: 'generic-mascot',
  imports: [NgTemplateOutlet],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './mascot.html',
  styleUrl: './mascot.css',
})
export class GenericMascot {
  /**
   * Drawing to show. The letter case does not matter (`'dev'` draws `DEV`) and an unknown value
   * draws the robot, so an older kit never draws nothing. Any string is accepted (a stored value
   * needs no cast), but the catalog kinds are the ones that autocomplete.
   */
  readonly kind = input<GenericMascotKind | (string & Record<never, never>)>('ROBOT');
  /**
   * How the mascot feels: `idle` (at rest), `shy` (covers its eyes), `happy`, `oops` (startled by
   * an error), `thinking` (waiting for an LLM answer) and `offline` (AI turned off: eyes closed,
   * faded, and it stops following the pointer).
   */
  readonly mood = input<GenericMascotMood>('idle');
  /** Shows the arms gripping the card edge while the card spins. */
  readonly hanging = input(false, { transform: booleanAttribute });
  /**
   * Shown on its own in a layout, not peeking over a card that hides its lower edge: the resting
   * hands, which sit below the drawing, stay hidden so they do not cover the content underneath.
   */
  readonly inline = input(false, { transform: booleanAttribute });
  /**
   * Name of the mascot for assistive technology. Empty (the default) keeps it decorative and
   * hidden from them; with a text it is announced as an image with that name, for example to say
   * what `offline` means where that matters.
   */
  readonly label = input('');

  /** The drawing actually shown: the requested kind, or the robot when it is not known. */
  protected readonly shape = computed<GenericMascotKind>(() => {
    const requested = String(this.kind()).toUpperCase() as GenericMascotKind;
    return KNOWN_KINDS.has(requested) ? requested : 'ROBOT';
  });
  protected readonly isRobot = computed(() => this.shape() === 'ROBOT');
  protected readonly dockerStack = DOCKER_STACK;

  private readonly hostRef = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly head = viewChild<ElementRef<SVGGElement>>('head');
  private readonly look = viewChild<ElementRef<SVGGElement>>('look');
  private readonly pupils = viewChild<ElementRef<SVGGElement>>('pupils');
  /** Shape the gaze is measured from: the body of the robot, the face panel of the others. */
  private readonly ref = viewChild<ElementRef<SVGGraphicsElement>>('ref');

  /** Whether any part of the mascot is on screen; one that is not does not follow the pointer. */
  private onScreen = true;

  /** Whether the user prefers reduced motion; it follows the setting while the page is open. */
  private reducedMotion = false;

  /** The last point asked to look at; the box of the mascot is measured against it every frame. */
  private pointer: { x: number; y: number } | null = null;

  private targetX = 0;
  private targetY = 0;
  private currentX = 0;
  private currentY = 0;
  private frame = 0;

  constructor() {
    const destroyRef = inject(DestroyRef);
    destroyRef.onDestroy(() => this.cancelFrame());
    this.followReducedMotion(destroyRef);
    this.followPointer(destroyRef);
    this.followVisibility(destroyRef);
    effect(() => {
      const mood = this.mood();
      if (mood === 'offline') {
        this.resetGaze();
      }
    });
  }

  /** Path of the three stripes of a container of the Docker whale. */
  protected containerLines(x: number, y: number): string {
    return CONTAINER_STRIPES.map(stripe => `M${x + stripe} ${y + 4} v8`).join(' ');
  }

  /** Path of the three lines drawn on the back of the head of a face of the given size. */
  protected napeLines(x: number, y: number, width: number, height: number): string {
    return NAPE_LINES.map(
      fraction => `M${x + NAPE_INSET} ${round(y + height * fraction)} H${x + width - NAPE_INSET}`,
    ).join(' ');
  }

  /** Vertical position of the dot drawn on the back of the head. */
  protected napeDotY(y: number, height: number): number {
    return round(y + height * NAPE_DOT);
  }

  /** Looks at the point of `field` where the caret is (the end of the text if it has none). */
  lookAtField(field: HTMLInputElement | HTMLTextAreaElement): void {
    const rect = field.getBoundingClientRect();
    const caret = field.selectionStart ?? field.value.length;
    const ratio = Math.min(1, caret / FIELD_CHARS);
    // A field narrower than two insets is looked at in its centre, never backwards.
    const inset = Math.min(FIELD_INSET, rect.width / 2);
    this.aimAt(rect.left + inset + (rect.width - 2 * inset) * ratio, rect.top + rect.height / 2);
  }

  /**
   * The pointer is listened to by hand and not with a host binding: a binding would ask for a
   * change detection pass on every move for every mascot, and this component writes its styles
   * straight to the DOM and needs none.
   */
  private followPointer(destroyRef: DestroyRef): void {
    const view = inject(DOCUMENT).defaultView;
    if (!view) return;
    const onMove = (event: PointerEvent): void => this.aimAt(event.clientX, event.clientY);
    view.addEventListener('pointermove', onMove, { passive: true });
    destroyRef.onDestroy(() => view.removeEventListener('pointermove', onMove));
  }

  /**
   * A mascot that is out of sight (scrolled away, in a hidden panel) does not work out where to
   * look: with many on a page, only the ones people see pay for the pointer.
   */
  private followVisibility(destroyRef: DestroyRef): void {
    if (typeof IntersectionObserver !== 'function') return;
    const observer = new IntersectionObserver(entries => {
      this.onScreen = entries[entries.length - 1]?.isIntersecting ?? true;
      if (!this.onScreen) {
        this.cancelFrame();
        this.pointer = null;
      }
    });
    observer.observe(this.hostRef.nativeElement);
    destroyRef.onDestroy(() => observer.disconnect());
  }

  private followReducedMotion(destroyRef: DestroyRef): void {
    const query =
      typeof matchMedia === 'function' ? matchMedia('(prefers-reduced-motion: reduce)') : null;
    this.reducedMotion = query?.matches ?? false;
    if (!query || typeof query.addEventListener !== 'function') return;
    const onChange = (event: MediaQueryListEvent): void => {
      this.reducedMotion = event.matches;
      if (event.matches) this.resetGaze();
    };
    query.addEventListener('change', onChange);
    destroyRef.onDestroy(() => query.removeEventListener('change', onChange));
  }

  private referenceRect(): DOMRect {
    const shapeRect = this.ref()?.nativeElement.getBoundingClientRect();
    if (shapeRect && shapeRect.width > 0 && shapeRect.height > 0) {
      return shapeRect;
    }
    return this.hostRef.nativeElement.getBoundingClientRect();
  }

  private cancelFrame(): void {
    if (this.frame && typeof cancelAnimationFrame === 'function') {
      cancelAnimationFrame(this.frame);
    }
    this.frame = 0;
  }

  private clearTransforms(): void {
    for (const part of [this.pupils(), this.look(), this.head()]) {
      if (part) part.nativeElement.style.transform = '';
    }
  }

  private resetGaze(): void {
    this.cancelFrame();
    this.pointer = null;
    this.targetX = 0;
    this.targetY = 0;
    this.currentX = 0;
    this.currentY = 0;
    this.clearTransforms();
  }

  private aimAt(x: number, y: number): void {
    // Switched off (`offline`): it keeps its eyes closed and stops following the pointer.
    if (
      this.reducedMotion ||
      !this.onScreen ||
      this.mood() === 'offline' ||
      !Number.isFinite(x) ||
      !Number.isFinite(y)
    ) {
      return;
    }
    this.pointer = { x, y };
    if (!this.frame) this.frame = this.nextFrame();
  }

  /** Points the gaze at the last point asked for, from where the mascot is right now. */
  private retarget(): void {
    if (!this.pointer) return;
    const rect = this.referenceRect();
    // Not measured (detached or hidden): it keeps the gaze it has.
    if (rect.width <= 0 || rect.height <= 0) return;
    const dx = this.pointer.x - (rect.left + rect.width / 2);
    const dy = this.pointer.y - (rect.top + rect.height / 2);
    const distance = Math.hypot(dx, dy);
    if (distance === 0) {
      this.targetX = 0;
      this.targetY = 0;
    } else {
      const strength = Math.min(1, distance / FULL_LOOK_DISTANCE);
      this.targetX = (dx / distance) * strength;
      this.targetY = (dy / distance) * strength;
    }
  }

  /** Asks for the next animation frame; where there is none (a server), it asks for nothing. */
  private nextFrame(): number {
    return typeof requestAnimationFrame === 'function'
      ? requestAnimationFrame(() => this.tick())
      : 0;
  }

  private tick(): void {
    this.retarget();
    this.currentX += (this.targetX - this.currentX) * EASING;
    this.currentY += (this.targetY - this.currentY) * EASING;
    const settled =
      Math.abs(this.targetX - this.currentX) + Math.abs(this.targetY - this.currentY) <= 0.002;
    if (settled) {
      this.currentX = this.targetX;
      this.currentY = this.targetY;
    }
    const x = this.currentX;
    const y = this.currentY;
    if (x === 0 && y === 0) {
      this.clearTransforms();
    } else {
      this.setTransform(
        this.pupils(),
        `translate(${(x * PUPIL_TRAVEL_X).toFixed(2)}px, ${(y * PUPIL_TRAVEL_Y).toFixed(2)}px)`,
      );
      this.setTransform(
        this.look(),
        `translate(${(x * LOOK_TRAVEL_X).toFixed(2)}px, ${(y * LOOK_TRAVEL_Y).toFixed(2)}px)`,
      );
      this.setTransform(this.head(), `rotate(${(x * HEAD_TILT_DEG).toFixed(2)}deg)`);
    }
    this.frame = settled ? 0 : this.nextFrame();
  }

  private setTransform(part: ElementRef<SVGGElement> | undefined, value: string): void {
    if (part) part.nativeElement.style.transform = value;
  }
}
