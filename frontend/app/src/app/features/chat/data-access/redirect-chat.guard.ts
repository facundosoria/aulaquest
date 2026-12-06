import { inject } from '@angular/core';
import { CanActivateFn, Router } from '@angular/router';

/**
 * Chat opens only from the button beside the bell. Old chat urls go back to
 * the dashboard and do not open the panel.
 */
export const redirectChatGuard: CanActivateFn = () => inject(Router).createUrlTree(['/dashboard']);
