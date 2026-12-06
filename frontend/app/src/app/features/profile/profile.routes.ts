import { inject } from '@angular/core';
import { Routes } from '@angular/router';

import { hiddenPermissionGuard, permissionGuard } from '../../core/guards/permission.guard';
import { I18nPort } from '../../core/i18n';

/**
 * Routes for the Profile feature.
 */
export const PROFILE_ROUTES: Routes = [
  {
    // Sessions and the whitelist request hang from the profile: the group names it in the top bar and
    // sends its crumb to the profile, which is titled the same, so it is not repeated on the profile.
    path: '',
    title: () => inject(I18nPort).t('navbar.account.profile'),
    data: { breadcrumbPath: '/profile' },
    children: [
      {
        path: '',
        pathMatch: 'full',
        title: () => inject(I18nPort).t('navbar.account.profile'),
        loadComponent: () =>
          import('./pages/profile-page/profile-page.component').then(m => m.ProfilePageComponent),
      },
      {
        path: 'sessions',
        title: () => inject(I18nPort).t('profile.sessions.title'),
        loadComponent: () =>
          import('./pages/active-sessions-page/active-sessions-page.component').then(
            m => m.ActiveSessionsPageComponent,
          ),
      },
      {
        path: 'ai-keys',
        title: () => inject(I18nPort).t('profile.aiKeys.title'),
        // A role without personal keys (ADMIN, STUDENT) gets the 404, not a redirect.
        canMatch: [hiddenPermissionGuard('managePersonalAiKeys')],
        loadComponent: () =>
          import('./pages/ai-keys-page/ai-keys-page.component').then(m => m.AiKeysPageComponent),
      },
      {
        // The student's own AI key for the IDE assistant (BYOK). A role without it gets the 404.
        path: 'assistant-key',
        title: () => inject(I18nPort).t('profile.assistantKey.title'),
        canMatch: [hiddenPermissionGuard('manageOwnAssistantKey')],
        loadComponent: () =>
          import('./pages/assistant-key-page/assistant-key-page.component').then(
            m => m.AssistantKeyPageComponent,
          ),
      },
      {
        // The professor's access tokens for AI agents (MCP). A role without it gets the 404.
        path: 'agent-access',
        title: () => inject(I18nPort).t('profile.agentAccess.title'),
        canMatch: [hiddenPermissionGuard('manageAgentAccess')],
        loadComponent: () =>
          import('./pages/agent-access-page/agent-access-page.component').then(
            m => m.AgentAccessPageComponent,
          ),
      },
      {
        // Personal Git credentials: organization-scoped metadata management. Keys are issued
        // from the challenge clone drawer, never from this screen.
        path: 'git-credentials',
        title: () => inject(I18nPort).t('profile.gitCredentials.title'),
        canMatch: [permissionGuard('viewPersonalGitCredentials')],
        loadComponent: () =>
          import('./pages/git-credentials-page/git-credentials-page.component').then(
            m => m.GitCredentialsPageComponent,
          ),
      },
    ],
  },
  {
    path: 'public/:ref',
    title: () => inject(I18nPort).t('profile.publicProfile.title'),
    loadComponent: () =>
      import('./pages/public-profile-page/public-profile-page.component').then(
        m => m.PublicProfilePageComponent,
      ),
  },
];
