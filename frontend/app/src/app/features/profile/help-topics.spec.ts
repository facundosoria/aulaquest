import en from '../../../assets/i18n/en.json';
import es from '../../../assets/i18n/es.json';
import { PROFILE_HELP_SOURCES } from './help-sources';
import { PROFILE_HELP_TOPICS } from './help-topics';

/** Reads a dot-separated key out of a nested dictionary; `undefined` when it is not there. */
function lookup(dictionary: unknown, key: string): unknown {
  return key
    .split('.')
    .reduce<unknown>(
      (node, part) =>
        node !== null && typeof node === 'object'
          ? (node as Record<string, unknown>)[part]
          : undefined,
      dictionary,
    );
}

describe('PROFILE_HELP_TOPICS', () => {
  const topics = Object.values(PROFILE_HELP_TOPICS);

  for (const topic of topics) {
    it(`has the texts of "${topic.id}" in Spanish and English`, () => {
      for (const key of [
        topic.titleKey,
        ...topic.stepKeys,
        ...(topic.staffKey ? [topic.staffKey] : []),
      ]) {
        expect(typeof lookup(es, key)).toBe('string');
        expect(typeof lookup(en, key)).toBe('string');
      }
    });

    it(`keeps "${topic.id}" brief and backs it with a source`, () => {
      expect(topic.stepKeys.length).toBeGreaterThanOrEqual(1);
      expect(topic.stepKeys.length).toBeLessThanOrEqual(3);
      const sources = PROFILE_HELP_SOURCES[topic.id as keyof typeof PROFILE_HELP_SOURCES];
      expect(sources.length).toBeGreaterThanOrEqual(1);
    });
  }

  it('has sources for the topics that exist and for no other', () => {
    expect(Object.keys(PROFILE_HELP_SOURCES).sort()).toEqual(
      Object.keys(PROFILE_HELP_TOPICS).sort(),
    );
  });

  it('keeps the security card explanations in their help topics', () => {
    expect(PROFILE_HELP_TOPICS.password.stepKeys).toEqual([
      'profile.help.password.step1',
      'profile.help.password.step2',
      'profile.help.password.step3',
    ]);
    expect(lookup(es, 'profile.help.password.step1')).toBe(
      'Gestioná la contraseña de tu cuenta institucional.',
    );
    expect(lookup(en, 'profile.help.password.step1')).toBe(
      'Manage the password of your institutional account.',
    );

    expect(PROFILE_HELP_TOPICS.google.stepKeys).toEqual([
      'profile.help.google.step1',
      'profile.help.google.step2',
      'profile.help.google.step3',
    ]);
    expect(lookup(es, 'profile.help.google.step1')).toBe(
      'Vinculá tu cuenta de Google para entrar sin contraseña.',
    );
    expect(lookup(en, 'profile.help.google.step1')).toBe(
      'Link your Google account to sign in without a password.',
    );

    expect(PROFILE_HELP_TOPICS.secondaryEmail.stepKeys).toEqual([
      'profile.help.secondaryEmail.step1',
      'profile.help.secondaryEmail.step2',
      'profile.help.secondaryEmail.step3',
    ]);
    expect(lookup(es, 'profile.help.secondaryEmail.step1')).toBe('Agregá un correo de respaldo.');
    expect(lookup(en, 'profile.help.secondaryEmail.step1')).toBe('Add a backup email.');

    expect(PROFILE_HELP_TOPICS.colorblind.stepKeys).toEqual(['profile.help.colorblind.step1']);
    expect(lookup(es, 'profile.help.colorblind.step1')).toBe(
      'Cambia el verde y el rojo de los estados por colores que se distinguen con cualquier tipo de daltonismo.',
    );
    expect(lookup(en, 'profile.help.colorblind.step1')).toBe(
      'Swaps the green and red of states for colors that stay distinct with any type of color blindness.',
    );

    expect(PROFILE_HELP_TOPICS.dyslexia.stepKeys).toEqual(['profile.help.dyslexia.step1']);
    expect(lookup(es, 'profile.help.dyslexia.step1')).toBe(
      'Cambia todos los textos a la fuente OpenDyslexic, pensada para leer con dislexia. Se descarga solo cuando la activás.',
    );
    expect(lookup(en, 'profile.help.dyslexia.step1')).toBe(
      'Switches every text to the OpenDyslexic font, designed for reading with dyslexia. It downloads only when you turn it on.',
    );

    expect(PROFILE_HELP_TOPICS.gitCredentials.stepKeys).toEqual([
      'profile.help.gitCredentials.step1',
      'profile.help.gitCredentials.step2',
    ]);
    expect(lookup(es, 'profile.help.gitCredentials.step1')).toBe(
      'Estas credenciales permiten clonar tus repositorios de desafíos en tu computadora.',
    );
    expect(lookup(en, 'profile.help.gitCredentials.step1')).toBe(
      'These credentials let you clone your challenge repositories on your own computer.',
    );
  });
});
