import { describe, expect, it } from 'vitest';

import { GENERIC_MASCOTS } from '@2026-p4-fe/ui';

import { FakeI18nPort } from '../i18n/i18n-testing';
import { mascotLabel } from './mascot-label';
import { MASCOT_OPTIONS } from './mascot.models';

describe('MASCOT_OPTIONS', () => {
  it('lists every mascot the UI kit draws, in its order', () => {
    expect(MASCOT_OPTIONS.map(option => option.kind)).toEqual(
      GENERIC_MASCOTS.map(option => option.kind),
    );
  });

  it('gives each mascot a translation key by its kind and keeps the UI kit name', () => {
    for (const [index, option] of MASCOT_OPTIONS.entries()) {
      expect(option.labelKey).toBe(`mascot.kinds.${option.kind.toLowerCase()}`);
      expect(option.label).toBe(GENERIC_MASCOTS[index].label);
    }
  });
});

describe('mascotLabel', () => {
  const docker = MASCOT_OPTIONS.find(option => option.kind === 'DOCKER')!;

  it('uses the translation when there is one', () => {
    const i18n = new FakeI18nPort({ 'mascot.kinds.docker': 'Docker (en)' });

    expect(mascotLabel(i18n, docker)).toBe('Docker (en)');
  });

  it('falls back to the name the UI kit gives the mascot when there is no translation', () => {
    const i18n = new FakeI18nPort();

    expect(mascotLabel(i18n, docker)).toBe('Docker');
    expect(mascotLabel(i18n, { ...docker, label: 'Ballena' })).toBe('Ballena');
  });
});
