import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  computed,
  inject,
  input,
  output,
  signal,
  viewChildren,
} from '@angular/core';

import { GenericButtonStyle } from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../core/i18n';
import {
  describePrerequisiteRejection,
  type PrerequisiteRejection,
} from '../../domain/prerequisite-policy';
import type {
  RequirementItem,
  RequirementOwner,
  RequirementUnit,
} from '../../domain/requirement-picker';

/** What a click on a target asks the page to do. */
export interface RequirementPick {
  readonly id: string;
  readonly name: string;
  /** State the target should have after the pick. */
  readonly selected: boolean;
}

/**
 * Simplified canvas of the requirements picker: the units as big coloured shapes with their nodes
 * inside, and the elements the rule may require as one large button each. It draws and reports
 * clicks only; the rule belongs to the page.
 *
 * Keyboard: with the focus on a target, the arrow keys move to the previous or next one, `Home` and
 * `End` jump to the first and the last. `Enter` and `Space` mark, because every target is a real
 * button. Marking only fills the page's candidate batch; the rule changes when the page applies it.
 * An element the shared policy refuses stays focusable, says why in words, and choosing it emits
 * {@link blocked} instead of being marked. Everything is announced in a
 * live region, and no state relies on colour alone: the button says whether it is picked and a
 * check mark marks it.
 */
@Component({
  selector: 'app-requirements-canvas',
  standalone: true,
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [GenericButtonStyle, TPipe],
  template: `
    <div
      class="canvas"
      role="group"
      [attr.aria-label]="'requirementsPicker.canvas.label' | t"
      (keydown)="onKeydown($event)"
    >
      @for (unit of units(); track unit.id) {
        <section
          class="unit"
          [attr.data-tone]="unit.order % 4"
          [attr.aria-labelledby]="'req-unit-' + unit.id"
        >
          <h3 class="unit-name" [id]="'req-unit-' + unit.id">{{ unit.name }}</h3>

          @if (mode() === 'node') {
            <div class="nodes">
              @for (item of unit.items; track item.id) {
                <button
                  #target
                  type="button"
                  genericButton
                  size="sm"
                  class="pick"
                  [variant]="isSelected(item.id) ? 'primary' : 'secondary'"
                  [attr.aria-pressed]="isSelected(item.id)"
                  [attr.aria-disabled]="!item.eligible"
                  (click)="pickItem(item)"
                >
                  @if (isSelected(item.id)) {
                    <span class="pick-check" aria-hidden="true">✓</span>
                  }
                  <span class="pick-name">{{ item.name }}</span>
                  @if (item.self) {
                    <span class="pick-note">{{ 'requirementsPicker.canvas.self' | t }}</span>
                  } @else if (!item.eligible) {
                    <span class="pick-note">{{ refusedNote(item.reasons) }}</span>
                  } @else if (isInRule(item.id)) {
                    <span class="pick-note">{{ 'requirementsPicker.canvas.inRule' | t }}</span>
                  }
                </button>
              }
            </div>
          } @else {
            <p class="unit-nodes">{{ nodeNamesOf(unit) }}</p>
            <button
              #target
              type="button"
              genericButton
              size="sm"
              block
              class="pick unit-pick"
              [variant]="isSelected(unit.id) ? 'primary' : 'secondary'"
              [attr.aria-pressed]="isSelected(unit.id)"
              [attr.aria-disabled]="!unit.eligible"
              (click)="pickUnit(unit)"
            >
              @if (isSelected(unit.id)) {
                <span class="pick-check" aria-hidden="true">✓</span>
              }
              <span class="pick-name">{{ unit.name }}</span>
              @if (!unit.eligible) {
                <span class="pick-note">{{ refusedNote(unit.reasons) }}</span>
              } @else if (isInRule(unit.id)) {
                <span class="pick-note">{{ 'requirementsPicker.canvas.inRule' | t }}</span>
              }
            </button>
          }
        </section>
      }
    </div>

    <p class="visually-hidden" aria-live="polite">{{ announcement() }}</p>
  `,
  styles: `
    :host {
      display: block;
    }
    .canvas {
      display: grid;
      gap: var(--space-4);
      min-width: 0;
    }
    .unit {
      display: grid;
      gap: var(--space-3);
      min-width: 0;
      padding: var(--space-4);
      border: 2px solid var(--tpi-border);
      border-radius: 3rem;
      background: var(--tpi-surface);
    }
    .unit[data-tone='0'] {
      border-color: var(--tpi-primary);
      background: color-mix(in srgb, var(--tpi-primary) 8%, var(--tpi-surface));
    }
    .unit[data-tone='1'] {
      border-color: var(--tpi-success);
      background: color-mix(in srgb, var(--tpi-success) 8%, var(--tpi-surface));
    }
    .unit[data-tone='2'] {
      border-color: var(--tpi-warning);
      background: color-mix(in srgb, var(--tpi-warning) 8%, var(--tpi-surface));
    }
    .unit[data-tone='3'] {
      border-color: var(--tpi-danger);
      background: color-mix(in srgb, var(--tpi-danger) 8%, var(--tpi-surface));
    }
    .unit-name {
      margin: 0;
      font-size: var(--fs-title-3);
      overflow-wrap: anywhere;
    }
    .unit-nodes {
      margin: 0;
      color: var(--tpi-text-secondary);
      font-size: var(--fs-small);
      overflow-wrap: anywhere;
    }
    .nodes {
      display: flex;
      flex-wrap: wrap;
      gap: var(--space-2);
    }
    .pick {
      display: inline-flex;
      flex-direction: column;
      align-items: flex-start;
      gap: 0.125rem;
      min-height: 2.75rem;
      max-width: 100%;
      border-radius: var(--radius-pill);
      text-align: start;
      white-space: normal;
    }
    .unit-pick {
      justify-self: start;
    }
    .pick:focus-visible {
      outline: 3px solid var(--tpi-text);
      outline-offset: 2px;
    }
    .pick[aria-pressed='true'] {
      outline: 3px solid var(--tpi-text);
      outline-offset: 2px;
    }
    .pick[aria-disabled='true'] {
      border-style: dashed;
      opacity: 0.75;
    }
    .pick-name {
      overflow-wrap: anywhere;
    }
    .pick-note,
    .pick-check {
      font-size: var(--fs-micro);
    }
    .visually-hidden {
      position: absolute;
      width: 1px;
      height: 1px;
      margin: -1px;
      padding: 0;
      overflow: hidden;
      clip-path: inset(50%);
      white-space: nowrap;
    }
  `,
})
export class RequirementsCanvasComponent {
  private readonly i18n = inject(I18nPort);

  /** Whether the targets are nodes (a node rule) or units (a unit rule). */
  readonly mode = input.required<RequirementOwner>();
  /** Units to draw, in course order. */
  readonly units = input.required<readonly RequirementUnit[]>();
  /** Ids marked in the candidate batch: what the next apply adds to the rule. */
  readonly selected = input<readonly string[]>([]);
  /** Ids the draft already requires, so the canvas can say so without marking them. */
  readonly inRule = input<readonly string[]>([]);

  /** A target was picked: pick it or take it out of the rule. */
  readonly toggled = output<RequirementPick>();
  /** A target the policy refuses was chosen; the canvas already announced why. */
  readonly blocked = output<string>();

  private readonly targets = viewChildren('target', { read: ElementRef });

  /** Last thing to read out: a moved focus or a refused target. */
  protected readonly announcement = signal('');

  protected readonly pickedIds = computed(() => new Set(this.selected()));
  private readonly ruleIds = computed(() => new Set(this.inRule()));

  protected isInRule(id: string): boolean {
    return this.ruleIds().has(id);
  }

  protected refusedNote(reasons: readonly PrerequisiteRejection[]): string {
    return this.i18n.t('requirementsPicker.canvas.refused', { reason: this.reasonOf(reasons) });
  }

  private reasonOf(reasons: readonly PrerequisiteRejection[]): string {
    return describePrerequisiteRejection(reasons, (key, params) => this.i18n.t(key, params));
  }

  protected isSelected(id: string): boolean {
    return this.pickedIds().has(id);
  }

  protected nodeNamesOf(unit: RequirementUnit): string {
    return unit.nodeNames.join(' · ');
  }

  protected pickItem(item: RequirementItem): void {
    this.pick(item.id, item.name, item.eligible, item.reasons);
  }

  protected pickUnit(unit: RequirementUnit): void {
    this.pick(unit.id, unit.name, unit.eligible, unit.reasons);
  }

  private pick(
    id: string,
    name: string,
    eligible: boolean,
    reasons: readonly PrerequisiteRejection[],
  ): void {
    if (!eligible) {
      this.announcement.set(
        this.i18n.t('requirementsPicker.canvas.blocked', { name, reason: this.reasonOf(reasons) }),
      );
      this.blocked.emit(name);
      return;
    }
    this.toggled.emit({ id, name, selected: !this.isSelected(id) });
  }

  /**
   * Arrow keys move along the targets in reading order. The focus itself is moved; the target it
   * lands on is announced, since moving focus silently is not enough for a screen reader.
   */
  protected onKeydown(event: KeyboardEvent): void {
    const keys = ['ArrowRight', 'ArrowLeft', 'ArrowDown', 'ArrowUp', 'Home', 'End'];
    if (!keys.includes(event.key)) return;
    const buttons: HTMLButtonElement[] = this.targets().map(
      target => target.nativeElement as HTMLButtonElement,
    );
    if (buttons.length === 0) return;
    const target = event.target instanceof Node ? event.target : null;
    const active = buttons.findIndex(
      button => target !== null && (button === target || button.contains(target)),
    );
    const from = active >= 0 ? active : 0;
    let next = from;
    if (event.key === 'ArrowRight' || event.key === 'ArrowDown') next = (from + 1) % buttons.length;
    if (event.key === 'ArrowLeft' || event.key === 'ArrowUp') {
      next = (from - 1 + buttons.length) % buttons.length;
    }
    if (event.key === 'Home') next = 0;
    if (event.key === 'End') next = buttons.length - 1;
    event.preventDefault();
    const button = buttons[next];
    button.focus();
    this.announcement.set(
      this.i18n.t('requirementsPicker.canvas.focus', {
        name: button.textContent?.trim() ?? '',
      }),
    );
  }
}
