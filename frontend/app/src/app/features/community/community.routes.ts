import { Type, inject } from '@angular/core';
import { Routes } from '@angular/router';

import { I18nPort } from '../../core/i18n';
import { unsavedChangesGuard } from '../../core/guards/unsaved-changes.guard';
import { communityEditorAccessGuard } from './data-access/community-editor-access.guard';
import { communityAccessGuard } from './data-access/community-access.guard';
import { communityModerationAccessGuard } from './data-access/community-moderation-access.guard';
import { CommunityAccessDeniedPageComponent } from './pages/community-access-denied-page/community-access-denied-page.component';
import { CommunityPageComponent } from './pages/community-page/community-page.component';

/**
 * Routes for the cohort community feature.
 */
export const COMMUNITY_ROUTES: Routes = [
  {
    path: '',
    title: () => inject(I18nPort).t('community.title'),
    canActivate: [communityAccessGuard],
    component: CommunityPageComponent,
  },
  {
    path: 'new',
    title: () => inject(I18nPort).t('community.postEditor.titleQuestion'),
    canActivate: [communityEditorAccessGuard],
    canDeactivate: [unsavedChangesGuard],
    loadComponent: loadPostEditor,
  },
  {
    // Same editor, loaded with the post. The creation guard would turn away an editor who cannot
    // post, so only the cohort access is checked here and the page enforces `canEditPost`.
    path: 'posts/:postId/edit',
    title: () => inject(I18nPort).t('community.thread.edit.title'),
    canActivate: [communityAccessGuard],
    canDeactivate: [unsavedChangesGuard],
    loadComponent: loadPostEditor,
  },
  {
    path: 'posts/:postId',
    canActivate: [communityAccessGuard],
    canDeactivate: [unsavedChangesGuard],
    loadComponent: () =>
      import('./pages/thread-page/thread-page.component').then(m => m.ThreadPageComponent),
  },
  {
    // Moderation tray of the cohort. The guard fills the community store with the caller's
    // permissions and sends whoever cannot moderate to the access-denied view.
    // No `title`: the page binds its own crumbs (Comunidad, Moderación); a route title would
    // add a second, misplaced crumb after the `Cursos` one of the parent route.
    path: 'moderation',
    canActivate: [communityModerationAccessGuard],
    loadComponent: () =>
      import('./pages/moderation-page/moderation-page.component').then(
        m => m.ModerationPageComponent,
      ),
  },
  {
    // Moderators now live in a tab of the moderation screen; old links land on that tab.
    path: 'moderators',
    redirectTo: 'moderation?tab=moderadores',
  },
  {
    path: 'access-denied',
    title: () => inject(I18nPort).t('courses.accessDenied.title'),
    component: CommunityAccessDeniedPageComponent,
  },
];

/** Creating and editing load one editor and preserve query parameters. */
function loadPostEditor(): Promise<Type<unknown>> {
  return import('./pages/post-editor-page/post-editor-page.component').then(
    m => m.PostEditorPageComponent,
  );
}
