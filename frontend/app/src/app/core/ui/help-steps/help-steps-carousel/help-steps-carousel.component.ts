import { DOCUMENT } from '@angular/common';
import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  computed,
  effect,
  inject,
  input,
  linkedSignal,
  output,
  signal,
} from '@angular/core';

import { GenericBadge, GenericButtonStyle, GenericIcon, GenericProgress } from '@2026-p4-fe/ui';

import { I18nParams, TPipe } from '../../../i18n';
import { HelpRichTextComponent } from '../help-rich-text/help-rich-text.component';
import { HelpStepImageComponent } from '../help-step-image/help-step-image.component';
import { HelpStepImageService } from '../help-step-image.service';
import { HelpGuide, HelpStep, HelpStepImage, thumbnailCrop } from '../help-steps.models';
import {
  HelpStepViewerComponent,
  HelpStepNumberLabel,
  stepNumberLabel,
  stepSymbol,
} from '../help-step-viewer/help-step-viewer.component';

type SlidePhase = 'still' | 'enter' | 'leave';

interface Slide {
  readonly key: number;
  readonly step: HelpStep;
  readonly phase: SlidePhase;
  /** +1 when the card moves forward, -1 when it moves back. */
  readonly direction: 1 | -1;
}

interface Dot {
  readonly index: number;
  readonly label: HelpStepNumberLabel;
  readonly active: boolean;
  readonly seen: boolean;
  readonly location: boolean;
}

/** How far a finger has to travel sideways, in CSS px, to count as a swipe. */
const SWIPE_DISTANCE = 40;
/** How long the "Done" celebration stays on screen, in ms. */
const CELEBRATION_MS = 1600;
const SPARK_COUNT = 22;
/**
 * Aspect ratio of the thumbnail that `HelpStepImageComponent` draws for `image`: the bounding box of
 * its zones plus a margin, or the whole screenshot when it has none.
 * @param image the screenshot of a step
 * @returns width over height of the visible area
 */
function thumbnailRatio(image: HelpStepImage): number {
  const crop = thumbnailCrop(image);
  return (image.width * crop.width) / (image.height * crop.height);
}

let nextListId = 0;

// TODO(ui-kit#507): replace with GenericStepsCarousel once its steps take inline bold, details and an app-rendered image
/**
 * The answer of the help assistant to "how do I do X": title, purpose, where to find the screen and
 * one carousel card that walks through the steps (first the screenshots that lead to the screen, then
 * the numbered steps), with the full-screen viewer behind its image.
 */
@Component({
  selector: 'app-help-steps-carousel',
  standalone: true,
  imports: [
    GenericBadge,
    GenericButtonStyle,
    GenericIcon,
    GenericProgress,
    HelpRichTextComponent,
    HelpStepImageComponent,
    HelpStepViewerComponent,
    TPipe,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './help-steps-carousel.component.html',
  styleUrl: './help-steps-carousel.component.css',
})
export class HelpStepsCarouselComponent {
  /** The guide to draw. A different guide starts again from its first entry. */
  readonly guide = input.required<HelpGuide>();
  /** Whether the "View in the Help Center" button is drawn. */
  readonly showHelpCenterLink = input(true);
  /** "Open the screen" was pressed; carries the route of the guide. */
  readonly openScreen = output<string>();
  /** "View in the Help Center" was pressed; carries the feature number of the guide. */
  readonly viewInHelpCenter = output<string>();

  private readonly document = inject(DOCUMENT);
  private readonly images = inject(HelpStepImageService);

  protected readonly listId = `help-steps-list-${nextListId++}`;
  protected readonly sparks = Array.from({ length: SPARK_COUNT }, (_, spark) => {
    // Golden-angle spacing spreads the sparks evenly without randomness, so the layout is stable.
    const angle = spark * 2.399963;
    const distance = 3 + ((spark * 37) % 80) / 16;
    return { dx: `${Math.cos(angle) * distance}rem`, dy: `${Math.sin(angle) * distance}rem` };
  });

  protected readonly steps = computed(() => this.guide().steps);
  protected readonly index = linkedSignal({ source: this.guide, computation: () => 0 });
  protected readonly seen = linkedSignal<HelpGuide, ReadonlySet<number>>({
    source: this.guide,
    computation: () => new Set([0]),
  });
  /** False until the person moves for the first time: "Next" nudges while it is. */
  protected readonly interacted = linkedSignal({ source: this.guide, computation: () => false });
  protected readonly listOpen = linkedSignal({ source: this.guide, computation: () => false });
  protected readonly viewerOpen = signal(false);
  protected readonly celebrating = signal(false);

  private slideKey = 0;
  /** At most two: the one on screen and, while it slides away, the one that left. */
  protected readonly slides = linkedSignal<HelpGuide, readonly Slide[]>({
    source: this.guide,
    computation: guide => {
      const first = guide.steps[0];
      return first ? [{ key: this.slideKey++, step: first, phase: 'still', direction: 1 }] : [];
    },
  });

  protected readonly current = computed<HelpStep | undefined>(() => this.steps()[this.index()]);
  /** The entry on screen, wrapped in a list so each change builds its number and text again. */
  protected readonly shown = computed(() => {
    const step = this.current();
    return step ? [{ index: this.index(), step, symbol: stepSymbol(step) }] : [];
  });
  protected readonly atStart = computed(() => this.index() === 0);
  protected readonly atEnd = computed(() => this.index() >= this.steps().length - 1);
  protected readonly locationCount = computed(
    () => this.steps().filter(step => step.kind === 'LOCATION').length,
  );
  protected readonly stepTotal = computed(
    () => this.steps().filter(step => step.kind === 'STEP').length,
  );
  protected readonly tag = computed(() => {
    const count = this.guide().stepCount;
    return { key: count === 1 ? 'helpSteps.oneStep' : 'helpSteps.stepCount', params: { count } };
  });
  protected readonly kindKey = computed(() =>
    this.current()?.kind === 'LOCATION' ? 'helpSteps.whereToFind' : 'helpSteps.stepByStep',
  );
  protected readonly position = computed<{ key: string; params: I18nParams }>(() => {
    const step = this.current();
    if (step?.kind === 'STEP') {
      return {
        key: 'helpSteps.stepProgress',
        params: { n: step.number, total: this.stepTotal() },
      };
    }
    const ordinal = this.steps()
      .slice(0, this.index() + 1)
      .filter(item => item.kind === 'LOCATION').length;
    return {
      key: 'helpSteps.locationProgress',
      params: { n: ordinal, total: this.locationCount() },
    };
  });
  protected readonly progress = computed(() => ({
    n: this.index() + 1,
    total: this.steps().length,
  }));
  protected readonly dots = computed<readonly Dot[]>(() => {
    const steps = this.steps();
    const active = this.index();
    const seen = this.seen();
    return steps.map((step, index) => ({
      index,
      label: stepNumberLabel(steps, index),
      active: index === active,
      seen: seen.has(index) && index !== active && step.kind === 'STEP',
      location: step.kind === 'LOCATION',
    }));
  });
  /** The entries of "View all steps as text": only the numbered steps. */
  protected readonly textItems = computed(() =>
    this.steps()
      .map((step, index) => ({ step, index }))
      .filter(item => item.step.kind === 'STEP'),
  );

  private swipeStart: number | null = null;
  /** A swipe just moved the carousel: the click the browser sends after it must not open the viewer. */
  private swiped = false;
  private celebrationTimer: ReturnType<typeof setTimeout> | undefined;

  /** Warms the image of the next entry, so moving forward does not wait for the download. */
  protected readonly preloadNext = effect(() => {
    const next = this.steps()[this.index() + 1]?.image;
    if (next) this.images.preload(next.id);
  });

  /** Keeps the screenshots of this guide in memory while the card lives (FR-029). */
  protected readonly holdImages = effect(onCleanup => {
    const ids = this.steps().flatMap(step => (step.image ? [step.image.id] : []));
    onCleanup(this.images.retain(ids));
  });

  constructor() {
    inject(DestroyRef).onDestroy(() => clearTimeout(this.celebrationTimer));
  }

  /**
   * Moves the card to the entry at `target`. Out-of-range and repeated targets are ignored.
   * Only one transition is ever alive: a fast second move drops the slide that was still leaving.
   * @param target position in the ordered list of steps
   */
  protected goTo(target: number): void {
    const steps = this.steps();
    const from = this.index();
    if (target < 0 || target >= steps.length || target === from) return;
    const direction = target > from ? 1 : -1;
    const reduced = this.prefersReducedMotion();
    this.interacted.set(true);
    this.index.set(target);
    this.seen.update(seen => new Set(seen).add(target));
    this.moveSlides(steps[from], steps[target], direction, reduced);
    this.celebrate(target === steps.length - 1 && !reduced);
  }

  protected openViewer(): void {
    this.viewerOpen.set(true);
  }

  protected onStageClick(): void {
    if (this.swiped) {
      this.swiped = false;
      return;
    }
    this.openViewer();
  }

  protected onKeydown(event: KeyboardEvent): void {
    if (event.key === 'ArrowRight') {
      event.preventDefault();
      this.goTo(this.index() + 1);
    } else if (event.key === 'ArrowLeft') {
      event.preventDefault();
      this.goTo(this.index() - 1);
    } else if (event.key === 'Enter' && event.target === event.currentTarget) {
      event.preventDefault();
      this.openViewer();
    }
  }

  protected onPointerDown(event: PointerEvent): void {
    this.swiped = false;
    this.swipeStart = event.pointerType === 'mouse' ? null : event.clientX;
  }

  protected onPointerUp(event: PointerEvent): void {
    if (this.swipeStart === null) return;
    const distance = event.clientX - this.swipeStart;
    this.swipeStart = null;
    if (Math.abs(distance) > SWIPE_DISTANCE) {
      this.swiped = true;
      this.goTo(this.index() + (distance < 0 ? 1 : -1));
    }
  }

  protected onSlideEnd(event: AnimationEvent, slide: Slide): void {
    if (event.target !== event.currentTarget || slide.phase !== 'leave') return;
    this.slides.update(slides => slides.filter(item => item.key !== slide.key));
  }

  protected toggleList(): void {
    this.listOpen.update(open => !open);
  }

  /**
   * Width of the screenshot inside the stage: as wide as the stage, unless that would make it taller.
   * @param image the screenshot of the slide
   * @returns a CSS width resolved against the size of the stage
   */
  protected fit(image: HelpStepImage): string {
    return `min(100cqw, calc(100cqh * ${thumbnailRatio(image)}))`;
  }

  private moveSlides(from: HelpStep, to: HelpStep, direction: 1 | -1, reduced: boolean): void {
    const entering: Slide = {
      key: this.slideKey++,
      step: to,
      phase: reduced ? 'still' : 'enter',
      direction,
    };
    const onScreen = this.slides().find(slide => slide.phase !== 'leave');
    const leaving =
      !reduced && from.image && to.image && onScreen
        ? { ...onScreen, phase: 'leave' as const, direction }
        : undefined;
    this.slides.set(leaving ? [leaving, entering] : [entering]);
  }

  private celebrate(show: boolean): void {
    clearTimeout(this.celebrationTimer);
    this.celebrating.set(show);
    if (show) {
      this.celebrationTimer = setTimeout(() => this.celebrating.set(false), CELEBRATION_MS);
    }
  }

  private prefersReducedMotion(): boolean {
    return (
      this.document.defaultView?.matchMedia?.('(prefers-reduced-motion: reduce)')?.matches ?? false
    );
  }
}
