import { HttpResourceRef } from '@angular/common/http';
import { Injectable, Signal, inject } from '@angular/core';

import { HttpGenericService, skipErrorToast } from '../../../core/http';

import { StudentOrderDetail, StudentOrdersPage } from './student-orders.models';

@Injectable({ providedIn: 'root' })
export class StudentOrdersService {
  private readonly http = inject(HttpGenericService);

  /**
   * The UI uses page one; Spring uses page zero. Identity comes from gateway cookies. Quiet on
   * failure: the purchases page shows its own error or "unavailable" state.
   */
  history(
    courseId: Signal<string | undefined>,
    page: Signal<number>,
    size: Signal<number> | number = 10,
  ): HttpResourceRef<StudentOrdersPage | undefined> {
    return this.http.resource<StudentOrdersPage>(() => {
      const id = courseId();
      if (!id) return undefined;
      return {
        url: '/market/orders',
        params: {
          courseId: id,
          page: Math.max(0, page() - 1),
          size: typeof size === 'number' ? size : size(),
        },
        context: skipErrorToast(),
      };
    });
  }

  /**
   * One order, polled by the purchase tracker. Quiet on failure: a read the student did not ask
   * for, retried on the next tick; the tracker says so only when it gives up (`interrupted`).
   */
  detail(orderId: Signal<string | undefined>): HttpResourceRef<StudentOrderDetail | undefined> {
    return this.http.resource<StudentOrderDetail>(() => {
      const id = orderId();
      return id
        ? { url: `/market/orders/${encodeURIComponent(id)}`, context: skipErrorToast() }
        : undefined;
    });
  }
}
