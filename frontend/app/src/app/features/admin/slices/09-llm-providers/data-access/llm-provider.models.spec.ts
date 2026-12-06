import { HttpErrorResponse } from '@angular/common/http';
import { describe, expect, it } from 'vitest';

import { spanishI18n } from '../../../../../core/i18n/i18n-testing';
import { ApiError, ProblemDetails } from '../../../../../core/models/problem-details.model';
import {
  functionName,
  hasBaseUrl,
  keyDateText,
  keyFundsMeter,
  modelKindLabel,
  needsKey,
  providerStateBadge,
  providerTestBadge,
  ProviderProtocol,
  ProviderUsage,
  toProviderProblem,
  usageLabel,
} from './llm-provider.models';

const field = (key: string, secret: boolean): ProviderProtocol['credentialFields'][number] => ({
  key,
  label: key,
  secret,
  required: true,
  hint: null,
});

describe('llm-provider.models', () => {
  it('toProviderProblem_readsCodeFieldAndUsages', () => {
    const conflict = new HttpErrorResponse({
      status: 409,
      error: {
        error: 'credential_duplicated',
        field: 'baseUrl',
        detail: 'Ya hay un proveedor con esa URL.',
      },
    });
    const inUse = new HttpErrorResponse({
      status: 409,
      error: { error: 'credential_in_use', usages: ['TUTOR · principal · llama', 7] },
    });

    expect(toProviderProblem(conflict)).toEqual({
      status: 409,
      error: 'credential_duplicated',
      detail: 'Ya hay un proveedor con esa URL.',
      field: 'baseUrl',
      usages: [],
    });
    expect(toProviderProblem(inUse).usages).toEqual(['TUTOR · principal · llama']);
  });

  it('toProviderProblem_preservesTheStatusOfAnApiErrorWithoutTrustingItsDetail', () => {
    const problem: ProblemDetails & { error: string; field: string } = {
      type: 'https://api.example/errors/provider-rejected',
      title: 'Unprocessable Entity',
      status: 422,
      detail: 'SECRET: credential validation internals',
      instance: '/llm/admin/providers',
      requestId: 'req-1',
      error: 'credential_duplicated',
      field: 'baseUrl',
    };

    const result = toProviderProblem(new ApiError(problem, null));

    expect(result).toEqual({
      status: 422,
      error: 'credential_duplicated',
      detail: 'SECRET: credential validation internals',
      field: 'baseUrl',
      usages: [],
    });
  });

  it('toProviderProblem_toleratesGatewayErrorsAndNonHttpFailures', () => {
    expect(
      toProviderProblem(new HttpErrorResponse({ status: 504, error: 'timeout' })).error,
    ).toBeNull();
    expect(toProviderProblem(new Error('boom')).status).toBe(0);
  });

  it('toProviderProblem_readsAProblemBodyThatArrivedAsText', () => {
    // `responseType: 'text'` (the SSE chat) leaves the problem+json as a raw string.
    const failure = new HttpErrorResponse({
      status: 409,
      error: JSON.stringify({ error: 'model_limit', detail: 'Ya hay 3 modelos.' }),
    });

    expect(toProviderProblem(failure).error).toBe('model_limit');
    expect(toProviderProblem(failure).detail).toBe('Ya hay 3 modelos.');
  });

  it('protocolHelpers_workForEveryAdapter', () => {
    const openAi: ProviderProtocol = {
      key: 'openai-compatible',
      displayName: 'OpenAI compatible',
      credentialFields: [field('baseUrl', false), field('apiKey', true)],
    };
    const onnx: ProviderProtocol = {
      key: 'onnx-local',
      displayName: 'Local ONNX',
      credentialFields: [],
    };

    expect(needsKey(openAi)).toBe(true);
    expect(hasBaseUrl(openAi)).toBe(true);
    expect(needsKey(onnx)).toBe(false);
    expect(hasBaseUrl(onnx)).toBe(false);
  });

  it('usageLabel_translatesFunctionAndRole', () => {
    const texts: Record<string, string> = {
      'admin.llm.functions.TUTOR.name': 'Tutor',
      'admin.llm.functions.EVALUATOR.name': 'Evaluador',
      'admin.llm.functions.principal': 'Principal',
      'admin.llm.functions.backup': 'Respaldo {{ n }}',
      'admin.llm.functions.candidateRole': 'candidato',
      'admin.llm.functions.unknownName': 'Función de IA',
    };
    const i18n = {
      t: (key: string, params?: Record<string, string | number>): string =>
        (texts[key] ?? key).replace('{{ n }}', String(params?.['n'] ?? '')),
    };
    const usage = (fn: string, role: string): ProviderUsage => ({
      function: fn,
      role,
      deploymentId: 'd',
      modelId: 'm',
      courseCohortId: null,
    });

    expect(usageLabel(usage('TUTOR', 'principal'), i18n)).toBe('Tutor · Principal');
    expect(usageLabel(usage('TUTOR', 'respaldo 2'), i18n)).toBe('Tutor · Respaldo 2');
    expect(usageLabel(usage('EVALUATOR', 'candidato'), i18n)).toBe('Evaluador · candidato');
    expect(usageLabel(usage('SUMMARY', 'otro'), i18n)).toBe('Función de IA · otro');
    expect(functionName('MODERATOR', i18n)).toBe('Función de IA');
  });

  describe('provider status', () => {
    const i18n = spanishI18n();

    it('providerStateBadge_namesTheKnownStates', () => {
      expect(providerStateBadge('ACTIVE', i18n)).toEqual({ tone: 'success', text: 'Activo' });
      expect(providerStateBadge('DISABLED', i18n)).toEqual({
        tone: 'neutral',
        text: 'Deshabilitado',
      });
    });

    it('providerStateBadge_showsAnUnknownStateAsNeutral_neverAsActive', () => {
      expect(providerStateBadge('DEGRADED', i18n)).toEqual({
        tone: 'neutral',
        text: 'Estado: DEGRADED',
      });
      expect(providerStateBadge('', i18n)).toEqual({ tone: 'neutral', text: 'Estado: —' });
    });

    it('providerTestBadge_isTheFinishedResultOnly', () => {
      expect(providerTestBadge({ status: 'ok', latencyMs: 90 }, i18n)).toEqual({
        tone: 'success',
        text: 'OK · 90 ms',
      });
      expect(providerTestBadge({ status: 'error', message: 'No responde' }, i18n)).toEqual({
        tone: 'danger',
        text: 'No responde',
      });
      expect(providerTestBadge({ status: 'running' }, i18n)).toBeNull();
      expect(providerTestBadge(null, i18n)).toBeNull();
    });
  });

  it('modelKindLabel_namesChatAndEmbeddings_andKeepsAnUnknownTypeAsItComes', () => {
    const i18n = spanishI18n();

    expect(modelKindLabel('chat', i18n)).toBe('Chat');
    expect(modelKindLabel('embedding', i18n)).toBe('Embeddings');
    expect(modelKindLabel('audio', i18n)).toBe('audio');
    expect(modelKindLabel('', i18n)).toBe('—');
  });

  describe('keyDateText', () => {
    const i18n = spanishI18n();
    const day = (value: string): string => `día(${value})`;

    it('usesTheRotationDateWhenThereIsOne', () => {
      expect(
        keyDateText(
          { createdAt: '2026-08-11T12:00:00Z', rotatedAt: '2026-10-02T09:30:00Z' },
          i18n,
          day,
        ),
      ).toBe('Rotada el día(2026-10-02T09:30:00Z)');
    });

    it('usesTheLoadDateOtherwise', () => {
      expect(keyDateText({ createdAt: '2026-08-11T12:00:00Z', rotatedAt: null }, i18n, day)).toBe(
        'Cargada el día(2026-08-11T12:00:00Z)',
      );
    });

    it('isEmptyWithoutAnyDate', () => {
      expect(keyDateText({ createdAt: '', rotatedAt: null }, i18n, day)).toBe('');
    });
  });
  describe('keyFundsMeter', () => {
    const funds = (patch: Record<string, unknown>) =>
      ({
        fundedUsd: '20.0000',
        consumedUsd: '7.5000',
        remainingUsd: '12.5000',
        since: null,
        lastMovement: { kind: 'SET', amountUsd: '20.0000', by: 'u-1', at: '2026-10-01T10:00:00Z' },
        ...patch,
      }) as never;

    it('isBrandColouredBeforeEightyPercent_amberFromThere_andRedOnceSpent', () => {
      expect(keyFundsMeter(funds({}))).toEqual({ percent: 38, depleted: false, tone: 'primary' });
      expect(keyFundsMeter(funds({ remainingUsd: '4.0000' }))?.tone).toBe('gold');
      expect(keyFundsMeter(funds({ remainingUsd: '0.0000' }))).toEqual({
        percent: 100,
        depleted: true,
        tone: 'danger',
      });
    });

    it('hasNoBarWithoutABalanceOrWithValuesItCannotRead', () => {
      expect(keyFundsMeter(null)).toBeNull();
      expect(keyFundsMeter(funds({ lastMovement: null }))).toBeNull();
      expect(keyFundsMeter(funds({ remainingUsd: null }))).toBeNull();
      expect(keyFundsMeter(funds({ remainingUsd: 'abc' }))).toBeNull();
      expect(keyFundsMeter(funds({ fundedUsd: 'abc' }))).toBeNull();
    });
  });
});
