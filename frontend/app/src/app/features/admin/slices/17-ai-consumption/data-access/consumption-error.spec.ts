import { HttpErrorResponse } from '@angular/common/http';

import { ApiError, ProblemDetails } from '../../../../../core/models/problem-details.model';

import {
  CONSUMPTION_ERROR_KEYS,
  ConsumptionProblem,
  consumptionErrorKey,
  describeConsumptionError,
  toConsumptionProblem,
} from './consumption-error';

/** Problem as it reaches the screen: the case converter already turned its keys into camelCase. */
function llmProblem(status: number, extensions: Record<string, unknown>): ProblemDetails {
  const code = typeof extensions['error'] === 'string' ? extensions['error'] : 'unknown';
  return {
    type: `urn:tpi:llm:problem:${code}`,
    title: 'Problem',
    status,
    detail: 'Technical detail the screen must not show',
    instance: '/api/llm/admin/consumption/summary',
    requestId: 'req-1',
    ...extensions,
  };
}

describe('consumption-error', () => {
  describe('toConsumptionProblem', () => {
    it('reads the code and the extensions of a problem wrapped by the auth interceptor', () => {
      const problem = toConsumptionProblem(
        new ApiError(llmProblem(422, { error: 'invalid_amount', minimumUsd: '3.2500' }), null),
      );

      expect(problem).toEqual({
        status: 422,
        code: 'invalid_amount',
        retryAfterSeconds: null,
        minimumUsd: '3.2500',
        availableUsd: null,
        parameter: null,
      });
    });

    it('reads a problem that arrives as a plain HttpErrorResponse', () => {
      const problem = toConsumptionProblem(
        new HttpErrorResponse({
          status: 409,
          error: llmProblem(409, { error: 'budget_exceeded', availableUsd: '1.5000' }),
        }),
      );

      expect(problem.code).toBe('budget_exceeded');
      expect(problem.availableUsd).toBe('1.5000');
    });

    it('keeps the seconds to wait of a 503', () => {
      const problem = toConsumptionProblem(
        new ApiError(llmProblem(503, { error: 'dependency_unavailable', retryAfter: 30 }), null),
      );

      expect(problem.status).toBe(503);
      expect(problem.retryAfterSeconds).toBe(30);
    });

    it('keeps the parameter the service refused', () => {
      const problem = toConsumptionProblem(
        new ApiError(llmProblem(422, { error: 'invalid_parameter', parameter: 'to' }), null),
      );

      expect(problem.parameter).toBe('to');
    });

    it('leaves the code empty for the 401 of the shared filter, which has no extension', () => {
      const problem = toConsumptionProblem(new ApiError(llmProblem(401, {}), null));

      expect(problem.status).toBe(401);
      expect(problem.code).toBeNull();
    });

    it('ignores a code outside the contract', () => {
      const problem = toConsumptionProblem(
        new ApiError(llmProblem(400, { error: 'something_else' }), null),
      );

      expect(problem.code).toBeNull();
    });

    it('reports status 0 when the request got no answer', () => {
      const problem = toConsumptionProblem(new HttpErrorResponse({ status: 0, error: null }));

      expect(problem.status).toBe(0);
      expect(problem.code).toBeNull();
    });

    it('reports status 0 for a value that is not an HTTP failure', () => {
      expect(toConsumptionProblem(new Error('boom')).status).toBe(0);
    });
  });

  describe('consumptionErrorKey', () => {
    const base = {
      retryAfterSeconds: null,
      minimumUsd: null,
      availableUsd: null,
      parameter: null,
    };

    it('picks the message of the contract code', () => {
      expect(consumptionErrorKey({ ...base, status: 404, code: 'not_found' })).toBe(
        CONSUMPTION_ERROR_KEYS.not_found,
      );
      expect(consumptionErrorKey({ ...base, status: 503, code: 'dependency_unavailable' })).toBe(
        CONSUMPTION_ERROR_KEYS.dependency_unavailable,
      );
    });

    it('falls back to the status when there is no code', () => {
      expect(consumptionErrorKey({ ...base, status: 401, code: null })).toBe(
        'admin.aiConsumption.errors.unauthenticated',
      );
      expect(consumptionErrorKey({ ...base, status: 403, code: null })).toBe(
        CONSUMPTION_ERROR_KEYS.forbidden,
      );
      expect(consumptionErrorKey({ ...base, status: 503, code: null })).toBe(
        CONSUMPTION_ERROR_KEYS.dependency_unavailable,
      );
      expect(consumptionErrorKey({ ...base, status: 0, code: null })).toBe(
        'admin.aiConsumption.errors.network',
      );
      expect(consumptionErrorKey({ ...base, status: 500, code: null })).toBe(
        'admin.aiConsumption.errors.unexpected',
      );
    });
  });

  describe('describeConsumptionError', () => {
    const failure = (overrides: Partial<ConsumptionProblem>): ConsumptionProblem => ({
      status: 422,
      code: null,
      retryAfterSeconds: null,
      minimumUsd: null,
      availableUsd: null,
      parameter: null,
      ...overrides,
    });
    const asUsd = (amount: string): string => `US$ ${amount}`;

    it('names the lowest amount accepted instead of a generic invalid amount', () => {
      expect(
        describeConsumptionError(failure({ code: 'invalid_amount', minimumUsd: '3.2500' }), asUsd),
      ).toEqual({
        titleKey: 'admin.aiConsumption.state.errorTitle',
        messageKey: 'admin.aiConsumption.errors.invalidAmountMinimum',
        params: { minimum: 'US$ 3.2500' },
      });
    });

    it('keeps the generic invalid amount when the service sends no minimum', () => {
      expect(describeConsumptionError(failure({ code: 'invalid_amount' }), asUsd).messageKey).toBe(
        CONSUMPTION_ERROR_KEYS.invalid_amount,
      );
    });

    it('names the amount still available when the budget is exceeded', () => {
      const text = describeConsumptionError(
        failure({ status: 409, code: 'budget_exceeded', availableUsd: '1.5000' }),
        asUsd,
      );

      expect(text.messageKey).toBe('admin.aiConsumption.errors.budgetExceededAvailable');
      expect(text.params).toEqual({ available: 'US$ 1.5000' });
    });

    it('names the parameter the service refused', () => {
      const text = describeConsumptionError(
        failure({ code: 'invalid_parameter', parameter: 'to' }),
        asUsd,
      );

      expect(text.messageKey).toBe('admin.aiConsumption.errors.invalidParameterNamed');
      expect(text.params).toEqual({ parameter: 'to' });
    });

    it('titles a denied access differently from a load that failed', () => {
      expect(
        describeConsumptionError(failure({ status: 403, code: 'forbidden' }), asUsd).titleKey,
      ).toBe('admin.aiConsumption.state.deniedTitle');
      expect(describeConsumptionError(failure({ status: 401 }), asUsd).titleKey).toBe(
        'admin.aiConsumption.state.deniedTitle',
      );
      expect(
        describeConsumptionError(failure({ status: 503, code: 'dependency_unavailable' }), asUsd)
          .titleKey,
      ).toBe('admin.aiConsumption.state.errorTitle');
    });
  });
});
