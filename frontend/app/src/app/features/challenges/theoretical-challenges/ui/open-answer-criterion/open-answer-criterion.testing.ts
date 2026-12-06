import { Provider, signal } from '@angular/core';
import { EMPTY, Observable, of, throwError } from 'rxjs';

import { CohortContextFacade } from '../../../../courses/data-access/cohort-context.facade';
import {
  OpenAnswerRubric,
  RubricSuggestion,
  RubricSuggestionRequest,
} from '../../data-access/open-answer-rubric.models';
import { OpenAnswerRubricService } from '../../data-access/open-answer-rubric.service';

/** What a spec decides about the rubric catalog and the assistant behind `app-open-answer-criterion`. */
export interface OpenAnswerRubricStub {
  /** The predefined rubrics the catalog answers; none by default. */
  rubrics?: readonly OpenAnswerRubric[];
  /** The catalog cannot be read. */
  catalogFails?: boolean;
  /** What the assistant answers; by default it never does. */
  suggest?: (
    courseCohortId: string,
    request: RubricSuggestionRequest,
  ) => Observable<RubricSuggestion>;
  /** Whether the course uses AI; `null` leaves the course context unloaded. */
  aiEnabled?: boolean | null;
}

/**
 * Providers that keep the criterion field of an open question away from the network in specs
 * that render the question form: an empty catalog and an assistant that does not answer.
 * @param stub what the spec wants the catalog, the assistant and the course to say
 * @returns the providers to add to the testing module
 */
export function provideOpenAnswerRubricStub(stub: OpenAnswerRubricStub = {}): Provider[] {
  const cohort = signal(
    stub.aiEnabled === undefined || stub.aiEnabled === null ? null : { aiEnabled: stub.aiEnabled },
  );
  return [
    {
      provide: OpenAnswerRubricService,
      useValue: {
        list: (): Observable<{ rubrics: readonly OpenAnswerRubric[] }> =>
          stub.catalogFails
            ? throwError(() => new Error('catalog unavailable'))
            : of({ rubrics: stub.rubrics ?? [] }),
        suggest: stub.suggest ?? ((): Observable<never> => EMPTY),
      },
    },
    { provide: CohortContextFacade, useValue: { cohort } },
  ];
}
