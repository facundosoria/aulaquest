import { HttpContext } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';

import { Observable } from 'rxjs';

import { HttpGenericService } from '../../../../../../core/http';
import { SKIP_ERROR_TOAST } from '../../../../../../core/interceptors/auth.interceptor';

import { SANDBOX_API_PATH } from '../auto-grading.models';

import {
  ExecutionTargetAssignment,
  ExecutionTargetAssignmentRequest,
  TestsScope,
} from './execution-target.models';

/**
 * Endpoint of the target assignment of a challenge.
 * @returns the assignment path
 */
export const executionTargetEndpoint = (): string =>
  `${SANDBOX_API_PATH}/grading/targets/assignment`;

/**
 * HTTP access to the execution target of a challenge (HU-10.3). The case-converter interceptor maps
 * the keys of the bodies, so the models are camelCase; the query keys of the `GET` are written as
 * the Sandbox expects them. Errors reach the caller as they are: the screen shows them inline.
 */
@Injectable({ providedIn: 'root' })
export class ExecutionTargetService {
  private readonly http = inject(HttpGenericService);

  /**
   * Reads the assignment and the targets the teacher can pick.
   * @param scope repository and path of the tests of the challenge
   * @returns the assignment state
   */
  get(scope: TestsScope): Observable<ExecutionTargetAssignment> {
    return this.http.get<ExecutionTargetAssignment>(executionTargetEndpoint(), {
      params: { tests_repo: scope.testsRepo, tests_path: scope.testsPath },
      context: new HttpContext().set(SKIP_ERROR_TOAST, true),
    });
  }

  /**
   * Assigns a target, or clears the assignment with a `null` target.
   * @param scope repository and path of the tests of the challenge
   * @param targetId target to assign, or null for the default one
   * @returns the updated assignment state
   */
  assign(scope: TestsScope, targetId: number | null): Observable<ExecutionTargetAssignment> {
    return this.http.put<ExecutionTargetAssignment, ExecutionTargetAssignmentRequest>(
      executionTargetEndpoint(),
      { ...scope, targetId },
      { context: new HttpContext().set(SKIP_ERROR_TOAST, true) },
    );
  }
}
