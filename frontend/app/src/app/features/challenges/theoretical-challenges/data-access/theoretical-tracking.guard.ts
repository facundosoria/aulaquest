import { inject } from '@angular/core';
import { CanMatchFn } from '@angular/router';
import { catchError, map, of } from 'rxjs';
import { HttpGenericService } from '../../../../core/http';
import { inlineErrors } from '../../data-access/challenge-error-message';
import { ChallengeCatalog } from '../../types/challenge-response';

/** Picks the theoretical tracking; practical challenges keep the shared route. */
export const theoreticalTrackingGuard: CanMatchFn = (_route, segments) =>
  inject(HttpGenericService)
    .get<ChallengeCatalog>('/engine-challenge/challenges/' + encodeURIComponent(segments[0].path), {
      context: inlineErrors(),
    })
    .pipe(
      map(challenge => challenge.type === 'THEORETICAL'),
      catchError(() => of(false)),
    );
