import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';

import { GenericBadge } from '@2026-p4-fe/ui';

import { TPipe } from '../../../../../core/i18n';
import { WorkspaceStatus } from '../../data-access/assessment-pairing.models';

const TONES = { PROVISIONING: 'gold', READY: 'success', FAILED: 'danger' } as const;

/**
 * Chip with the state of the student repository ("Repositorio: preparando / listo / con error").
 * The state is carried by its text, never by the colour alone, and it sits in a polite live region
 * so a screen reader hears the change without the student moving. The container renders it only
 * when the backend reports a state.
 */
@Component({
  selector: 'app-workspace-chip',
  imports: [GenericBadge, TPipe],
  template: `
    <div aria-live="polite" data-testid="workspace-chip" [attr.data-status]="status()">
      <generic-badge [tone]="tone()">{{ 'workspaceStatus.chip.' + status() | t }}</generic-badge>
    </div>
  `,
  styles: `
    :host {
      display: block;
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class WorkspaceChipComponent {
  /** Repository state to show. */
  readonly status = input.required<WorkspaceStatus>();

  protected readonly tone = computed(() => TONES[this.status()]);
}
