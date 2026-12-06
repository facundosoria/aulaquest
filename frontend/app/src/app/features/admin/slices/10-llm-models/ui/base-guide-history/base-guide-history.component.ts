import { ChangeDetectionStrategy, Component, input, output } from '@angular/core';

import { GenericBadge, GenericButton } from '@2026-p4-fe/ui';

import { AppDateTimePipe } from '../../../../../../core/format';
import { TPipe } from '../../../../../../core/i18n';

/** A version of the history, ready to show: the author and the origin are already worded. */
export interface BaseGuideHistoryRow {
  readonly version: number;
  readonly current: boolean;
  readonly floorChanged: boolean;
  readonly createdAt: string;
  readonly authorName: string;
  readonly sourceLabel: string;
  /** Null when the version carries no reason. */
  readonly reason: string | null;
  /** True for the version whose differences are on screen. */
  readonly compared: boolean;
}

/** The versions of the base guide, newest first, with what each one lets the admin do. */
@Component({
  selector: 'app-base-guide-history',
  imports: [AppDateTimePipe, GenericBadge, GenericButton, TPipe],
  templateUrl: './base-guide-history.component.html',
  styleUrl: './base-guide-history.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class BaseGuideHistoryComponent {
  readonly rows = input.required<readonly BaseGuideHistoryRow[]>();
  /** True while a change is being sent: no version can be restored meanwhile. */
  readonly busy = input(false);

  /** The admin wants the differences of this version against the one before it. */
  readonly compare = output<number>();
  /** The admin wants to go back to this version. */
  readonly restore = output<number>();
}
