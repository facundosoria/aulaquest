import { describe, expect, it } from 'vitest';

import en from '../../../../../../assets/i18n/en.json';
import es from '../../../../../../assets/i18n/es.json';
import pt from '../../../../../../assets/i18n/pt.json';

const languages = [
  { language: 'es', dictionary: es, resourceType: 'Tipo de recurso' },
  { language: 'en', dictionary: en, resourceType: 'Resource type' },
  { language: 'pt', dictionary: pt, resourceType: 'Tipo de recurso' },
];

describe('Audit terminology', () => {
  it.each(languages)(
    '$language: namesTheResourceTypeConsistently',
    ({ dictionary, resourceType }) => {
      const audit = dictionary.admin.backoffice.audit;
      expect(audit.table.columns.kind).toBe(resourceType);
      expect(audit.filters.entityType).toBe(resourceType);
      expect(audit.export.columns.entityType).toBe(resourceType);
    },
  );

  it.each(languages)('$language: removesTheUnusedParameterConfirmation', ({ dictionary }) => {
    expect(dictionary.admin.backoffice.home.changes).not.toHaveProperty('parameterConfirmed');
  });
});
