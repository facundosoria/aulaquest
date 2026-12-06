import {
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  inject,
  input,
  model,
  output,
  viewChild,
} from '@angular/core';

import { GenericButtonStyle, GenericIcon, GenericModal } from '@2026-p4-fe/ui';

import { OverlayFocusDirective } from '../../../a11y/overlay-focus.directive';
import { I18nParams, TPipe } from '../../../i18n';
import { HelpRichTextComponent } from '../help-rich-text/help-rich-text.component';
import { HelpStepImageComponent } from '../help-step-image/help-step-image.component';
import { HelpStepImageService } from '../help-step-image.service';
import { HelpStep, HelpStepImage } from '../help-steps.models';

/** Translation key and parameters that name one entry of a step list ("Step 3", "Where to find it 1"). */
export interface HelpStepNumberLabel {
  readonly key: string;
  readonly params: I18nParams;
}

/**
 * Names the entry at `index` of a step list: steps by their own number, locations by their order
 * among the locations.
 * @param steps the whole ordered list (locations first, then steps)
 * @param index position of the entry to name
 * @returns the i18n key and parameters of its name
 */
export function stepNumberLabel(steps: readonly HelpStep[], index: number): HelpStepNumberLabel {
  const step = steps[index];
  if (step?.kind === 'STEP') return { key: 'helpSteps.stepNumber', params: { n: step.number } };
  const ordinal = steps.slice(0, index + 1).filter(item => item.kind === 'LOCATION').length;
  return { key: 'helpSteps.locationNumber', params: { n: ordinal } };
}

/**
 * The glyph that stands for a step inside its number badge.
 * @param step the step to draw
 * @returns a pin for a location, the step number otherwise
 */
export function stepSymbol(step: HelpStep): string {
  return step.kind === 'LOCATION' ? '📍' : String(step.number);
}

// TODO(ui-kit#507): replace with GenericStepsCarousel once its steps take inline bold, details and an app-rendered image
/**
 * Full-screen viewer of a list of steps, shared by the assistant chat and the Help Center.
 * It sits on `GenericModal`, which closes on Esc and on the backdrop; `OverlayFocusDirective`
 * moves the focus in, traps it and hands it back to whoever opened it.
 */
@Component({
  selector: 'app-help-step-viewer',
  standalone: true,
  imports: [
    GenericButtonStyle,
    GenericIcon,
    GenericModal,
    HelpRichTextComponent,
    HelpStepImageComponent,
    OverlayFocusDirective,
    TPipe,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './help-step-viewer.component.html',
  styleUrl: './help-step-viewer.component.css',
  host: { '(keydown)': 'onKeydown($event)' },
})
export class HelpStepViewerComponent {
  /** The ordered entries to browse (locations first, then steps). */
  readonly steps = input.required<readonly HelpStep[]>();
  /** Whether the viewer is showing. */
  readonly open = model(false);
  /** Position of the entry on screen; the parent keeps it in sync when it binds it two-way. */
  readonly index = model(0);
  /** Emits once the viewer has been closed. */
  readonly closed = output<void>();

  private readonly images = inject(HelpStepImageService);
  private readonly modal = viewChild(GenericModal);

  /** The entry on screen, wrapped so that each change builds its content again (and replays its entrance). */
  protected readonly shown = computed(() => {
    if (!this.open()) return [];
    const index = this.index();
    const step = this.steps()[index];
    return step ? [{ index, step, label: stepNumberLabel(this.steps(), index) }] : [];
  });
  protected readonly canGoBack = computed(() => this.index() > 0);
  protected readonly canGoForward = computed(() => this.index() < this.steps().length - 1);
  protected readonly position = computed(() => ({
    n: Math.min(this.index() + 1, this.steps().length),
    total: this.steps().length,
  }));

  /** Warms the image of the next entry, so moving forward does not wait for the download. */
  protected readonly preloadNext = effect(() => {
    if (!this.open()) return;
    const next = this.steps()[this.index() + 1]?.image;
    if (next) this.images.preload(next.id);
  });

  protected symbol(step: HelpStep): string {
    return stepSymbol(step);
  }

  /**
   * Width that makes the whole image fit the height budget of the viewer without being cropped.
   * @param image the image on screen
   * @returns a CSS width that never exceeds the room available
   */
  protected fit(image: HelpStepImage): string {
    return `min(100%, calc(var(--viewer-max-block) * ${image.width / image.height}))`;
  }

  protected go(delta: 1 | -1): void {
    const target = this.index() + delta;
    if (target < 0 || target >= this.steps().length) return;
    this.index.set(target);
  }

  protected onKeydown(event: KeyboardEvent): void {
    if (!this.open()) return;
    if (event.key === 'Escape') {
      // The viewer opens inside the assistant chat, which also closes on Esc: closing here and
      // stopping the key keeps the chat open, as the modal's own document listener would not.
      event.preventDefault();
      event.stopPropagation();
      this.modal()?.close();
    } else if (event.key === 'ArrowRight') {
      event.preventDefault();
      this.go(1);
    } else if (event.key === 'ArrowLeft') {
      event.preventDefault();
      this.go(-1);
    }
  }
}
