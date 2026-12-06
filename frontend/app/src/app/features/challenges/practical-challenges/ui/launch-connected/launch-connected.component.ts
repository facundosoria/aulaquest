import { ChangeDetectionStrategy, Component, input, output } from '@angular/core';
import { GenericBadge, GenericButton, GenericIcon } from '@2026-p4-fe/ui';

import { TPipe } from '../../../../../core/i18n';

/** What Stage 2 of the launch wizard shows once the app is connected: next steps and recovery. */
@Component({
  selector: 'app-launch-connected',
  imports: [GenericBadge, GenericButton, GenericIcon, TPipe],
  template: `
    <div class="conn-hero" role="status">
      <div class="conn-hero-left">
        <span class="conn-check" aria-hidden="true">
          <generic-icon name="check" [size]="18" />
        </span>
        <div>
          <h3 class="conn-title">
            {{ 'attemptLaunch.wizard.link.connectedTitle' | t }}
          </h3>
          <p class="small">
            {{ 'attemptLaunch.wizard.link.linkedBody' | t }}
          </p>
        </div>
      </div>
      <generic-badge tone="success">
        {{ 'attemptLaunch.wizard.link.linkedBadge' | t }}
      </generic-badge>
    </div>

    <ol class="next-3">
      @for (index of [0, 1, 2]; track index) {
        <li class="next-card">
          <div class="next-card-top">
            <span class="n" aria-hidden="true">{{ index + 1 }}</span>
            <b>
              {{ 'attemptLaunch.wizard.link.next.' + index + '.title' | t }}
            </b>
          </div>
          <small>
            {{ 'attemptLaunch.wizard.link.next.' + index + '.body' | t }}
          </small>
        </li>
      }
    </ol>

    <div class="conn-recover">
      <div>
        <strong class="conn-recover-title">
          {{ 'attemptLaunch.wizard.link.recoverTitle' | t }}
        </strong>
        <p class="small">{{ 'attemptLaunch.wizard.link.reopen' | t }}</p>
      </div>
      <generic-button
        variant="ghost"
        size="sm"
        [disabled]="!canRequest()"
        (click)="requestAnother.emit()"
        data-testid="request-command"
      >
        {{ 'attemptLaunch.wizard.link.closedApp' | t }}
      </generic-button>
    </div>
  `,
  styleUrl: './launch-connected.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class LaunchConnectedComponent {
  /** The student can ask for another code. */
  readonly canRequest = input(false);
  /** The student closed the app and wants another code. */
  readonly requestAnother = output<void>();
}
