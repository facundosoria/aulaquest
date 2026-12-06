import { TestBed } from '@angular/core/testing';
import { Observable, of } from 'rxjs';

import { HttpGenericService } from '../../../core/http/http-generic.service';
import { API } from '../../../core/config/api.config';
import {
  NotificationPreferenceKey,
  NotificationPreferencesService,
  defaultNotificationPreferences,
} from './notification-preferences.service';

class HttpStub {
  getEndpoint = '';
  putEndpoint = '';
  putBody: unknown;

  get<T>(endpoint: string): Observable<T> {
    this.getEndpoint = endpoint;
    return of({ preferences: [] } as T);
  }

  put<T>(endpoint: string, body: unknown): Observable<T> {
    this.putEndpoint = endpoint;
    this.putBody = body;
    return of({ key: 'STAFF_ACCESS_APPROVED', enabled: false } as T);
  }
}

describe('NotificationPreferencesService', () => {
  it('defaults all closed keys to enabled and updates only the own-profile key', () => {
    const http = new HttpStub();
    TestBed.configureTestingModule({
      providers: [NotificationPreferencesService, { provide: HttpGenericService, useValue: http }],
    });
    const service = TestBed.inject(NotificationPreferencesService);
    const keys: NotificationPreferenceKey[] = [
      'STAFF_ACCESS_REQUESTED',
      'STAFF_ACCESS_APPROVED',
      'STAFF_ACCESS_REJECTED',
    ];

    expect(defaultNotificationPreferences()).toEqual({
      STAFF_ACCESS_REQUESTED: true,
      STAFF_ACCESS_APPROVED: true,
      STAFF_ACCESS_REJECTED: true,
    });
    service.get().subscribe();
    service.update(keys[1], false).subscribe();

    expect(http.getEndpoint).toBe(API.notificationPreferences);
    expect(http.putEndpoint).toBe(`${API.notificationPreferences}/${keys[1]}`);
    expect(http.putBody).toEqual({ enabled: false });
  });
});
