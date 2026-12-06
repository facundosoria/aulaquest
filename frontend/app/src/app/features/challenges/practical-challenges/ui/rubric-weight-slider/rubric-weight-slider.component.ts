import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  computed,
  inject,
  input,
  output,
  signal,
  viewChild,
} from '@angular/core';

import { NgTemplateOutlet } from '@angular/common';

import { GenericButtonStyle, GenericInput } from '@2026-p4-fe/ui';

import { I18nPort } from '../../../../../core/i18n';

import { percentFormatter } from '../../data-access/percent-format';

/** Increment of the weight, in points. */
export const RUBRIC_WEIGHT_STEP = 5;

/** Guide marks drawn on the bar. They do not snap: the value is free in steps of 5. */
const GUIDE_MARKS: readonly number[] = [0, 25, 50, 75, 100];

let nextSliderId = 0;

/**
 * Relative weight selector of one rubric dimension: a single rounded bar. The
 * weight (0 to 100, in steps of 5) is chosen by clicking or dragging on the
 * bar; arrow keys move one step, Home and End jump to the ends. The name of
 * the dimension, an optional projected extra (an action or a summary), its
 * one-line description and the live value sit above the bar.
 */
@Component({
  selector: 'app-rubric-weight-slider',
  imports: [GenericButtonStyle, GenericInput, NgTemplateOutlet],
  template: `
    <ng-template #bar>
      <div
        class="track"
        role="slider"
        [attr.tabindex]="disabled() ? null : 0"
        [attr.aria-labelledby]="labelId"
        [attr.aria-describedby]="descriptionId"
        aria-valuemin="0"
        aria-valuemax="100"
        [attr.aria-valuenow]="value()"
        [attr.aria-valuetext]="valueText() || value() + '%'"
        [attr.aria-disabled]="disabled()"
        [attr.aria-readonly]="disabled() ? 'true' : null"
        [class.track-dragging]="dragging()"
        [class.track-sm]="size() === 'sm'"
        [class.track-marked]="!!marker() && !!markerLabel()"
        (pointerdown)="onPointerDown($event)"
        (pointermove)="onPointerMove($event)"
        (pointerup)="onPointerEnd($event)"
        (pointercancel)="onPointerEnd($event)"
        (keydown)="onKeydown($event)"
      >
        <div class="rail-area" #railArea>
          <span class="rail"></span>
          @for (mark of marks; track mark) {
            <span class="tick" aria-hidden="true" [style.left.%]="mark"></span>
          }
          <span class="fill" [style.width.%]="value()"></span>
          @if (marker(); as at) {
            <!-- A reference point on the bar, such as a minimum; the host also says it in the description. -->
            <span class="marker" aria-hidden="true" [style.left.%]="at">
              @if (markerLabel()) {
                <span
                  class="marker-label"
                  [class.marker-label-start]="at < 10"
                  [class.marker-label-end]="at > 90"
                >
                  {{ markerLabel() }}
                </span>
              }
            </span>
          }
          <span class="handle" aria-hidden="true" [style.left.%]="value()"></span>
        </div>
      </div>
    </ng-template>
    @if (layout() === 'track') {
      <!-- Only the bar: the host lays out the name and the exact number next to it. -->
      <div class="track-block" [class.weight-disabled]="disabled()">
        <span class="track-label" [id]="labelId">{{ label() }}</span>
        <span class="track-label" [id]="descriptionId">{{ description() }}</span>
        <ng-container [ngTemplateOutlet]="bar" />
      </div>
    } @else if (layout() === 'field') {
      <!-- Free weight: the bar moves one point at a time and the box takes the exact number. -->
      <div class="field-block" [class.weight-disabled]="disabled()">
        <span class="field-heading" [id]="labelId">{{ heading() || label() }}</span>
        <div class="field-control">
          <ng-container [ngTemplateOutlet]="bar" />
          <generic-input
            class="field-input"
            type="number"
            inputmode="decimal"
            unit="%"
            [stepper]="false"
            labelHidden
            [label]="label()"
            [value]="'' + value()"
            [error]="error()"
            [disabled]="disabled()"
            (valueChange)="onTyped($event)"
          />
        </div>
        <span class="field-note" [id]="descriptionId">{{ description() }}</span>
      </div>
    } @else if (layout() === 'stepper') {
      <!-- The mock's weight control: a label, a big value between minus and plus, a note under it. -->
      <div class="stepper-block" [class.weight-disabled]="disabled()">
        <span class="stepper-heading" [id]="labelId">{{ heading() }}</span>
        <div class="stepper" role="group" [attr.aria-labelledby]="labelId">
          <button
            genericButton
            variant="quiet"
            type="button"
            class="stepper-button"
            [disabled]="disabled() || value() <= 0"
            [attr.aria-label]="downLabel()"
            (click)="nudge(-1)"
          >
            −
          </button>
          <span
            class="stepper-value"
            role="slider"
            [attr.tabindex]="disabled() ? null : 0"
            [attr.aria-label]="label()"
            [attr.aria-describedby]="descriptionId"
            aria-valuemin="0"
            aria-valuemax="100"
            [attr.aria-valuenow]="value()"
            [attr.aria-valuetext]="valueText() || value() + '%'"
            [attr.aria-disabled]="disabled()"
            [attr.aria-readonly]="disabled() ? 'true' : null"
            (keydown)="onKeydown($event)"
          >
            {{ shown() }}
            <span class="stepper-unit" aria-hidden="true">%</span>
          </span>
          <button
            genericButton
            variant="quiet"
            type="button"
            class="stepper-button"
            [disabled]="disabled() || value() >= 100"
            [attr.aria-label]="upLabel()"
            (click)="nudge(1)"
          >
            +
          </button>
        </div>
        <span class="stepper-note" [id]="descriptionId">{{ description() }}</span>
      </div>
    } @else {
      <div class="weight" [class.weight-disabled]="disabled()">
        <div class="weight-head">
          <span class="weight-label" [id]="labelId">{{ label() }}</span>
          <span class="weight-extra"><ng-content /></span>
          <span class="weight-value">{{ shown() }}%</span>
        </div>
        <p class="weight-description" [id]="descriptionId">{{ description() }}</p>
        <ng-container [ngTemplateOutlet]="bar" />
      </div>
    }
  `,
  styleUrl: './rubric-weight-slider.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class RubricWeightSliderComponent {
  /** Name of the dimension, also the accessible name of the slider. */
  readonly label = input.required<string>();
  /** One-line explanation of what the dimension measures. */
  readonly description = input('');
  /** Current position, from 0 to 100. */
  readonly value = input.required<number>();
  /** Share of the final grade this weight ends up as, shown instead of the position when given. */
  readonly share = input<number | null>(null);
  /** Spoken value of the position, for when it differs from the number on screen. */
  readonly valueText = input('');
  /** Message under the box of the `field` layout when the weight is not valid. */
  readonly error = input('');
  /** Shows the selector as read-only. */
  readonly disabled = input(false);
  /**
   * `bar` is the draggable bar; `stepper` is the big value with minus and plus buttons; `field` is a
   * bar of one-point steps with a box for the exact number; `track` is only the bar of one-point
   * steps, for a host that shows the name and the number itself.
   */
  readonly layout = input<'bar' | 'stepper' | 'field' | 'track'>('bar');
  /** `sm` draws a thinner rail and a smaller handle, for tight spots such as the review editor. */
  readonly size = input<'md' | 'sm'>('md');
  /** Small uppercase label above the stepper ("Peso en el resultado"). */
  readonly heading = input('');
  /** Accessible names of the stepper buttons. */
  readonly downLabel = input('');
  readonly upLabel = input('');
  /**
   * Optional reference point drawn on the bar, from 0 to 100 (for example a minimum to pass); 0 or null draws
   * nothing. It does not snap or limit the value; the host repeats it in the description for assistive
   * technology.
   */
  readonly marker = input<number | null>(null);
  /** Short visible text under the marker ("Mín. 60"); without it only the line is drawn. */
  readonly markerLabel = input('');
  /** Emits the chosen position. */
  readonly valueChange = output<number>();

  private readonly i18n = inject(I18nPort);
  /** The number on screen, written with the separators of the active language. */
  protected readonly shown = computed(() =>
    percentFormatter(this.i18n.locale())(this.share() ?? this.value()),
  );

  readonly marks = GUIDE_MARKS;
  readonly labelId = `rubric-weight-label-${nextSliderId}`;
  readonly descriptionId = `rubric-weight-description-${nextSliderId++}`;
  readonly dragging = signal(false);

  private readonly railArea = viewChild.required<ElementRef<HTMLElement>>('railArea');

  /** Points moved by a click, a drag or an arrow key: the `field` layout is free, the others keep the 5-point grid. */
  private readonly stepSize = computed(() =>
    this.layout() === 'field' || this.layout() === 'track' ? 1 : RUBRIC_WEIGHT_STEP,
  );

  /** One step of the stepper, in the same 5-point grid as the keyboard. */
  nudge(direction: 1 | -1): void {
    if (this.disabled()) return;
    const current = this.value();
    this.choose(
      direction === 1
        ? Math.min(100, (Math.floor(current / RUBRIC_WEIGHT_STEP) + 1) * RUBRIC_WEIGHT_STEP)
        : Math.max(0, (Math.ceil(current / RUBRIC_WEIGHT_STEP) - 1) * RUBRIC_WEIGHT_STEP),
    );
  }

  onPointerDown(event: PointerEvent): void {
    if (this.disabled() || event.button !== 0) return;
    (event.currentTarget as HTMLElement).setPointerCapture(event.pointerId);
    this.dragging.set(true);
    this.chooseFromPointer(event.clientX);
  }

  onPointerMove(event: PointerEvent): void {
    if (this.dragging()) this.chooseFromPointer(event.clientX);
  }

  onPointerEnd(event: PointerEvent): void {
    const target = event.currentTarget as HTMLElement;
    if (target.hasPointerCapture(event.pointerId)) target.releasePointerCapture(event.pointerId);
    this.dragging.set(false);
  }

  onKeydown(event: KeyboardEvent): void {
    if (this.disabled()) return;
    const current = this.value();
    let next: number | undefined;
    if (event.key === 'ArrowRight' || event.key === 'ArrowUp') {
      next = Math.min(100, (Math.floor(current / this.stepSize()) + 1) * this.stepSize());
    } else if (event.key === 'ArrowLeft' || event.key === 'ArrowDown') {
      next = Math.max(0, (Math.ceil(current / this.stepSize()) - 1) * this.stepSize());
    } else if (event.key === 'Home') {
      next = 0;
    } else if (event.key === 'End') {
      next = 100;
    }
    if (next === undefined) return;
    event.preventDefault();
    this.choose(next);
  }

  /** The typed number, kept as written up to two decimals; an empty or unreadable box changes nothing. */
  onTyped(text: string): void {
    if (this.disabled()) return;
    const typed = Number(text.replace(',', '.'));
    if (text.trim() === '' || !Number.isFinite(typed)) return;
    this.choose(Math.round(Math.min(100, Math.max(0, typed)) * 100) / 100);
  }

  private chooseFromPointer(clientX: number): void {
    const rect = this.railArea().nativeElement.getBoundingClientRect();
    if (rect.width <= 0) return;
    const fraction = Math.min(Math.max((clientX - rect.left) / rect.width, 0), 1);
    this.choose(Math.round((fraction * 100) / this.stepSize()) * this.stepSize());
  }

  private choose(position: number): void {
    if (position !== this.value()) this.valueChange.emit(position);
  }
}
