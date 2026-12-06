import { describe, expect, it } from 'vitest';

import { OWNER_MICROSERVICE_KEYS } from './parameter-definition-creation.models';

describe('OWNER_MICROSERVICE_KEYS', () => {
  it('contains T05_PRACTICES and T09_MARKET aligned with backend database seeds', () => {
    const values = OWNER_MICROSERVICE_KEYS.map(opt => opt.value);
    expect(values).toContain('T05_PRACTICES');
    expect(values).toContain('T09_MARKET');
    expect(values).not.toContain('T05_PRACTICALS');
    expect(values).not.toContain('T09_MARKETPLACE');
  });

  it('declares the canonical set of 9 microservices with intact i18n label keys', () => {
    expect(OWNER_MICROSERVICE_KEYS).toHaveLength(9);
    const expected = [
      { value: 'T01_USERS', labelKey: 'admin.backoffice.parameters.create.services.t01' },
      { value: 'T02_COURSES', labelKey: 'admin.backoffice.parameters.create.services.t02' },
      { value: 'T03_CHALLENGES', labelKey: 'admin.backoffice.parameters.create.services.t03' },
      { value: 'T05_PRACTICES', labelKey: 'admin.backoffice.parameters.create.services.t05' },
      { value: 'T07_LLM', labelKey: 'admin.backoffice.parameters.create.services.t07' },
      { value: 'T08_ACCOUNTING', labelKey: 'admin.backoffice.parameters.create.services.t08' },
      { value: 'T09_MARKET', labelKey: 'admin.backoffice.parameters.create.services.t09' },
      { value: 'T10_ROADMAP', labelKey: 'admin.backoffice.parameters.create.services.t10' },
      { value: 'T12_BACKOFFICE', labelKey: 'admin.backoffice.parameters.create.services.t12' },
    ];
    expect(OWNER_MICROSERVICE_KEYS).toEqual(expected);
  });
});
