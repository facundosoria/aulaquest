import {
  booleanAttribute,
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  ViewEncapsulation,
  computed,
  inject,
  input,
  output,
  signal,
  viewChild,
} from '@angular/core';

import { GenericIcon, GenericIconButton, GenericInput } from '@2026-p4-fe/ui';

import { TPipe } from '../../../../../core/i18n';
import { HelpHintComponent } from '../../../../../core/ui/help-hint/help-hint.component';

import { MAX_QUESTIONS } from '../../data-access/question-generator.rules';

/** What the field says when the count it got cannot be taken as it is (H-52). */
type CountNotice = 'invalid' | 'capped';

let nextId = 0;

/**
 * One count of a request (HU120, HU92): its name and a hint at the left and, at the right, a
 * stepper, an optional note (its share of the request) and an optional ✕ to drop it. The count
 * never goes past `max`, typed or stepped, so a request cannot exceed its limit.
 * Presentational: a cleared field emits NaN.
 */
@Component({
  selector: 'app-count-field',
  imports: [GenericIcon, GenericIconButton, GenericInput, HelpHintComponent, TPipe],
  template: `
    <div class="row" [class.compact]="compact()" [class.bare]="labelHidden()">
      <div class="text">
        <span class="name-row">
          <span class="name" aria-hidden="true">{{ label() }}</span>
          @if (hint()) {
            <!-- Only the «Agregar preguntas» panel shows the hint as this icon instead of a line. -->
            <app-help-hint class="hint-info" [iconSize]="16" [title]="label()" [steps]="[hint()]" />
          }
        </span>
        @if (hint()) {
          <span class="hint" [id]="hintId">{{ hint() }}</span>
        }
        <ng-content select="[countDetail]" />
      </div>
      <!-- ui-review: a number with its - and +; generic-stepper is for the steps of a flow. -->
      <div class="stepper">
        <button
          genericIconButton
          type="button"
          [attr.aria-label]="'theoretical.generator.form.decrease' | t: { label: label() }"
          [disabled]="disabled() || !(value() > min())"
          (click)="step(-1)"
        >
          <generic-icon name="minus" [size]="16" />
        </button>
        <generic-input
          class="field"
          inputmode="numeric"
          labelHidden
          [label]="label()"
          [ariaDescribedBy]="hint() ? hintId : ''"
          [disabled]="disabled()"
          [value]="text()"
          (valueChange)="change($event)"
        />
        <button
          genericIconButton
          type="button"
          [attr.aria-label]="'theoretical.generator.form.increase' | t: { label: label() }"
          [disabled]="disabled() || value() >= max()"
          (click)="step(1)"
        >
          <generic-icon name="plus" [size]="16" />
        </button>
      </div>
      <ng-content select="[countControl]" />
      @if (notice(); as kind) {
        <!-- Says why the count did not take what was typed: it stays on screen until the next change. -->
        <span class="notice" role="status">
          @if (kind === 'invalid') {
            {{ 'theoretical.generator.form.countInvalid' | t }}
          } @else {
            {{ 'theoretical.generator.form.countCapped' | t: { max: maxQuestions } }}
          }
        </span>
      }
      @if (note()) {
        <span class="note">{{ note() }}</span>
      }
      @if (removeLabel()) {
        <button
          genericIconButton
          type="button"
          [attr.aria-label]="removeLabel()"
          [disabled]="disabled()"
          (click)="removed.emit()"
        >
          <generic-icon name="close" [size]="16" />
        </button>
      }
    </div>
  `,
  styleUrl: './count-field.component.css',
  // The stepper is one piece with the field of the kit: its sheet is global, prefixed by this tag.
  encapsulation: ViewEncapsulation.None,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CountFieldComponent {
  protected readonly hintId = `count-field-hint-${nextId++}`;

  readonly label = input.required<string>();
  /** Keeps the name beside its stepper, for several counters on one line. */
  readonly compact = input(false, { transform: booleanAttribute });
  /** The name goes in a shared column header; it comes back where the columns stack. */
  readonly labelHidden = input(false, { transform: booleanAttribute });
  /** A short line under the row, about what is counted. */
  readonly hint = input('');
  /** Text beside the field, like the share of the request ("50 %"). */
  readonly note = input('');
  /** The count; NaN while the field is cleared. */
  readonly value = input.required<number>();
  /** The most this count can be: what it has plus what the request still has room for. */
  readonly max = input.required<number>();
  /** The least the stepper goes down to. */
  readonly min = input(0);
  /** Accessible name of ✕; without it the row cannot be dropped. */
  readonly removeLabel = input('');
  readonly disabled = input(false);

  readonly valueChange = output<number>();
  readonly removed = output<void>();

  protected readonly text = computed(() =>
    Number.isNaN(this.value()) ? '' : String(this.value()),
  );

  /** The total a request may have, which is what the notice of a count past the room names. */
  protected readonly maxQuestions = MAX_QUESTIONS;

  /** Why the last text typed was not taken as it is, if it was not. */
  protected readonly notice = signal<CountNotice | null>(null);

  private readonly field = viewChild.required(GenericInput);
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);

  /**
   * Takes what the professor typed only when it is a whole number, 0 or more (H-52): any other text
   * is refused and the field goes back to the count it had, so "2.5" never becomes 25 nor "-3" 3.
   * A count past the room left is brought back to it, with a notice that says the total's maximum.
   * The native input is written by hand: GenericInput binds `[value]`, which Angular only writes again
   * when it changes, so going back to the value already shown would leave the typed text on screen.
   */
  protected change(text: string): void {
    // Writing the corrected text back makes GenericInput emit it again: that one is ours.
    if (this.correcting) {
      return;
    }
    if (text === '') {
      this.notice.set(null);
      this.valueChange.emit(Number.NaN);
      return;
    }
    if (!/^\d+$/.test(text)) {
      this.notice.set('invalid');
      this.writeBack(this.text());
      return;
    }
    // Only digits reach this line: a whole number, 0 or more. A run too long for a number is past any max.
    const typed = Number(text);
    const count = Math.min(typed, this.max());
    this.notice.set(typed > this.max() ? 'capped' : null);
    if (String(count) !== text) {
      this.writeBack(String(count));
    }
    this.valueChange.emit(count);
  }

  /** One more or one less, between the minimum and the room left; a cleared field counts as 0. */
  protected step(delta: number): void {
    const own = Number.isNaN(this.value()) ? 0 : this.value();
    this.notice.set(null);
    this.valueChange.emit(Math.min(Math.max(own + delta, this.min()), this.max()));
  }

  /**
   * Shows the text in the native input and in GenericInput, without a new round of change.
   * @param shown the text the field keeps
   */
  private writeBack(shown: string): void {
    this.correcting = true;
    this.field().value.set(shown);
    this.correcting = false;
    const native = this.host.nativeElement.querySelector('input');
    if (native) {
      native.value = shown;
    }
  }

  /** Whether the field is being written back with the corrected text. */
  private correcting = false;
}
