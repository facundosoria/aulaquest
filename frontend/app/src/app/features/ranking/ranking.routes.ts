import { Routes } from '@angular/router';

import { toLastCourse } from '../courses/data-access/course-access.guard';
import { ROADMAP_DATA_PROVIDERS } from '../roadmap/roadmap.providers';
import { RankingPageComponent } from './pages/ranking-page/ranking-page.component';

export const RANKING_ROUTES: Routes = [
  {
    path: '',
    // `/ranking` is a sibling of `/roadmap`, so it does not inherit the roadmap route injector.
    // It spreads the shared data providers instead of redeclaring the adapters, so a change in
    // roadmap.providers.ts reaches ranking too (T-73.3).
    providers: ROADMAP_DATA_PROVIDERS,
    children: [
      { path: '', canActivate: [toLastCourse('ranking')], component: RankingPageComponent },
      // NAV-10: a course's ranking lives inside the course now; old links land there.
      {
        path: ':courseId',
        redirectTo: ({ params }) =>
          `/courses/${encodeURIComponent(params['courseId'] as string)}/ranking`,
      },
    ],
  },
];
