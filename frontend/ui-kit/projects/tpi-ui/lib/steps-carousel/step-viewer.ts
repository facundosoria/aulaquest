import {
  afterNextRender,
  ChangeDetectionStrategy,
  Component,
  computed,
  ElementRef,
  inject,
  Injector,
  input,
  model,
  output,
  signal,
  TemplateRef,
  viewChild,
} from '@angular/core';
import { NgTemplateOutlet } from '@angular/common';
import { GenericButton } from '../button/button';
import { GenericModal } from '../modal/modal';
import { GenericHelpImageContext, GenericHelpStep } from './steps-carousel.models';
import { buildHelpStepText, canShowHelpHighlights } from './steps-carousel.text';
import { stepProgressText } from './step-progress';

/**
 * Full-screen viewer for the captures of a help guide.
 *
 * It is built on {@link GenericModal}, so focus is trapped while it is open and returns to the
 * element that opened it when it closes. The image keeps its aspect ratio and the highlight rings
 * scale with it.
 *
 * @example
 * ```html
 * <generic-step-viewer
 *   [steps]="steps"
 *   [(open)]="viewerOpen"
 *   [(startIndex)]="viewerIndex"
 *   (closed)="onViewerClosed()"
 * />
 * ```
 */
@Component({
  selector: 'generic-step-viewer',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [GenericButton, GenericModal, NgTemplateOutlet],
  templateUrl: './step-viewer.html',
  styleUrls: ['./step-viewer.css', './capture-highlight.css'],
  host: {
    '(keydown)': 'onKeydown($event)',
  },
})
export class GenericStepViewer {
  /** Steps of the guide, in display order. */
  readonly steps = input<GenericHelpStep[]>([]);
  /** Index of the step shown, two-way. Clamped to the available steps. */
  readonly startIndex = model(0);
  /** Whether the viewer is visible, two-way. */
  readonly open = model(false);
  /** Dialog heading. */
  readonly title = input('Vista de la captura');
  /** Visible and accessible text of the previous button. */
  readonly previousLabel = input('Anterior');
  /** Visible and accessible text of the next button. */
  readonly nextLabel = input('Siguiente');
  /** Accessible name of the modal close button. */
  readonly closeLabel = input('Cerrar');
  /** Message shown when the guide has no steps. */
  readonly emptyLabel = input('No hay capturas para mostrar.');
  /** Accessible label announced when an image capture is unavailable. */
  readonly imageUnavailableLabel = input('Captura no disponible');
  /** Custom template for rendering step captures; receives {@link GenericHelpImageContext}. */
  readonly imageTemplate = input<TemplateRef<GenericHelpImageContext> | null>(null);
  /**
   * Progress template. `{current}` and `{total}` are replaced with the current step number and the
   * number of steps, e.g. `'Paso {current} de {total}'`.
   */
  readonly progressLabel = input('Paso {current} de {total}');
  /** Emits when the viewer closes. */
  readonly closed = output<void>();

  /** Sources of captures whose image failed to load; their highlight rings are hidden. */
  protected readonly failedImages = signal<ReadonlySet<string>>(new Set());

  private readonly injector = inject(Injector);
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly previousButton = viewChild<GenericButton>('previousButton');
  private readonly nextButton = viewChild<GenericButton>('nextButton');

  /** Clamped index of the shown step. */
  protected readonly index = computed(() => {
    const count = this.steps().length;
    if (count === 0) return 0;
    return Math.min(Math.max(this.startIndex(), 0), count - 1);
  });
  /** Step shown by the viewer. */
  protected readonly current = computed(() => this.steps()[this.index()]);
  /** Pre-resolved text of the shown step. */
  protected readonly stepText = computed(() => {
    const step = this.current();
    return step ? buildHelpStepText(step) : null;
  });
  /** Whether highlight rings are drawn over the shown capture. */
  protected readonly showHighlights = computed(() =>
    canShowHelpHighlights(this.current()?.image, this.failedImages()),
  );
  /** Spoken progress, e.g. "Paso 2 de 4". */
  protected readonly progressText = computed(() =>
    stepProgressText(this.progressLabel(), this.index() + 1, this.steps().length),
  );

  /** Moves to the previous step. */
  protected previous(): void {
    if (this.index() === 0) return;
    const target = this.index() - 1;
    this.startIndex.set(target);
    // At the first step the previous button disables itself, so focus moves to the other button.
    if (target === 0) this.focusAfterRender(() => this.nextButton()?.focus());
  }

  /** Moves to the next step. */
  protected next(): void {
    if (this.index() >= this.steps().length - 1) return;
    const target = this.index() + 1;
    this.startIndex.set(target);
    // At the last step the next button disables itself, so focus moves to the other button.
    if (target === this.steps().length - 1) {
      this.focusAfterRender(() => this.previousButton()?.focus());
    }
  }

  /**
   * Arrow keys move between captures only while the event comes from this viewer's open dialog.
   * Editable targets and already-handled events keep their own arrow-key behaviour.
   */
  protected onKeydown(event: KeyboardEvent): void {
    if (!this.open() || this.steps().length === 0 || event.defaultPrevented) return;
    const target = event.target as Element | null;
    if (target?.closest('input, textarea, select, [contenteditable="true"]')) return;
    const dialog = target?.closest('[role="dialog"]');
    const ownDialog = this.host.nativeElement.querySelector('[role="dialog"]');
    if (!dialog || dialog !== ownDialog) return;
    if (event.key === 'ArrowRight') {
      event.preventDefault();
      this.next();
    } else if (event.key === 'ArrowLeft') {
      event.preventDefault();
      this.previous();
    }
  }

  /** Records a failed capture so its highlight rings are hidden. */
  protected onImageError(src?: string): void {
    if (src) this.failedImages.update(current => new Set(current).add(src));
  }

  /** Re-emits the modal close so the consumer can react to it. */
  protected onClosed(): void {
    this.closed.emit();
  }

  /** Runs a focus move after the next render, once the buttons reflect the new state. */
  private focusAfterRender(target: () => void): void {
    afterNextRender(target, { injector: this.injector });
  }
}
