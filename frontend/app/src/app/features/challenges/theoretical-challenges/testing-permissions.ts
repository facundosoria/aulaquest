import { inject, Provider } from '@angular/core';

import { AuthService } from '../../../core/auth/auth.service';
import { PermissionsService } from '../../../core/services/permissions.service';

const HOLDERS: Readonly<Record<string, readonly string[]>> = {
  correctTheoreticalAnswers: ['PROFESSOR'],
  writeTheoreticalQuizzes: ['PROFESSOR', 'GESTOR'],
};

/** Specs: `PermissionsService.can` answers from the role of the mocked `AuthService.currentUser`. */
export function providePermissionsFromAuthRole(): Provider {
  return {
    provide: PermissionsService,
    useFactory: (): Pick<PermissionsService, 'can'> => {
      const auth = inject(AuthService);
      return {
        can: (capability: string): boolean =>
          HOLDERS[capability]?.includes(String(auth.currentUser()?.role)) ?? false,
      };
    },
  };
}
