import { inject } from '@angular/core';
import { Routes } from '@angular/router';

import { unsavedChangesGuard } from '../../core/guards/unsaved-changes.guard';
import { I18nPort } from '../../core/i18n';

import { NotificationsPageComponent } from './pages/notifications-page/notifications-page.component';

export const NOTIFICATIONS_ROUTES: Routes = [
  {
    path: '',
    title: () => inject(I18nPort).t('notifications.title'),
    // The channels tab keeps its matrix changes until they are saved.
    canDeactivate: [unsavedChangesGuard],
    component: NotificationsPageComponent,
  },
  {
    path: 'discord/callback',
    loadComponent: () =>
      import('./pages/discord-user-callback-page/discord-user-callback-page.component').then(
        m => m.DiscordUserCallbackPageComponent,
      ),
  },
  {
    path: 'discord/bot-callback',
    loadComponent: () =>
      import('./pages/discord-bot-callback-page/discord-bot-callback-page.component').then(
        m => m.DiscordBotCallbackPageComponent,
      ),
  },
];
