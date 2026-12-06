import { ChangeDetectionStrategy, Component, computed, input, output, signal } from '@angular/core';
import {
  GenericButton,
  GenericCallout,
  GenericCheckbox,
  GenericIcon,
  GenericInput,
} from '@2026-p4-fe/ui';

import { TPipe } from '../../../../core/i18n';
import { FRIEND_GROUP_TITLE_MAX_LENGTH } from '../../data-access/chat.models';
import type { PanelDirectoryPerson } from '../../data-access/chat-panel.models';

/**
 * People the "+" of the chat opens. The container decides who is listed: the people of the caller's
 * courses, or whoever on the platform matches what was typed. This list shows them as given and
 * never filters them again. One person gets a 1:1 request. Marking at least one turns on
 * "Crear grupo", which asks for a name; the marks survive a change of the listed people, and the
 * people marked stay listed apart (with a way to take each one off) so the person can always see
 * who the group is being made with.
 */
@Component({
  selector: 'app-chat-compose-list',
  standalone: true,
  imports: [GenericButton, GenericCallout, GenericCheckbox, GenericIcon, GenericInput, TPipe],
  template: `
    <div class="compose">
      <generic-button
        class="compose-back"
        type="button"
        variant="ghost"
        size="sm"
        [disabled]="busy()"
        (click)="back.emit()"
      >
        {{ 'chat.compose.back' | t }}
      </generic-button>
      <p class="compose-hint">{{ 'chat.compose.hint' | t }}</p>

      @if (selectedCount() > 0) {
        <div
          class="compose-selected"
          role="group"
          [attr.aria-label]="'chat.compose.selected' | t: { count: selectedCount() }"
        >
          <p class="compose-selected-title">
            {{ 'chat.compose.selected' | t: { count: selectedCount() } }}
          </p>
          <ul class="compose-chips">
            @for (item of selectedPeople(); track item.userId) {
              <li class="compose-chip">
                <span class="compose-chip-name">{{ item.name }}</span>
                <generic-button
                  type="button"
                  variant="ghost"
                  size="sm"
                  class="compose-chip-remove"
                  [iconOnly]="true"
                  [disabled]="busy()"
                  [ariaLabel]="'chat.compose.remove' | t: { name: item.name }"
                  (click)="unselect(item.userId)"
                >
                  <generic-icon name="close" [size]="12" />
                </generic-button>
              </li>
            }
          </ul>
        </div>
      }

      <div class="compose-create">
        @if (askingName()) {
          <form class="compose-name" (submit)="$event.preventDefault(); confirmGroup()">
            <generic-input
              [label]="'chat.newGroup.nameLabel' | t"
              [placeholder]="'chat.newGroup.namePlaceholder' | t"
              [maxlength]="titleMax"
              [disabled]="busy()"
              [value]="name()"
              (valueChange)="name.set($event)"
            />
            <generic-button
              type="button"
              size="sm"
              [disabled]="busy() || selectedCount() < 1"
              (click)="confirmGroup()"
            >
              {{ 'chat.compose.createGroup' | t }}
            </generic-button>
          </form>
        } @else {
          <generic-button
            variant="secondary"
            size="sm"
            type="button"
            [disabled]="selectedCount() < 1 || busy()"
            (click)="askingName.set(true)"
          >
            {{ 'chat.compose.createGroup' | t }}
          </generic-button>
        }
      </div>

      @if (error(); as message) {
        <generic-callout tone="danger" [title]="'chat.newGroup.errorTitle' | t">
          <p class="compose-empty">{{ message }}</p>
        </generic-callout>
      }

      @if (people().length === 0) {
        <p class="compose-empty" [attr.role]="loading() ? 'status' : null">
          {{ (loading() ? 'chat.compose.searching' : 'chat.compose.empty') | t }}
        </p>
      } @else {
        <ul class="compose-list">
          @for (person of people(); track person.userId) {
            <li class="compose-row">
              <generic-checkbox
                [label]="person.name"
                [checked]="isSelected(person)"
                [disabled]="busy()"
                (checkedChange)="toggle(person, $event)"
              />
              <generic-button
                variant="ghost"
                size="sm"
                type="button"
                [disabled]="busy()"
                (click)="write.emit(person)"
              >
                {{ 'chat.compose.write' | t }}
              </generic-button>
            </li>
          }
        </ul>
      }
    </div>
  `,
  styles: `
    :host {
      display: block;
      min-width: 0;
    }

    .compose {
      display: flex;
      flex-direction: column;
      gap: var(--space-2);
      min-width: 0;
      padding: var(--space-2);
    }

    .compose-create {
      display: flex;
      justify-content: flex-start;
    }

    .compose-name {
      display: flex;
      flex-wrap: wrap;
      align-items: flex-end;
      gap: var(--space-2);
      width: 100%;
    }

    .compose-name generic-input {
      flex: 1 1 10rem;
      min-width: 0;
    }

    .compose-empty {
      margin: 0;
      color: var(--text-muted);
      font-size: var(--fs-small);
    }

    .compose-hint {
      margin: 0;
      color: var(--text-muted);
      font-size: var(--fs-small);
    }

    .compose-selected {
      display: flex;
      flex-direction: column;
      gap: var(--space-1);
      min-width: 0;
    }

    .compose-selected-title {
      margin: 0;
      font-size: var(--fs-small);
      font-weight: var(--fw-semibold);
    }

    .compose-chips {
      display: flex;
      flex-wrap: wrap;
      gap: var(--space-1);
      margin: 0;
      padding: 0;
      list-style: none;
    }

    .compose-chip {
      display: inline-flex;
      align-items: center;
      gap: var(--space-1);
      max-width: 100%;
      padding: var(--space-1) var(--space-2);
      border: 1px solid var(--border-subtle);
      border-radius: var(--radius-control);
      background: var(--surface-subtle);
      font-size: var(--fs-small);
    }

    .compose-chip-name {
      overflow: hidden;
      text-overflow: ellipsis;
      white-space: nowrap;
    }

    .compose-chip-remove {
      flex: 0 0 auto;
    }

    .compose-list {
      display: flex;
      flex-direction: column;
      gap: var(--space-1);
      margin: 0;
      padding: 0;
      list-style: none;
    }

    .compose-row {
      display: flex;
      align-items: center;
      justify-content: space-between;
      gap: var(--space-2);
      min-width: 0;
      padding: var(--space-1) var(--space-2);
      border-radius: var(--radius-control);
    }

    .compose-row generic-checkbox {
      min-width: 0;
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ChatComposeListComponent {
  readonly people = input.required<readonly PanelDirectoryPerson[]>();
  /** The search that fills the list is still waiting for its answer. */
  readonly loading = input(false);
  readonly busy = input(false);
  readonly error = input<string | null>(null);

  readonly write = output<PanelDirectoryPerson>();
  /** Asks the container to close the directory without choosing anybody. */
  readonly back = output<void>();
  readonly create = output<{ title: string; memberIds: readonly string[] }>();

  protected readonly titleMax = FRIEND_GROUP_TITLE_MAX_LENGTH;
  protected readonly name = signal('');
  protected readonly askingName = signal(false);
  /** Name of each person marked, by user id: the listed people may change, the marks stay. */
  private readonly selected = signal<ReadonlyMap<string, string>>(new Map());

  protected readonly selectedCount = computed(() => this.selected().size);

  protected readonly selectedPeople = computed(() =>
    [...this.selected()].map(([userId, name]) => ({ userId, name })),
  );

  protected isSelected(person: PanelDirectoryPerson): boolean {
    return this.selected().has(person.userId);
  }

  protected toggle(person: PanelDirectoryPerson, checked: boolean): void {
    if (checked) {
      this.selected.update(current => new Map(current).set(person.userId, person.name));
    } else {
      this.unselect(person.userId);
    }
  }

  protected unselect(userId: string): void {
    const next = new Map(this.selected());
    next.delete(userId);
    this.selected.set(next);
    if (next.size < 1) this.askingName.set(false);
  }

  protected confirmGroup(): void {
    if (this.busy() || this.selected().size < 1) return;
    this.create.emit({ title: this.name().trim(), memberIds: [...this.selected().keys()] });
  }
}
