import { ChangeDetectionStrategy, Component, computed, inject } from '@angular/core';

import { GenericSelect, GenericSelectOption } from '@2026-p4-fe/ui';

import { I18nPort, TPipe, isSupportedLang } from '../../i18n';
import { LoggerService } from '../../logger/logger.service';

/** Language switcher shown in the navbar `[account]` slot. */
@Component({
  selector: 'app-language-switcher',
  standalone: true,
  imports: [GenericSelect, TPipe],
  template: `
    <div class="language-switcher">
      <generic-select
        [ariaLabel]="'navbar.language' | t"
        [options]="options()"
        [value]="i18n.lang()"
        (valueChange)="onChange($event)"
      />
    </div>
  `,
  styles: [
    `
      .language-switcher {
        width: var(--language-switcher-width, 8.5rem);
      }
    `,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class LanguageSwitcherComponent {
  protected readonly i18n = inject(I18nPort);
  private readonly logger = inject(LoggerService);

  /** Each language's full name, in the active language ("Español" / "Spanish"). */
  private readonly names = this.i18n.availableLangs.map(lang => ({
    lang,
    label: this.i18n.translate(`navbar.languages.${lang}`),
  }));

  readonly options = computed<GenericSelectOption[]>(() =>
    this.names.map(({ lang, label }) => ({ value: lang, label: label() })),
  );

  protected onChange(value: string): void {
    if (isSupportedLang(value)) {
      // A dictionary that fails to load keeps the current language, which still works.
      this.i18n
        .selectLang(value)
        .catch((error: unknown) => this.logger.error('Could not switch the language', error));
    }
  }
}
