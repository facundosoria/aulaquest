import { ChangeDetectionStrategy, Component } from '@angular/core';

import { GenericSkeleton, GenericSpinner } from '@2026-p4-fe/ui';

import { TPipe } from '../../../../../core/i18n';

/**
 * Presentational `preparing` moment of the launch flow: the attempt is still being created, so
 * there is no command yet. It says so in a status region and holds the place of the command with a
 * skeleton, so the panel does not jump when the real command replaces it. The heading and the
 * steps around it belong to the launch flow.
 */
@Component({
  selector: 'app-launch-preparing',
  imports: [GenericSkeleton, GenericSpinner, TPipe],
  template: `
    <div class="preparing" aria-busy="true">
      <div class="preparing-status">
        <generic-spinner size="sm" [label]="'attemptPreparing.commandLoading' | t" />
        <div role="status" data-testid="preparing-status">
          <p class="preparing-headline">{{ 'attemptPreparing.statusTitle' | t }}</p>
          <p class="preparing-text">{{ 'attemptPreparing.statusBody' | t }}</p>
        </div>
      </div>
      <div class="preparing-command" data-testid="preparing-command">
        <span class="tpi-sr-only">{{ 'attemptPreparing.commandLoading' | t }}</span>
        <div aria-hidden="true">
          <generic-skeleton variant="text" [lines]="2" />
        </div>
      </div>
    </div>
  `,
  styleUrl: './launch-preparing.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class LaunchPreparingComponent {}
