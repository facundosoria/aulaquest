import { ChangeDetectionStrategy, Component, input, output } from '@angular/core';

import { GenericButton, GenericCallout, GenericSpinner } from '@2026-p4-fe/ui';

import { TPipe } from '../../../../../core/i18n';

import {
  LanguageCatalogState,
  UnavailableLanguage,
} from '../../data-access/language-catalog.service';

/**
 * Presentational status of the language catalog: loading, an explicit failure with retry, an empty
 * catalog and the languages the backend lists as unavailable. It never offers a language of its own.
 */
@Component({
  selector: 'app-language-catalog-notice',
  imports: [GenericButton, GenericCallout, GenericSpinner, TPipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    @switch (state()) {
      @case ('loading') {
        <generic-spinner size="sm" [label]="'languageCatalog.loading' | t" />
      }
      @case ('error') {
        <generic-callout tone="danger" [title]="'languageCatalog.failed' | t">
          <p>{{ 'languageCatalog.failedHint' | t }}</p>
          <generic-button action variant="secondary" size="sm" type="button" (click)="retry.emit()">
            {{ 'languageCatalog.retry' | t }}
          </generic-button>
        </generic-callout>
      }
      @case ('ready') {
        @if (!availableCount()) {
          <generic-callout tone="warning" [title]="'languageCatalog.empty' | t">
            <p>{{ 'languageCatalog.emptyHint' | t }}</p>
          </generic-callout>
        }
        @if (unavailable().length) {
          <section class="unavailable" [attr.aria-label]="'languageCatalog.unavailableTitle' | t">
            <p class="unavailable-title">{{ 'languageCatalog.unavailableTitle' | t }}</p>
            <ul>
              @for (language of unavailable(); track language.code) {
                <li>
                  {{
                    (language.reason
                      ? 'languageCatalog.unavailableWithReason'
                      : 'languageCatalog.unavailable'
                    ) | t: { name: language.name, reason: language.reason ?? '' }
                  }}
                </li>
              }
            </ul>
          </section>
        }
      }
    }
  `,
  styles: `
    .unavailable {
      color: var(--tpi-text-secondary);
    }
    .unavailable-title {
      margin: 0 0 0.25rem;
      font-weight: 600;
    }
    ul {
      margin: 0;
      padding-left: 1.25rem;
      overflow-wrap: anywhere;
    }
  `,
})
export class LanguageCatalogNoticeComponent {
  readonly state = input.required<LanguageCatalogState>();
  /** Languages that can be chosen; zero in a ready catalog is reported as empty. */
  readonly availableCount = input(0);
  readonly unavailable = input<readonly UnavailableLanguage[]>([]);
  readonly retry = output<void>();
}
