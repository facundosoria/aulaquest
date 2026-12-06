import '@angular/compiler';

import { describe, expect, it } from 'vitest';

import { AUTHENTICATED_SHELL_ROUTE } from '../../core/routing/authenticated-shell.routes';
import { ORGANIZATION_ROUTES } from './organization.routes';

describe('organization feature routes', () => {
  it('keeps the slug context around auth, attendance, harbor, and the existing app shell', () => {
    const root = ORGANIZATION_ROUTES.find(route => route.path === '');
    const children = root?.children ?? [];

    expect(root?.canActivate).toBeDefined();
    expect(root?.canActivateChild).toBeDefined();
    expect(children.map(route => route.path)).toContain('attendance');
    expect(children.map(route => route.path)).toContain('harbor');
    expect(children).toContain(AUTHENTICATED_SHELL_ROUTE);
    expect(children[0]).toMatchObject({ path: '', pathMatch: 'full', redirectTo: 'login' });
  });
});
