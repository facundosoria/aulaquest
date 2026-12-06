import { MeResponse, Role } from '../core/models/auth.model';

/** Test helper: builds the "me" response for a given role. */
export function meWithRole(role: Role): MeResponse {
  return {
    id: 'u-1',
    firstNames: 'Test',
    lastNames: 'User',
    email: 'usuario119@example.com',
    role,
    accountStatus: 'ACTIVE',
    mustChangePassword: false,
    firstLogin: false,
    guidedTourCompleted: true,
    emailVerified: true,
  };
}
