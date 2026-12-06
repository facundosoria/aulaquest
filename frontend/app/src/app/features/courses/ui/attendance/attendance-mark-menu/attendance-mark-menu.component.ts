import {
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  input,
  output,
  signal,
} from '@angular/core';

import {
  GenericCheckbox,
  GenericPopover,
  GenericRadioGroup,
  GenericRadioOption,
} from '@2026-p4-fe/ui';

import { TPipe } from '../../../../../core/i18n';
import {
  AttendanceMark,
  toggleAttendanceTag,
} from '../../../data-access/attendance/attendance-marks';
import { AttendanceStatus } from '../../../data-access/attendance/attendance.models';

/** Gives every menu its own radio group name, so two open menus never share their choice. */
let nextMenuId = 0;

/**
 * Small window to change one attendance: present or absent (only one of them) and, below, the
 * complementary tags (late, left early...), which go with either of the two. Each change is handed
 * over at once; the window is not a form and has nothing to save. The trigger is the content the
 * page projects, so the cell keeps its own look.
 */
@Component({
  selector: 'app-attendance-mark-menu',
  standalone: true,
  imports: [GenericCheckbox, GenericPopover, GenericRadioGroup, TPipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <generic-popover
      [triggerLabel]="label()"
      [panelLabel]="label()"
      placement="bottom"
      alignment="start"
      [width]="260"
      [(open)]="open"
      (opened)="opened.emit()"
    >
      <span popoverTrigger class="trigger"><ng-content /></span>
      <div class="panel">
        <generic-radio-group
          [name]="radioName"
          [label]="'courses.attendance.history.matrix.menu.base' | t"
          orientation="horizontal"
          [options]="baseOptions()"
          [value]="baseValue()"
          (valueChange)="onBase($event)"
        />
        @if (tags().length > 0) {
          <div
            class="tags"
            role="group"
            [attr.aria-label]="'courses.attendance.history.matrix.menu.tags' | t"
          >
            <p class="tags-title">{{ 'courses.attendance.history.matrix.menu.tags' | t }}</p>
            @for (tag of tags(); track tag.id) {
              <generic-checkbox
                [label]="tag.name"
                [checked]="mark().tagIds.includes(tag.id)"
                (checkedChange)="onTag(tag.id, $event)"
              />
            }
          </div>
        }
      </div>
    </generic-popover>
  `,
  styles: `
    :host {
      display: inline-flex;
      min-width: 0;
    }

    .trigger {
      display: inline-flex;
    }

    .panel {
      display: grid;
      gap: var(--space-2);
      padding: var(--space-2);
    }

    .tags {
      display: grid;
      gap: var(--space-1);
    }

    .tags-title {
      margin: 0;
      font-size: var(--fs-small);
      font-weight: 600;
    }
  `,
})
export class AttendanceMarkMenuComponent {
  /** The mark the cell has now. */
  readonly mark = input.required<AttendanceMark>();
  readonly present = input.required<AttendanceStatus>();
  readonly absent = input.required<AttendanceStatus>();
  /** Complementary statuses offered with either present or absent. */
  readonly tags = input<AttendanceStatus[]>([]);
  /** Accessible name of the cell and of its window, for example "Ana Lopez, 12/03: Presente". */
  readonly label = input.required<string>();

  /** The whole mark after one change of the professor. */
  readonly markChange = output<AttendanceMark>();
  /** The window opened, with the mouse or the keyboard: the cell is the one being changed. */
  readonly opened = output<void>();

  /**
   * Whether the cell is the one the page is changing. When the keys move the page to another cell,
   * this window closes, so it never stays open over a cell that is no longer chosen.
   */
  readonly active = input<boolean>(true);

  protected readonly open = signal(false);

  constructor() {
    effect(() => {
      if (!this.active()) this.open.set(false);
    });
  }
  protected readonly radioName = `attendance-mark-${nextMenuId++}`;

  protected readonly baseOptions = computed<GenericRadioOption[]>(() => [
    { value: this.present().id, label: this.present().name },
    { value: this.absent().id, label: this.absent().name },
  ]);

  protected readonly baseValue = computed(() =>
    this.mark().present ? this.present().id : this.absent().id,
  );

  protected onBase(statusId: string | undefined): void {
    const present = statusId === this.present().id;
    if (present === this.mark().present) return;
    this.markChange.emit({ ...this.mark(), present });
  }

  protected onTag(tagId: string, on: boolean): void {
    this.markChange.emit(toggleAttendanceTag(this.mark(), tagId, on));
  }
}
