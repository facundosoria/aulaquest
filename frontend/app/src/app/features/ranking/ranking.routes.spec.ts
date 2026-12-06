import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';

import { RANKING_ROUTES } from './ranking.routes';

@Component({ template: '' })
class RankingDestinationStub {}

describe('RANKING_ROUTES', () => {
  it('redirects a legacy course ranking URL to that course ranking', async () => {
    TestBed.configureTestingModule({
      providers: [
        provideRouter([
          { path: 'ranking', children: RANKING_ROUTES },
          { path: 'courses/:courseId/ranking', component: RankingDestinationStub },
        ]),
      ],
    });

    await RouterTestingHarness.create('/ranking/42');

    expect(TestBed.inject(Router).url).toBe('/courses/42/ranking');
  });
});
