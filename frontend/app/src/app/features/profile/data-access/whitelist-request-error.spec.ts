import { TestBed } from '@angular/core/testing';

import { I18nPort } from '../../../core/i18n';
import { provideSpanishI18n } from '../../../core/i18n/i18n-testing';
import {
  ApiError,
  ErrorTypeSlug,
  ProblemDetails,
} from '../../../core/models/problem-details.model';
import { whitelistRequestErrorMessage } from './whitelist-request-error';

describe('whitelistRequestErrorMessage', () => {
  let i18n: I18nPort;

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideSpanishI18n()] });
    i18n = TestBed.inject(I18nPort);
  });

  function apiError(slug: ErrorTypeSlug, extra: Partial<ProblemDetails> = {}): ApiError {
    const problem = {
      type: `https://tpi.utn.frc/errors/${slug}`,
      title: slug,
      status: 409,
      ...extra,
    } as ProblemDetails;
    return new ApiError(problem, slug);
  }

  it('says the email is already registered', () => {
    expect(whitelistRequestErrorMessage(apiError('already-registered'), i18n)).toBe(
      'Ese correo ya está registrado.',
    );
  });

  it('names the other role and points to user administration', () => {
    const message = whitelistRequestErrorMessage(
      apiError('already-registered-other-role', { currentRole: 'GESTOR' }),
      i18n,
    );
    expect(message).toContain('Ese correo ya está registrado como Gestor.');
    expect(message).toContain('panel de administración de usuarios');
  });

  it('says there is already a pending request for a duplicate email', () => {
    expect(whitelistRequestErrorMessage(apiError('duplicate-email'), i18n)).toBe(
      'Ya hay una solicitud pendiente para ese correo.',
    );
  });

  it('tells the person it may be a connection or server problem when the failure has no known cause', () => {
    expect(whitelistRequestErrorMessage(new Error('boom'), i18n)).toContain(
      'contactá a un administrador',
    );
  });
});
