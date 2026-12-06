import en from '../../../assets/i18n/en.json';
import es from '../../../assets/i18n/es.json';
import { ORGANIZATION_HELP_SOURCES } from './help-sources';
import { ORGANIZATION_HELP_TOPICS } from './help-topics';

/** Reads a dot-separated key from a nested dictionary. */
function lookup(dictionary: unknown, key: string): unknown {
  return key
    .split('.')
    .reduce<unknown>(
      (node, part) =>
        typeof node === 'object' && node !== null
          ? (node as Record<string, unknown>)[part]
          : undefined,
      dictionary,
    );
}

describe('ORGANIZATION_HELP_TOPICS', () => {
  const topic = ORGANIZATION_HELP_TOPICS.accessExceptions;

  it('defines the approved access exception concept in Spanish and English', () => {
    expect(lookup(es, topic.titleKey)).toBe('Excepciones de acceso');
    expect(lookup(es, topic.stepKeys[0])).toBe(
      'Reglas para esta cuenta que agregan o bloquean permisos además de los que hereda de su rol y sus packs.',
    );
    expect(lookup(en, topic.titleKey)).toBe('Access exceptions');
    expect(lookup(en, topic.stepKeys[0])).toBe(
      'Rules for this account that add or block permissions beyond those inherited from its role and packs.',
    );
  });

  it('keeps the help brief and backed by its approved source', () => {
    expect(topic.stepKeys.length).toBe(1);
    expect(ORGANIZATION_HELP_SOURCES.accessExceptions).toEqual([
      'TUP workspace: docs/entregables/reports6/A7.md (L61-L63)',
      'defined by the module team, 2026-10-18',
    ]);
  });

  it('provides the effect tooltip in both languages', () => {
    expect(lookup(es, 'organization.permissions.effectTooltip')).toBe(
      'Otorgar habilita este permiso para la cuenta; Denegar lo bloquea aunque venga de un rol o pack; Restablecer elimina la excepción.',
    );
    expect(lookup(en, 'organization.permissions.effectTooltip')).toBe(
      'Grant enables this permission for the account; Deny blocks it even when it comes from a role or pack; Reset removes the exception.',
    );
  });
});
