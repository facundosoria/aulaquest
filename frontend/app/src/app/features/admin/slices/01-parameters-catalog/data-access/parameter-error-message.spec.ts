import { describe, expect, it } from 'vitest';
import { spanishI18n } from '../../../../../core/i18n/i18n-testing';
import { parameterErrorMessage } from './parameter-error-message';

describe('parameterErrorMessage', () => {
  const i18n = spanishI18n({
    'admin.errors.duplicate': 'Ya existe un parámetro con esa clave.',
  });

  it('whenStatusMatchesFixedMapping_returnsTranslatedFixedKey', () => {
    // GIVEN
    const error = { status: 409, message: 'Conflict on server' };
    const fixed = { 409: 'admin.errors.duplicate' };

    // WHEN
    const result = parameterErrorMessage(error, i18n, fixed);

    // THEN
    expect(result).toBe('Ya existe un parámetro con esa clave.');
  });

  it('whenStatusNotInFixedMapping_fallsBackToBackofficeErrorText', () => {
    // GIVEN
    const error = {
      status: 400,
      error: {
        code: 'OUT_OF_RANGE',
        detail: { min: 1, max: 10 },
      },
    };
    const fixed = { 409: 'admin.errors.duplicate' };

    // WHEN
    const result = parameterErrorMessage(error, i18n, fixed);

    // THEN
    expect(result).toBe('Hay datos que no son válidos. Revisalos e intentá de nuevo.');
  });

  it('whenErrorHasNoStatus_usesBackofficeErrorTextFallback', () => {
    // GIVEN
    const error = new Error('Unexpected connection abort');

    // WHEN
    const result = parameterErrorMessage(error, i18n);

    // THEN
    expect(typeof result).toBe('string');
    expect(result.length).toBeGreaterThan(0);
  });
});
