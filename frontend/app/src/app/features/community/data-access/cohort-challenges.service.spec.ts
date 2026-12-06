import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';

import { firstValueFrom } from 'rxjs';

import { environment } from '../../../../environments/environment';
import { SKIP_ERROR_TOAST } from '../../../core/interceptors/auth.interceptor';
import { caseConverterInterceptor } from '../../../core/interceptors/case-converter.interceptor';
import { CohortChallengesService } from './cohort-challenges.service';

const URL = `${environment.apiUrl}/roadmap/courses/cohort-1/challenges`;

describe('CohortChallengesService', () => {
  let service: CohortChallengesService;
  let controller: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
      ],
    });
    service = TestBed.inject(CohortChallengesService);
    controller = TestBed.inject(HttpTestingController);
  });

  afterEach(() => controller.verify());

  it('reads the challenges of the cohort in camelCase and unwraps the envelope', async () => {
    const promise = firstValueFrom(service.list('cohort-1'));

    const request = controller.expectOne(URL);
    expect(request.request.method).toBe('GET');
    request.flush({
      data: [
        { challenge_id: 'ch-1', title: 'Graphs' },
        { challenge_id: 'ch-2', title: null },
      ],
    });

    expect(await promise).toEqual([
      { challengeId: 'ch-1', title: 'Graphs' },
      { challengeId: 'ch-2', title: null },
    ]);
  });

  it('encodes the cohort id in the path', async () => {
    const promise = firstValueFrom(service.list('a/b c'));

    const request = controller.expectOne(
      `${environment.apiUrl}/roadmap/courses/a%2Fb%20c/challenges`,
    );
    request.flush({ data: [] });

    expect(await promise).toEqual([]);
  });

  it('skips the error toast because the screen shows the failure inline', async () => {
    const promise = firstValueFrom(service.list('cohort-1'));

    const request = controller.expectOne(URL);
    expect(request.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    request.flush({ data: [] });
    await promise;
  });
});
