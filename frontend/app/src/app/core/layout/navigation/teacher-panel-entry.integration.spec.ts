import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { afterEach, describe, expect, it } from 'vitest';

import { availableHelpGuides } from '../../../features/help/data-access/help-guides';
import { meWithRole } from '../../../testing/me-with-role.testing';
import { Role } from '../../models/auth.model';
import { PermissionsService } from '../../services/permissions.service';
import { TokenStoreService } from '../../services/token-store.service';
import { UserCapabilitiesService } from '../../services/user-capabilities.service';
import { backofficeNavigation } from './navigation';

/** The real permissions of an account with a role and the codes of its pack (snapshot ready). */
function permissionsOf(role: Role, codes: readonly string[]): PermissionsService {
  const granted = new Set(codes);
  TestBed.configureTestingModule({
    providers: [
      provideRouter([]),
      {
        provide: UserCapabilitiesService,
        useValue: {
          state: signal('ready'),
          has: (code: string): boolean => granted.has(code),
        },
      },
    ],
  });
  TestBed.inject(TokenStoreService).setFromMe({ ...meWithRole(role), organizationId: 'org-tup' });
  return TestBed.inject(PermissionsService);
}

/** Whether the Backoffice menu built for those permissions leads to the teacher panel. */
function menuOffersThePanel(permissions: PermissionsService): boolean {
  return backofficeNavigation(capability => permissions.can(capability))
    .primary.flatMap(item => item.match ?? [item.path])
    .includes('/admin/reports/teacher');
}

function helpOffersThePanel(permissions: PermissionsService, role: Role): boolean {
  return availableHelpGuides(capability => permissions.can(capability), role).some(
    guide => guide.id === 'teacher-panel',
  );
}

// The menu and help specs stub `can()`: these build them from the real permissions, so the panel
// leaving the ADMIN view is checked end to end, not only in the permission table.
describe('teacher panel entry, with the real permissions', () => {
  const CODES = [
    'users.users.write',
    'backoffice.reports.read',
    'backoffice.org-reports.read',
    'backoffice.overview.read',
  ];

  afterEach(() => TestBed.resetTestingModule());

  it('never offers the panel to an ADMIN in the menu or in the help, whatever codes it holds', () => {
    const admin = permissionsOf('ADMIN', CODES);

    expect(menuOffersThePanel(admin)).toBe(false);
    expect(helpOffersThePanel(admin, 'ADMIN')).toBe(false);
  });

  it('keeps the panel in the menu and the help of a GESTOR with the course report code', () => {
    const gestor = permissionsOf('GESTOR', ['users.users.write', 'backoffice.reports.read']);

    expect(menuOffersThePanel(gestor)).toBe(true);
    expect(helpOffersThePanel(gestor, 'GESTOR')).toBe(true);
  });
});
