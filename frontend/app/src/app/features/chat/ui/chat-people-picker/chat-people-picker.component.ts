import { ChangeDetectionStrategy, Component, computed, input, model, signal } from '@angular/core';
import {
  GenericAvatar,
  GenericBadge,
  GenericCheckbox,
  GenericEmptyState,
  GenericIcon,
  GenericIconButton,
  GenericInput,
} from '@2026-p4-fe/ui';

import { TPipe } from '../../../../core/i18n';
import { chatRoleLabelKey } from '../../data-access/course-people.logic';
import { foldText } from '../../../../core/utils/fold-text';

/** A person the picker can offer. */
export interface PickablePerson {
  readonly userId: string;
  readonly name: string;
  readonly role: string;
  readonly courseTag?: string | null;
}

/**
 * Presentational selector of people for a friend group (HU-06): search, mark and unmark, and the
 * chips of those already chosen. It raises no requests and knows no service: the container feeds
 * the candidates and reads the selection back through `selected`. A person may arrive once per
 * shared course, so the component lists them once, keeping the first course tag.
 */
@Component({
  selector: 'app-chat-people-picker',
  standalone: true,
  imports: [
    GenericAvatar,
    GenericBadge,
    GenericCheckbox,
    GenericEmptyState,
    GenericIcon,
    GenericIconButton,
    GenericInput,
    TPipe,
  ],
  template: `
    <div class="picker">
      <generic-input
        type="search"
        [label]="'chat.peoplePicker.search' | t"
        [(value)]="query"
        [disabled]="disabled()"
      />

      @if (selectedPeople().length > 0) {
        <ul class="chips" role="list">
          @for (person of selectedPeople(); track person.userId) {
            <li class="chip">
              <span class="chip-name">{{ person.name }}</span>
              <button
                genericIconButton
                size="sm"
                type="button"
                class="chip-remove"
                [attr.aria-label]="'chat.peoplePicker.remove' | t: { name: person.name }"
                [attr.title]="'chat.peoplePicker.remove' | t: { name: person.name }"
                [disabled]="disabled()"
                (click)="deselect(person)"
              >
                <generic-icon name="close" />
              </button>
            </li>
          }
        </ul>
      }

      <p class="count" aria-live="polite">
        @if (max() !== null) {
          {{ 'chat.peoplePicker.selectedOfMax' | t: { count: selectedCount(), max: max() ?? 0 } }}
        } @else {
          {{ 'chat.peoplePicker.selected' | t: { count: selectedCount() } }}
        }
      </p>

      @if (people().length === 0) {
        <generic-empty-state [title]="'chat.peoplePicker.empty' | t" />
      } @else if (visiblePeople().length === 0) {
        <generic-empty-state [title]="'chat.peoplePicker.noMatches' | t" />
      } @else {
        <fieldset class="people">
          <legend class="visually-hidden">{{ 'chat.peoplePicker.legend' | t }}</legend>
          <ul class="people-list" role="list">
            @for (person of visiblePeople(); track person.userId) {
              <li
                class="person"
                [class.person-unavailable]="isUnavailable(person)"
                [class.person-disabled]="disabled()"
              >
                <generic-avatar size="md" [name]="person.name" aria-hidden="true" />
                <span class="person-body">
                  <generic-checkbox
                    [label]="person.name"
                    [checked]="isSelected(person)"
                    [disabled]="!canPick(person)"
                    (checkedChange)="pick(person, $event)"
                  />
                  @if (roleKey(person.role); as key) {
                    <span class="person-role">{{ key | t }}</span>
                  }
                  @if (isUnavailable(person)) {
                    <span class="person-note">{{ 'chat.peoplePicker.unavailable' | t }}</span>
                  }
                </span>
                @if (person.courseTag) {
                  <generic-badge tone="primary" appearance="soft" size="sm" class="person-course">
                    {{ person.courseTag }}
                  </generic-badge>
                }
              </li>
            }
          </ul>
        </fieldset>
      }
    </div>
  `,
  styles: `
    :host {
      display: block;
      min-width: 0;
    }

    .picker {
      display: flex;
      flex-direction: column;
      gap: var(--space-2);
      min-width: 0;
      padding: var(--space-2);
    }

    .chips {
      display: flex;
      flex-wrap: wrap;
      gap: var(--space-1);
      min-width: 0;
      margin: 0;
      padding: 0;
      list-style: none;
    }

    .chip {
      display: inline-flex;
      align-items: center;
      gap: var(--space-1);
      max-width: 100%;
      padding: 0 var(--space-1) 0 var(--space-2);
      border: var(--border-width) solid var(--border-subtle);
      border-radius: var(--radius-control);
      background: var(--bg-surface-alt);
    }

    .chip-name {
      overflow: hidden;
      color: var(--text-primary);
      font-family: var(--font-ui);
      font-size: var(--fs-small);
      text-overflow: ellipsis;
      white-space: nowrap;
    }

    .count {
      margin: 0;
      color: var(--text-muted);
      font-family: var(--font-ui);
      font-size: var(--fs-small);
    }

    .people {
      min-width: 0;
      margin: 0;
      padding: 0;
      border: 0;
    }

    /* The list scrolls inside the narrow panel instead of widening it. */
    .people-list {
      display: flex;
      flex-direction: column;
      gap: var(--space-1);
      max-height: 18rem;
      min-width: 0;
      margin: 0;
      padding: 0;
      overflow-y: auto;
      list-style: none;
    }

    .person {
      display: flex;
      align-items: center;
      gap: var(--space-3);
      min-width: 0;
      padding: var(--space-1) var(--space-2);
      border-radius: var(--radius-control);
    }

    .person-body {
      display: flex;
      flex: 1 1 auto;
      flex-direction: column;
      gap: 2px;
      min-width: 0;
    }

    /* A long name is cut with an ellipsis; the row never pushes the panel wider. */
    .person-body generic-checkbox {
      min-width: 0;
      overflow: hidden;
    }

    .person-role,
    .person-note {
      overflow: hidden;
      color: var(--text-muted);
      font-family: var(--font-ui);
      font-size: var(--fs-small);
      text-overflow: ellipsis;
      white-space: nowrap;
    }

    .person-course {
      flex: 0 0 auto;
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
      border: 0;
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ChatPeoplePickerComponent {
  readonly people = input.required<readonly PickablePerson[]>();
  /** Ids of the people chosen (two-way). */
  readonly selected = model<ReadonlySet<string>>(new Set<string>());
  /** Ids that cannot be chosen (already members or invited); shown disabled as "Ya está en el grupo". */
  readonly unavailable = input<ReadonlySet<string>>(new Set<string>());
  /** Most people that may be chosen; at the top the unchosen boxes are disabled. Null: no top. */
  readonly max = input<number | null>(null);
  /** Disables everything while the container sends. */
  readonly disabled = input(false);

  /** Text of the search field; it only filters what is on screen. */
  protected readonly query = signal('');

  /** Candidates, each person once even when they arrive once per shared course. */
  readonly uniquePeople = computed(() => {
    const seen = new Set<string>();
    const people: PickablePerson[] = [];
    for (const person of this.people()) {
      if (seen.has(person.userId)) {
        continue;
      }
      seen.add(person.userId);
      people.push(person);
    }
    return people;
  });

  /** Candidates matching the search, without distinguishing case or accents. */
  readonly visiblePeople = computed(() => {
    const text = foldText(this.query());
    if (!text) {
      return this.uniquePeople();
    }
    return this.uniquePeople().filter(person => foldText(person.name).includes(text));
  });

  /** The chosen people, in the order the candidates were offered. */
  readonly selectedPeople = computed(() => {
    const selected = this.selected();
    return this.uniquePeople().filter(person => selected.has(person.userId));
  });

  readonly selectedCount = computed(() => this.selected().size);

  /** Label of a role, shown under the person's name. */
  protected readonly roleKey = chatRoleLabelKey;

  isSelected(person: PickablePerson): boolean {
    return this.selected().has(person.userId);
  }

  isUnavailable(person: PickablePerson): boolean {
    return this.unavailable().has(person.userId);
  }

  /** Whether the checkbox of a row may be toggled right now. */
  canPick(person: PickablePerson): boolean {
    if (this.disabled() || this.isUnavailable(person)) {
      return false;
    }
    if (this.isSelected(person)) {
      return true;
    }
    const max = this.max();
    return max === null || this.selectedCount() < max;
  }

  /** Marks or unmarks a person, honouring the top and the unavailable ids. */
  pick(person: PickablePerson, checked: boolean): void {
    if (!this.canPick(person)) {
      return;
    }
    this.write(person, checked);
  }

  /** Takes a person out of the selection from their chip. */
  deselect(person: PickablePerson): void {
    if (this.disabled() || !this.isSelected(person)) {
      return;
    }
    this.write(person, false);
  }

  private write(person: PickablePerson, checked: boolean): void {
    const next = new Set(this.selected());
    if (checked) {
      next.add(person.userId);
    } else {
      next.delete(person.userId);
    }
    this.selected.set(next);
  }
}
