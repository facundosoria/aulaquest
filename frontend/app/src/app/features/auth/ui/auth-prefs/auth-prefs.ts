import { ChangeDetectionStrategy, Component, computed, inject } from '@angular/core';

import {
  AppearanceName,
  AppearanceService,
  GenericSegmented,
  GenericSegmentedOption,
  ThemeName,
  ThemeService,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../core/i18n';
import { LanguageSwitcherComponent } from '../../../../core/layout/language-switcher/language-switcher.component';

/**
 * Theme (dark/light), appearance (arcade/sober) and language switches shown on every screen that
 * is seen before signing in, so the choice looks right before entering. Position it
 * from the parent.
 */
@Component({
  selector: 'app-auth-prefs',
  imports: [GenericSegmented, LanguageSwitcherComponent, TPipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: { role: 'group', '[attr.aria-label]': 'groupLabel()' },
  template: `
    <generic-segmented
      size="sm"
      [label]="'auth.stage.theme' | t"
      [options]="themeOptions()"
      [value]="theme()"
      (valueChange)="setTheme($event)"
    />
    <generic-segmented
      size="sm"
      [label]="'auth.stage.style' | t"
      [options]="appearanceOptions()"
      [value]="appearance()"
      (valueChange)="setAppearance($event)"
    />
    <app-language-switcher />
  `,
  styleUrl: './auth-prefs.css',
})
export class AuthPrefs {
  private readonly themeService = inject(ThemeService);
  private readonly appearanceService = inject(AppearanceService);
  private readonly i18n = inject(I18nPort);

  protected readonly groupLabel = computed(() => {
    this.i18n.lang();
    return this.i18n.t('auth.stage.preferences');
  });
  protected readonly theme = this.themeService.theme;
  protected readonly appearance = this.appearanceService.appearance;

  protected readonly themeOptions = computed<GenericSegmentedOption[]>(() => {
    this.i18n.lang();
    return [
      { value: 'dark', label: this.i18n.t('auth.stage.dark') },
      { value: 'light', label: this.i18n.t('auth.stage.light') },
    ];
  });

  protected readonly appearanceOptions = computed<GenericSegmentedOption[]>(() => {
    this.i18n.lang();
    return [
      { value: 'arcade', label: this.i18n.t('auth.stage.arcade') },
      { value: 'sober', label: this.i18n.t('auth.stage.fabio') },
    ];
  });

  protected setTheme(theme: string): void {
    this.themeService.set(theme as ThemeName);
  }

  protected setAppearance(appearance: string): void {
    this.appearanceService.set(appearance as AppearanceName);
  }
}
