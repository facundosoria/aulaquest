import { describe, expect, it } from 'vitest';

import { organizationBrandName } from './organization.models';

describe('organizationBrandName', () => {
  it('prefers the display name and falls back to the name', () => {
    expect(organizationBrandName({ name: 'Ing', displayName: ' Ingeniería ' })).toBe('Ingeniería');
    expect(organizationBrandName({ name: 'Ing', displayName: null })).toBe('Ing');
    expect(organizationBrandName({ name: 'Ing' })).toBe('Ing');
    expect(organizationBrandName({ name: 'Ing', displayName: '  ' })).toBe('Ing');
    expect(organizationBrandName(null)).toBe('');
  });
});
