import { ChangeDetectionStrategy, Component, computed, input, output, signal } from '@angular/core';
import { GenericButton, GenericCallout, GenericInput } from '@2026-p4-fe/ui';

import { TPipe } from '../../../../core/i18n';
import {
  CreateFriendGroupRequest,
  FRIEND_GROUP_MAX_MEMBERS,
  FRIEND_GROUP_TITLE_MAX_LENGTH,
} from '../../data-access/chat.models';
import {
  ChatPeoplePickerComponent,
  PickablePerson,
} from '../chat-people-picker/chat-people-picker.component';

/**
 * "Nuevo grupo" form of the chat panel (HU-06): a name and the people to invite. The creator joins
 * the group and everybody chosen gets an invitation. It owns no HTTP: the container creates the
 * group and reports the failure back.
 */
@Component({
  selector: 'app-chat-new-group',
  standalone: true,
  imports: [ChatPeoplePickerComponent, GenericButton, GenericCallout, GenericInput, TPipe],
  template: `
    <form class="new-group" (submit)="$event.preventDefault(); submit()">
      <h3 class="new-group-title">{{ 'chat.newGroup.title' | t }}</h3>

      <generic-input
        [label]="'chat.newGroup.nameLabel' | t"
        [placeholder]="'chat.newGroup.namePlaceholder' | t"
        [hint]="'chat.newGroup.nameHint' | t"
        [maxlength]="titleMaxLength"
        [disabled]="busy()"
        [value]="name()"
        (valueChange)="name.set($event)"
      />

      <app-chat-people-picker
        class="new-group-picker"
        [people]="people()"
        [(selected)]="selected"
        [max]="maxInvitees"
        [disabled]="busy()"
      />

      @if (error(); as message) {
        <generic-callout tone="danger" [title]="'chat.newGroup.errorTitle' | t">
          <p class="new-group-error">{{ message }}</p>
        </generic-callout>
      }

      <div class="new-group-actions">
        <generic-button
          variant="ghost"
          type="button"
          [disabled]="busy()"
          (click)="cancelled.emit()"
        >
          {{ 'chat.newGroup.cancel' | t }}
        </generic-button>
        <generic-button type="submit" class="new-group-create" [disabled]="!canCreate()">
          {{ 'chat.newGroup.create' | t: { count: selected().size } }}
        </generic-button>
      </div>
    </form>
  `,
  styles: `
    :host {
      display: block;
      min-width: 0;
    }

    .new-group {
      display: flex;
      flex-direction: column;
      gap: var(--space-3);
      padding: var(--space-2);
    }

    .new-group-title {
      margin: 0;
      font-family: var(--font-ui);
      font-size: var(--fs-ui);
      font-weight: 700;
    }

    .new-group-picker {
      display: block;
      min-width: 0;
    }

    .new-group-error {
      margin: 0;
    }

    .new-group-actions {
      display: flex;
      flex-wrap: wrap;
      justify-content: flex-end;
      gap: var(--space-2);
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ChatNewGroupComponent {
  /** People the caller may invite: those of their courses. */
  readonly people = input.required<readonly PickablePerson[]>();
  /** True while the group is being created; the form waits. */
  readonly busy = input(false);
  /** Why the last attempt failed, in the person's language; null when nothing failed. */
  readonly error = input<string | null>(null);

  /** The person asked to create the group. */
  readonly create = output<CreateFriendGroupRequest>();
  /** The person gave the group up. */
  readonly cancelled = output<void>();

  readonly name = signal('');
  readonly selected = signal<ReadonlySet<string>>(new Set());

  protected readonly titleMaxLength = FRIEND_GROUP_TITLE_MAX_LENGTH;
  /** The creator takes one place of the group. */
  protected readonly maxInvitees = FRIEND_GROUP_MAX_MEMBERS - 1;

  readonly canCreate = computed(
    () =>
      !this.busy() &&
      this.selected().size > 0 &&
      this.name().trim().length <= FRIEND_GROUP_TITLE_MAX_LENGTH,
  );

  submit(): void {
    if (!this.canCreate()) {
      return;
    }
    this.create.emit({ title: this.name().trim(), memberIds: [...this.selected()] });
  }
}
