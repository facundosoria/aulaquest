import { describe, expect, it } from 'vitest';

import { redactTechnicalIds } from './redact-technical-ids.util';

describe('redactTechnicalIds', () => {
  it('drops a UUID and keeps the words around it', () => {
    expect(redactTechnicalIds('Parameter 3fa85f64-5717-4562-b3fc-2c963f66afa6 not found')).toBe(
      'Parameter not found',
    );
  });

  it('drops a quoted UUID together with its quotes', () => {
    expect(redactTechnicalIds("User '3fa85f64-5717-4562-b3fc-2c963f66afa6' is locked.")).toBe(
      'User is locked.',
    );
  });

  it('drops a traceparent and a long hex id', () => {
    const text =
      'Failed (00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01) id 4bf92f3577b34da6a3ce929d0e0e4736';

    expect(redactTechnicalIds(text)).toBe('Failed id');
  });

  it('leaves a message without ids as it is', () => {
    expect(redactTechnicalIds('El valor debe ser positivo')).toBe('El valor debe ser positivo');
  });

  it('returns the fallback when only an id was there', () => {
    expect(redactTechnicalIds('3fa85f64-5717-4562-b3fc-2c963f66afa6', 'Error')).toBe('Error');
  });
});
