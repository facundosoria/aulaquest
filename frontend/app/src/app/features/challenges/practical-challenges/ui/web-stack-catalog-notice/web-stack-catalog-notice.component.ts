import { ChangeDetectionStrategy, Component, input, output } from '@angular/core';

import { GenericButton, GenericCallout, GenericSpinner } from '@2026-p4-fe/ui';

import { TPipe } from '../../../../../core/i18n';

import { StackCatalogState } from '../../data-access/technology-selection.store';

/**
 * Presentational status of the stack catalog: waiting, an explicit failure with retry, and the
 * platform offering none. Without it the professor cannot tell "no stacks offered" from "the read
 * failed". It never offers a stack of its own.
 */
@Component({
  selector: 'app-web-stack-catalog-notice',
  imports: [GenericButton, GenericCallout, GenericSpinner, TPipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    @switch (state()) {
      @case ('loading') {
        <generic-spinner size="sm" [label]="'webStackSelector.loading' | t" />
      }
      @case ('error') {
        <generic-callout tone="danger" [title]="'webStackSelector.failed' | t">
          <p>{{ 'webStackSelector.failedHint' | t }}</p>
          <generic-button action variant="secondary" size="sm" type="button" (click)="retry.emit()">
            {{ 'webStackSelector.retry' | t }}
          </generic-button>
        </generic-callout>
      }
      @case ('ready') {
        @if (!count()) {
          <generic-callout tone="info" [title]="'webStackSelector.empty' | t">
            <p>{{ 'webStackSelector.emptyHint' | t }}</p>
          </generic-callout>
        }
      }
    }
  `,
})
export class WebStackCatalogNoticeComponent {
  readonly state = input.required<StackCatalogState>();
  /** Stacks the platform offers; zero in a ready catalog is reported as none. */
  readonly count = input(0);
  readonly retry = output<void>();
}
