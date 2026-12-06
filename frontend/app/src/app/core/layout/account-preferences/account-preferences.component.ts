import { ChangeDetectionStrategy, Component, computed, inject, output } from '@angular/core';
import { RouterLink } from '@angular/router';

import {
  AppearanceName,
  AppearanceService,
  GenericSegmented,
  GenericSegmentedOption,
  ThemeName,
  ThemeService,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../i18n';
import { LanguageSwitcherComponent } from '../language-switcher/language-switcher.component';

/**
 * Preferences block of the account menu: appearance, light or dark theme, language and the palette link.
 * The color blind and dyslexia modes live only in the profile, under Appearance and color.
 */
@Component({
  selector: 'app-account-preferences',
  standalone: true,
  imports: [RouterLink, GenericSegmented, LanguageSwitcherComponent, TPipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './account-preferences.component.html',
  styleUrl: './account-preferences.component.css',
})
export class AccountPreferencesComponent {
  private readonly appearanceService = inject(AppearanceService);
  private readonly themeService = inject(ThemeService);
  private readonly i18n = inject(I18nPort);

  /** The palette link was followed, so the menu that holds this block can close. */
  readonly navigated = output<void>();

  protected readonly appearance = this.appearanceService.appearance;
  protected readonly theme = this.themeService.theme;

  protected readonly appearanceOptions = computed<GenericSegmentedOption[]>(() => {
    this.i18n.lang();
    return [
      { value: 'arcade', label: this.i18n.t('navbar.account.arcade') },
      { value: 'sober', label: this.i18n.t('navbar.account.sober') },
    ];
  });

  // Same order as the profile (Appearance and color), so the app offers one way to read it.
  protected readonly themeOptions = computed<GenericSegmentedOption[]>(() => {
    this.i18n.lang();
    return [
      { value: 'dark', label: this.i18n.t('navbar.account.dark') },
      { value: 'light', label: this.i18n.t('navbar.account.light') },
    ];
  });

  protected setAppearance(appearance: string): void {
    this.appearanceService.set(appearance as AppearanceName);
  }

  protected setTheme(theme: string): void {
    this.themeService.set(theme as ThemeName);
  }
}
