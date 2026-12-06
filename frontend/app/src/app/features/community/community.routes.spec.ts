import { expect } from 'vitest';

import { unsavedChangesGuard } from '../../core/guards/unsaved-changes.guard';
import { communityAccessGuard } from './data-access/community-access.guard';
import { COMMUNITY_ROUTES } from './community.routes';

describe('Community editor routes', () => {
  it('opens the canonical editor and protects its draft', () => {
    const editor = COMMUNITY_ROUTES.find(route => route.path === 'new');
    expect(editor).toBeDefined();
    expect(editor?.canActivate).toHaveLength(1);
    expect(editor?.canDeactivate).toContain(unsavedChangesGuard);
    expect(editor?.loadComponent).toBeDefined();
  });

  it('protects the inline edits and the answer draft of a thread', () => {
    const thread = COMMUNITY_ROUTES.find(route => route.path === 'posts/:postId');
    expect(thread?.canDeactivate).toContain(unsavedChangesGuard);
  });

  it('no longer registers the duplicate creation route', () => {
    expect(COMMUNITY_ROUTES.some(route => route.path === 'posts/new')).toBe(false);
  });

  it('edits a post in the same editor, guarded by cohort access and the draft guard', async () => {
    const canonical = COMMUNITY_ROUTES.find(route => route.path === 'new');
    const edit = COMMUNITY_ROUTES.find(route => route.path === 'posts/:postId/edit');
    expect(edit).toBeDefined();
    // Not the creation guard: whoever may edit a post is decided by the page (canEditPost).
    expect(edit?.canActivate).toEqual([communityAccessGuard]);
    expect(edit?.canDeactivate).toContain(unsavedChangesGuard);
    expect(await edit?.loadComponent?.()).toBe(await canonical?.loadComponent?.());
  });

  it('resolves the edit route before the thread route', () => {
    const paths = COMMUNITY_ROUTES.map(route => route.path);
    expect(paths.indexOf('posts/:postId/edit')).toBeGreaterThanOrEqual(0);
    expect(paths.indexOf('posts/:postId/edit')).toBeLessThan(paths.indexOf('posts/:postId'));
  });
});

describe('Community moderation routes', () => {
  it('sends the old moderators route to the Moderadores tab of the moderation screen', () => {
    const moderators = COMMUNITY_ROUTES.find(route => route.path === 'moderators');

    expect(moderators?.redirectTo).toBe('moderation?tab=moderadores');
    expect(moderators?.loadComponent).toBeUndefined();
  });
});
