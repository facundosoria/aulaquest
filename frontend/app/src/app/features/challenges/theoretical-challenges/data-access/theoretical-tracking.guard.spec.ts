import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter, Router, UrlSegment } from '@angular/router';
import { firstValueFrom, isObservable } from 'rxjs';
import { describe, expect, it } from 'vitest';
import { caseConverterInterceptor } from '../../../../core/interceptors/case-converter.interceptor';
import { theoreticalTrackingGuard } from './theoretical-tracking.guard';

describe('theoreticalTrackingGuard', () => {
  it.each([
    ['THEORETICAL', true],
    ['PRACTICAL', false],
  ])('selecciona %s sin alterar la ruta práctica', async (type, expected) => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
        provideRouter([]),
      ],
    });
    const result = TestBed.runInInjectionContext(() =>
      theoreticalTrackingGuard(
        {},
        [new UrlSegment('challenge-1', {}), new UrlSegment('tracking', {})],
        TestBed.inject(Router).routerState.snapshot.root,
      ),
    );
    if (!isObservable(result)) throw new Error('Se esperaba una consulta observable');
    const value = firstValueFrom(result);
    const http = TestBed.inject(HttpTestingController);
    http
      .expectOne('/api/engine-challenge/challenges/challenge-1')
      .flush({ id: 'challenge-1', type, current_version: 2 });
    expect(await value).toBe(expected);
    http.verify();
  });
  it('deja que el seguimiento existente informe el error de lectura del desafío', async () => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([])],
    });
    const result = TestBed.runInInjectionContext(() =>
      theoreticalTrackingGuard(
        {},
        [new UrlSegment('challenge-1', {})],
        TestBed.inject(Router).routerState.snapshot.root,
      ),
    );
    if (!isObservable(result)) throw new Error('Se esperaba una consulta observable');
    const value = firstValueFrom(result);
    const http = TestBed.inject(HttpTestingController);
    http
      .expectOne('/api/engine-challenge/challenges/challenge-1')
      .flush({}, { status: 503, statusText: 'Unavailable' });
    expect(await value).toBe(false);
    http.verify();
  });
});
