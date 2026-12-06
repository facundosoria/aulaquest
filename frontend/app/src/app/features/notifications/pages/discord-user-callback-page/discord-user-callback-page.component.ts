import { ChangeDetectionStrategy, Component, inject, OnInit } from '@angular/core';
import { ActivatedRoute, Router } from '@angular/router';

import { GenericPageLoading } from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../core/i18n';
import { ToastService } from '../../../../core/services/toast.service';
import { PersonalPreferencesService } from '../../data-access/services/personal-preferences.service';

/**
 * Handles the redirect return from Discord personal OAuth2 (scope=identify).
 * Confirms code and state with backend, notifies user, and navigates back to channel settings.
 */
@Component({
  selector: 'app-discord-user-callback-page',
  standalone: true,
  imports: [GenericPageLoading, TPipe],
  template: `
    <generic-page-loading
      [title]="'notifications.personalPreferences.discord.callbackConfirming' | t"
      [level]="1"
      [loading]="true"
    />
  `,
  styles: [
    `
      :host {
        display: block;
      }
    `,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class DiscordUserCallbackPageComponent implements OnInit {
  private readonly route = inject(ActivatedRoute);
  private readonly router = inject(Router);
  private readonly preferencesService = inject(PersonalPreferencesService);
  private readonly toast = inject(ToastService);
  private readonly i18n = inject(I18nPort);

  ngOnInit(): void {
    const params = this.route.snapshot.queryParamMap;
    const error = params.get('error');
    const code = params.get('code');
    const state = params.get('state');

    if (error) {
      this.toast.error(this.i18n.t('notifications.personalPreferences.discord.callbackCancelled'));
      void this.navigateBack();
      return;
    }

    if (!code || !state) {
      this.toast.error(this.i18n.t('notifications.personalPreferences.discord.callbackInvalid'));
      void this.navigateBack();
      return;
    }

    this.preferencesService.confirmDiscordOAuth({ state, code }).subscribe({
      next: () => {
        this.toast.success(this.i18n.t('notifications.personalPreferences.discordLinked'));
        void this.navigateBack();
      },
      error: () => {
        this.toast.error(this.i18n.t('notifications.personalPreferences.errorGeneratingDiscord'));
        void this.navigateBack();
      },
    });
  }

  private navigateBack(): Promise<boolean> {
    return this.router.navigate(['/notifications'], { queryParams: { tab: 'channels' } });
  }
}
