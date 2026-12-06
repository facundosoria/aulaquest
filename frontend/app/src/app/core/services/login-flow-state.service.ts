import { Injectable, signal } from '@angular/core';

import { SecondFactorMethod } from '../models/auth.model';

export interface PendingChallenge {
  challengeId: string;
  email: string;
  /** Validated destination used after the second authentication step. */
  returnUrl?: string | null;
  /** Null with an authenticator app: no code is mailed. */
  maskedEmail: string | null;
  channel: 'INSTITUTIONAL' | 'SECONDARY' | null;
  alternateAvailable: boolean;
  /** How the code is answered. Missing means e-mail. */
  secondFactor?: SecondFactorMethod;
  /** Whether the code screen offers to remember this device. */
  rememberDeviceAllowed?: boolean;
}

/** In-memory bridge between the password and verification-code login steps. */
@Injectable({ providedIn: 'root' })
export class LoginFlowState {
  private readonly pendingChallenge = signal<PendingChallenge | null>(null);

  readonly pending = this.pendingChallenge.asReadonly();

  set(challenge: PendingChallenge): void {
    this.pendingChallenge.set(challenge);
  }

  clear(): void {
    this.pendingChallenge.set(null);
  }
}
