import { HttpResourceRef } from '@angular/common/http';
import { Injectable, InjectionToken, inject } from '@angular/core';
import { Observable } from 'rxjs';

import { HttpGenericService } from '../../../core/http';
import { environment } from '../../../../environments/environment';
import { MockBankBalance } from './dev-mock-bank.models';

/**
 * Whether the dev-only "Modo dios" tools are available. Hidden by default in every
 * build; a local setup can opt in by providing this token as true.
 */
export const DEV_GOD_MODE_ENABLED = new InjectionToken<boolean>('DEV_GOD_MODE_ENABLED', {
  providedIn: 'root',
  factory: (): boolean => environment.godMode && !environment.production,
});

const BALANCE_ENDPOINT = '/market/dev/mock-bank/balance';

/**
 * Dev-only endpoints of tpi-market to read and tweak the caller's balance in its
 * in-memory mock Bank. They only exist when the backend runs with the mock Bank
 * (otherwise they answer 404). They require explicit local opt-in: see
 * {@link DEV_GOD_MODE_ENABLED}.
 */
@Injectable({ providedIn: 'root' })
export class DevMockBankService {
  private readonly httpService = inject(HttpGenericService);

  /** Reactive read of the caller's balance; it does not request anything while there is no course id. */
  balance(courseId: () => string | undefined): HttpResourceRef<MockBankBalance | undefined> {
    return this.httpService.resource<MockBankBalance>(() => {
      const id = courseId();
      // Query params are not touched by the case converter: the wire name is snake_case.
      return id ? { url: BALANCE_ENDPOINT, params: { course_id: id } } : undefined;
    });
  }

  /** Adds `amount` (> 0) coins to the caller's balance. */
  credit(courseId: string, amount: number): Observable<MockBankBalance> {
    return this.httpService.post<MockBankBalance>(`${BALANCE_ENDPOINT}/credit`, {
      courseId,
      amount,
    });
  }

  /** Sets the caller's balance to exactly `balance` (>= 0). */
  setBalance(courseId: string, balance: number): Observable<MockBankBalance> {
    return this.httpService.put<MockBankBalance>(BALANCE_ENDPOINT, { courseId, balance });
  }
}
