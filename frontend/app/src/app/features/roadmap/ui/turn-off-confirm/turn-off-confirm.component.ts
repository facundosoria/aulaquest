import { ChangeDetectionStrategy, Component, input, output } from '@angular/core';

import { GenericConfirmModal } from '@2026-p4-fe/ui';

import { TPipe } from '../../../../core/i18n';

/** Confirms removing a node from its dependents before making it unavailable. */
@Component({
  selector: 'app-turn-off-confirm',
  standalone: true,
  imports: [GenericConfirmModal, TPipe],
  templateUrl: './turn-off-confirm.component.html',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class TurnOffConfirmComponent {
  readonly name = input.required<string>();
  readonly requirerNames = input.required<readonly string[]>();
  readonly confirmed = output<void>();
  readonly cancelled = output<void>();
}
