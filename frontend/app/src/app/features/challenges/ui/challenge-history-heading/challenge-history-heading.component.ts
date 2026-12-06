import { ChangeDetectionStrategy, Component, input } from '@angular/core';

import { GenericTitle } from '@2026-p4-fe/ui';

import { TPipe } from '../../../../core/i18n';
import { BackLinkComponent } from '../../../../shared/ui/back-link/back-link.component';

@Component({
  selector: 'app-challenge-history-heading',
  imports: [BackLinkComponent, GenericTitle, TPipe],
  template: `
    <div class="breadcrumbs">
      <app-back-link [to]="backHref()" [label]="'challengeHistory.back' | t" />
    </div>
    <header>
      <generic-title [level]="1">{{ 'challengeHistory.title' | t }}</generic-title>
      @if (challengeTitle()) {
        <p>
          {{ challengeTitle() }}
          @if (version()) {
            · {{ version() }}
          }
          @if (challengeType()) {
            · {{ challengeType() }}
          }
        </p>
      }
    </header>
  `,
  styleUrl: './challenge-history-heading.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ChallengeHistoryHeadingComponent {
  readonly challengeTitle = input('');
  readonly version = input('');
  readonly challengeType = input('');
  readonly backHref = input('/courses');
}
