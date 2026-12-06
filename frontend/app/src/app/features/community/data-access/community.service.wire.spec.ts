import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';

import { firstValueFrom } from 'rxjs';

import { environment } from '../../../../environments/environment';
import { SKIP_ERROR_TOAST } from '../../../core/interceptors/auth.interceptor';
import { caseConverterInterceptor } from '../../../core/interceptors/case-converter.interceptor';
import { CommunityService } from './community.service';

/**
 * Pins the forum order wire contract with the real caseConverterInterceptor: the body leaves as
 * snake_case (`forum_ids`) and the answer is read as camelCase.
 */
describe('CommunityService forum order wire contract', () => {
  const URL = `${environment.apiUrl}/community/cohorts/cohort-1/forums/order`;

  let service: CommunityService;
  let controller: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
      ],
    });
    service = TestBed.inject(CommunityService);
    controller = TestBed.inject(HttpTestingController);
  });

  afterEach(() => controller.verify());

  it('sends PUT /forums/order with the ids as forum_ids and reads the list in camelCase', async () => {
    const promise = firstValueFrom(service.reorderForums('cohort-1', ['f-2', 'f-1', 'f-3']));

    const request = controller.expectOne(URL);
    expect(request.request.method).toBe('PUT');
    expect(request.request.body).toEqual({ forum_ids: ['f-2', 'f-1', 'f-3'] });
    expect(request.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    request.flush([
      {
        id: 'f-2',
        cohort_id: 'cohort-1',
        title: 'Dudas',
        description: null,
        display_order: 0,
        is_official: true,
        is_archived: false,
        created_by_user_id: 'u-1',
        created_at: '2026-10-19T00:00:00Z',
      },
    ]);

    const forums = await promise;
    expect(forums[0].id).toBe('f-2');
    expect(forums[0].cohortId).toBe('cohort-1');
    expect(forums[0].displayOrder).toBe(0);
    expect(forums[0].isArchived).toBe(false);
  });

  it('creates a forum without any display order in the body', () => {
    service.createForum('cohort-1', { title: 'Nuevo', description: 'Desc' }).subscribe();

    const request = controller.expectOne(`${environment.apiUrl}/community/cohorts/cohort-1/forums`);
    expect(request.request.method).toBe('POST');
    expect(request.request.body).toEqual({ title: 'Nuevo', description: 'Desc' });
    request.flush({});
  });
});
