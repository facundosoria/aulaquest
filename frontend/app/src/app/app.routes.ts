import { Routes } from '@angular/router';

import { authGuard } from './core/auth/auth.guard';
import {
  organizationSessionRestoreGuard,
  platformSessionNamespaceGuard,
} from './core/auth/session-namespace.guard';
import { gatesGuard } from './core/guards/gates.guard';
import {
  AUTHENTICATED_SHELL_ROUTE,
  ONBOARDING_SCREEN_ROUTE,
} from './core/routing/authenticated-shell.routes';

/**
 * Root application routes.
 *
 * Auth screens: mounted from `AUTH_ROUTES`, outside the navbar shell. Each
 * screen declares its own guard there.
 * Protected routes (auth required): rendered under `MainLayoutComponent`
 * (navbar + router-outlet) and lazy-loaded per feature.
 */
export const routes: Routes = [
  {
    path: 'o/:slug',
    canMatch: [organizationSessionRestoreGuard],
    loadChildren: () =>
      import('./features/organization/organization.routes').then(m => m.ORGANIZATION_ROUTES),
  },
  {
    path: 'platform',
    canMatch: [platformSessionNamespaceGuard],
    loadChildren: () =>
      import('./features/organization/platform.routes').then(m => m.PLATFORM_ROUTES),
  },
  // ── Auth (public, guest-only and gate screens; guards live in AUTH_ROUTES) ─
  {
    path: '',
    pathMatch: 'full',
    redirectTo: 'login',
  },
  {
    // Empty path on purpose: when no auth screen matches, the router backtracks
    // to the shell below. Keep it before the shell and without pathMatch: 'full'.
    path: '',
    loadChildren: () => import('./features/auth/auth.routes').then(m => m.AUTH_ROUTES),
  },

  // ── Attendance scan: public on purpose, the student logs in from the page itself ──
  {
    path: 'attendance',
    loadChildren: () =>
      import('./features/courses/attendance-scan.routes').then(m => m.ATTENDANCE_SCAN_ROUTES),
  },

  // ── Harbor world (fullscreen 3D dock, outside the navbar shell) ─
  // Immersive WebGL experience: placed outside MainLayoutComponent so the canvas
  // commands the full viewport (100vw x 100dvh) without navbar clipping, sidebar
  // constraints, or parent scrollbar interference. It retains full security via
  // authGuard and gatesGuard; exit back to the platform is provided in-world via
  // the accessible "Back to courses" link.
  {
    path: 'harbor',
    canActivate: [authGuard, gatesGuard],
    loadChildren: () => import('./features/harbor/harbor.routes').then(m => m.HARBOR_ROUTES),
  },

  // ── Protected Routes (require authentication, rendered with the navbar) ─
  ONBOARDING_SCREEN_ROUTE,
  AUTHENTICATED_SHELL_ROUTE,

  // ── Fallback (no session) ──────────────────────────────────────
  {
    path: '**',
    loadComponent: () =>
      import('./core/ui/not-found-page/not-found-page.component').then(
        m => m.NotFoundPageComponent,
      ),
  },
];
