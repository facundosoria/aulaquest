import { signal } from '@angular/core';
import type { Provider } from '@angular/core';

import { AuthService } from '../../../../core/auth/auth.service';

/** Test helper: provides a session with the given role instead of the real `AuthService`. */
export function provideSessionRole(role: 'student' | 'teacher' | 'admin'): Provider {
  return {
    provide: AuthService,
    useValue: {
      roles: signal(role),
      currentUser: signal({ id: `test-${role}`, email: '', firstName: '', lastName: '', role }),
    },
  };
}
