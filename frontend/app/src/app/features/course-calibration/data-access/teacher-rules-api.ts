import { inject, Injectable } from '@angular/core';
import { Observable } from 'rxjs';

import { HttpGenericService } from '../../../core/http';
import { notebookTraceHeaders } from '../../courses/data-access/notebook.service';
import { coursePath, QUIET_WIRE } from './course-calibration-api';
import {
  TeacherRule,
  TeacherRuleDecisionRequest,
  TeacherRuleDecisionResponse,
  TeacherRuleList,
} from './teacher-rules.models';

/**
 * The governed memory of a course (llm-service): the rules the teacher approved for the evaluator,
 * the proposal of a rule after a resolved doubt, the decision on it and the resolved cases that can
 * check a calibration. Every call carries `traceparent` and `X-Request-Id`; the screens explain
 * their own failures, so none raises the global error toast.
 */
@Injectable({ providedIn: 'root' })
export class TeacherRulesService {
  private readonly http = inject(HttpGenericService);

  /** @param courseId course cohort @returns its rules and the budget of rules in force */
  list(courseId: string): Observable<TeacherRuleList> {
    return this.http.get<TeacherRuleList>(`${coursePath(courseId)}/teacher-rules`, {
      ...QUIET_WIRE,
      headers: notebookTraceHeaders(),
    });
  }

  /**
   * Asks the system for the abstract rule behind a case the teacher just resolved. A proposal
   * never takes effect until the teacher approves it.
   */
  propose(courseId: string, attemptId: string): Observable<TeacherRule> {
    return this.http.post<TeacherRule>(
      `${coursePath(courseId)}/teacher-rule-proposals`,
      { attempt_id: attemptId },
      { ...QUIET_WIRE, headers: notebookTraceHeaders() },
    );
  }

  /** Approves (editing it if wanted), rejects or retires a rule. */
  decide(
    courseId: string,
    ruleId: string,
    request: TeacherRuleDecisionRequest,
  ): Observable<TeacherRuleDecisionResponse> {
    return this.http.post<TeacherRuleDecisionResponse>(
      `${coursePath(courseId)}/teacher-rules/${encodeURIComponent(ruleId)}/decision`,
      request,
      { ...QUIET_WIRE, headers: notebookTraceHeaders() },
    );
  }
}
