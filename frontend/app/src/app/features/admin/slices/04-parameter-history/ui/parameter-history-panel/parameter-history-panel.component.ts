import { ChangeDetectionStrategy, Component, computed, inject, input, output } from '@angular/core';

import {
  GenericButton,
  GenericCallout,
  GenericDrawer,
  GenericEmptyState,
  GenericSkeleton,
} from '@2026-p4-fe/ui';

import { OverlayFocusDirective } from '../../../../../../core/a11y/overlay-focus.directive';
import { I18nPort } from '../../../../../../core/i18n/i18n.port';
import { TPipe } from '../../../../../../core/i18n/t.pipe';
import { parameterDisplayName } from '../../../01-parameters-catalog/data-access/global-parameter.model';
import { HistoryVersionView } from '../../data-access/parameter-history.model';
import { ParameterHistoryListComponent } from '../parameter-history-list/parameter-history-list.component';

/**
 * Drawer with the change history of a parameter, over the catalog table. The drawer brings the
 * header, the close button, Esc and the backdrop; its body scrolls on its own.
 * Presentational: the catalog page loads the versions and passes them in.
 */
@Component({
  selector: 'app-parameter-history-panel',
  standalone: true,
  imports: [
    GenericButton,
    GenericCallout,
    GenericDrawer,
    GenericEmptyState,
    GenericSkeleton,
    OverlayFocusDirective,
    ParameterHistoryListComponent,
    TPipe,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <!-- The page renders this component only while a history is open, so the drawer stays open. -->
    <generic-drawer
      [open]="true"
      side="right"
      size="md"
      [title]="'admin.backoffice.parameters.history.title' | t: { name: displayName() }"
      [subtitle]="summary()"
      [closeLabel]="'admin.backoffice.parameters.history.close' | t"
      (closed)="closed.emit()"
    >
      @if (loading()) {
        <div class="loading-state" role="status" aria-busy="true">
          <span class="tpi-sr-only">{{ 'admin.backoffice.parameters.history.loading' | t }}</span>
          <generic-skeleton variant="text" [lines]="6" aria-hidden="true" />
        </div>
      } @else if (error()) {
        <generic-callout
          tone="danger"
          [title]="'admin.backoffice.parameters.history.errorTitle' | t"
        >
          <p>{{ error() }}</p>
          <generic-button variant="ghost" size="sm" (click)="retry.emit()">
            {{ 'admin.backoffice.parameters.history.retry' | t }}
          </generic-button>
        </generic-callout>
      } @else if (versions().length === 0) {
        <generic-empty-state
          appearance="plain"
          [title]="'admin.backoffice.parameters.history.emptyTitle' | t"
          [description]="
            'admin.backoffice.parameters.history.emptyBody' | t: { name: displayName() }
          "
        />
      } @else {
        <app-parameter-history-list [versions]="versions()" [parameterKey]="parameterKey()" />
      }
    </generic-drawer>
  `,
  styles: `
    p {
      margin: 0;
    }

    .loading-state {
      display: flex;
      justify-content: center;
      padding: 2rem 0;
    }
  `,
})
export class ParameterHistoryPanelComponent {
  /** Key of the parameter, e.g. "PAR-01". */
  readonly parameterKey = input.required<string>();
  /** Name its catalog declares; the title falls back to the key when it is empty. */
  readonly parameterName = input('');
  /** What the title and the empty state call the parameter: its name, never a technical key. */
  protected readonly displayName = computed(() =>
    parameterDisplayName({ key: this.parameterKey(), name: this.parameterName() }),
  );
  /** Versions sorted newest first. */
  readonly versions = input.required<readonly HistoryVersionView[]>();
  /** True while the history is loading. */
  readonly loading = input(false);
  /** Message of the last failed load, if any. */
  readonly error = input<string | null>(null);

  /** Emits when the admin closes the drawer (close button, Esc or backdrop). */
  readonly closed = output<void>();
  /** Emits when the admin asks to load the history again. */
  readonly retry = output<void>();

  private readonly i18n = inject(I18nPort);

  /**
   * Number of versions, in the active language; it follows a language change. Empty while the
   * history loads or failed, when the count is not known yet.
   */
  protected readonly summary = computed(() => {
    this.i18n.lang();
    if (this.loading() || this.error()) return '';
    const count = this.versions().length;
    return count === 1
      ? this.i18n.t('admin.backoffice.parameters.history.versionsOne')
      : this.i18n.t('admin.backoffice.parameters.history.versionsOther', { count });
  });
}
