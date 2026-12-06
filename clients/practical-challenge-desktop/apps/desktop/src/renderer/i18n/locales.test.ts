import { afterEach, describe, expect, it, vi } from 'vitest';
import {
  DEFAULT_LOCALE,
  LOCALES,
  LOCALE_STORAGE_KEY,
  catalogOf,
  decimalMark,
  getLocale,
  isLocale,
  messageIn,
  onLocaleChange,
  readSavedLocale,
  saveLocale,
  setLocale,
  t,
  tn,
  type Locale,
  type MessageKey,
} from '.';

afterEach(() => {
  setLocale(DEFAULT_LOCALE);
});

const placeholdersOf = (text: string): string[] =>
  [...text.matchAll(/\{([a-zA-Z]+)\}/g)].map((m) => m[1] ?? '').sort();

const keys = Object.keys(catalogOf('es')) as MessageKey[];

describe('the catalogs', () => {
  it.each(LOCALES)('%s explains every unsupported Mac challenge', (locale) => {
    for (const part of ['sql', 'dotnet', 'toolchain', 'preview', 'service', 'empty'] as const) {
      const message = messageIn(locale, `prepare.vmUnsupported.${part}`);
      expect(message.length).toBeGreaterThan(50);
      expect(message).toMatch(/Mac/);
      expect(message).toMatch(/Windows/);
      expect(message).toMatch(/Linux/);
    }
  });

  it('offers Spanish, English and Portuguese, in Spanish by default', () => {
    expect(LOCALES).toEqual(['es', 'en', 'pt']);
    expect(DEFAULT_LOCALE).toBe('es');
    expect(getLocale()).toBe('es');
  });

  it.each(LOCALES)('%s has exactly the keys of the Spanish catalog', (locale) => {
    expect(Object.keys(catalogOf(locale)).sort()).toEqual([...keys].sort());
  });

  it.each(LOCALES)('%s has no empty message and only letter placeholders', (locale) => {
    for (const key of keys) {
      const text = messageIn(locale, key);
      expect(text.trim(), key).not.toBe('');
      for (const match of text.matchAll(/\{([^}]*)\}/g)) {
        expect(match[1], key).toMatch(/^[a-zA-Z]+$/);
      }
    }
  });

  it.each(['en', 'pt'] as const)('%s keeps the placeholders of the Spanish message', (locale) => {
    for (const key of keys) {
      expect(placeholdersOf(messageIn(locale, key)), `${locale} ${key}`).toEqual(
        placeholdersOf(messageIn('es', key)),
      );
    }
  });

  it.each(LOCALES)('%s has a one/many pair for every counted message', (locale) => {
    for (const key of keys) {
      if (!key.endsWith('.many')) continue;
      expect(key.replace(/\.many$/, '.one') in catalogOf(locale), key).toBe(true);
    }
  });

  it('English holds no Spanish characters or voseo', () => {
    for (const key of keys) {
      const text = messageIn('en', key);
      expect(text, key).not.toMatch(/[áéíóúñ¿¡]/i);
      expect(text, key).not.toMatch(/\b(podés|tocá|abrí|escribí)\b/i);
    }
  });

  it('Portuguese holds no Spanish voseo or inverted marks', () => {
    for (const key of keys) {
      const text = messageIn('pt', key);
      expect(text, key).not.toMatch(/[ñ¿¡]/);
      expect(text, key).not.toMatch(/\b(podés|tocá|abrí|escribí|elegí)\b/i);
    }
  });

  // Words that are written the same in Spanish and in the other language (names, technical terms,
  // and Portuguese cognates such as "Copiar" or "Continuar"). Anything else equal is untranslated.
  const SAME_IN_ENGLISH = [
    'review.commit',
    'api.endpoints.title',
    'api.language.java',
    'api.language.csharp',
    'api.language.node',
    'api.auth.basic',
    'api.auth.apikey',
    'api.auth.bearer',
    'api.auth.token',
    'api.vars.title',
    'shell.preview.backend',
    'shell.preview.swagger',
    'app.name',
    'check.wsl2',
    'drawer.col.toolchain',
    'drawer.runner.title',
    'pair.field.placeholder',
    'preview.error.detail',
    'preview.error.detail.component',
    'resolve.tile.editor',
    'shell.ide',
    'tutorial.role.toolchain.csharp',
    'tutorial.role.toolchain.java',
    'tutorial.role.toolchain.node',
    'shell.status.error',
  ];
  const SAME_IN_PORTUGUESE = [
    'review.technicalLog',
    'review.viewCode',
    'review.commit',
    'api.target.state.connecting',
    'api.request.to',
    'api.vars.missing',
    'api.endpoints.title',
    'api.language.java',
    'api.language.csharp',
    'api.language.node',
    'api.auth.basic',
    'api.auth.apikey',
    'api.auth.bearer',
    'api.auth.token',
    'api.auth.type',
    'api.auth.value',
    'api.curl.copy',
    'api.curl.copied',
    'api.collections.export',
    'api.collections.exported',
    'api.collections.import',
    'api.collections.imported',
    'api.target.state.ready',
    'shell.preview.backend',
    'shell.preview.swagger',
    'shell.tab.starting',
    'api.request.cancel',
    'api.request.sending',
    'api.response.copied',
    'api.response.copy',
    'api.status.ready',
    'tutorial.cancel',
    'tutorial.downloading.cancelling',
    'action.copy',
    'action.copyDiagnostics',
    'action.copied',
    'app.name',
    'check.wsl2',
    'checks.fail.restShow',
    'checks.ok.continue',
    'consent.codeHint',
    'consent.retry.cancel',
    'drawer.col.command',
    'drawer.col.destination',
    'drawer.col.kind',
    'drawer.col.protocol',
    'drawer.col.status',
    'drawer.col.toolchain',
    'drawer.diagnostics.copy',
    'drawer.diagnostics.title',
    'drawer.runner.title',
    'ide.tile.starting',
    'lang.group',
    'pair.field.placeholder',
    'pair.notice.title',
    'pair.submitting',
    'prepare.detail.bytes',
    'prepare.failed.code',
    'preview.action.open',
    'preview.error.detail',
    'preview.error.detail.component',
    'preview.tile.starting',
    'removal.unit.network.many',
    'resolve.tile.editor',
    'runner.ended.CANCELLED',
    'runner.status.starting',
    'sql.code.copyLabel',
    'sql.code.schema',
    'sql.confirm.cancel',
    'sql.confirm.submit',
    'sql.reset',
    'sql.result.title',
    'sql.result.truncated',
    'sql.submit',
    'sql.tab.schema',
    'sql.tab.statement',
    'shell.ide',
    'shell.status.starting',
    'step.2',
    'step.4',
    'step.5',
    'tutorial.role.toolchain.csharp',
    'tutorial.role.toolchain.java',
    'tutorial.role.toolchain.node',
    'workbench.tutor.send',
    'workbench.tutor.title',
  ];

  it.each([
    ['en', SAME_IN_ENGLISH],
    ['pt', SAME_IN_PORTUGUESE],
  ] as const)(
    '%s leaves untranslated only the words that are the same in Spanish',
    (locale, allowed) => {
      const same = keys.filter((key) => messageIn(locale, key) === messageIn('es', key));
      expect(same.sort()).toEqual([...allowed].sort());
    },
  );
});

describe('t and tn in each language', () => {
  it.each([
    ['es', 'Paso 2 de 5: Vincular'],
    ['en', 'Step 2 of 5: Link'],
    ['pt', 'Passo 2 de 5: Vincular'],
  ] as const)('%s fills placeholders', (locale, expected) => {
    setLocale(locale);
    expect(t('app.stepOf', { n: 2, name: t('step.2') })).toBe(expected);
  });

  it('leaves a missing placeholder visible', () => {
    setLocale('en');
    expect(t('app.stepOf', { n: 2 })).toBe('Step 2 of 5: {name}');
  });

  it.each([
    ['es', '1 verificación correcta', '3 verificaciones correctas'],
    ['en', '1 check passed', '3 checks passed'],
    ['pt', '1 verificação correta', '3 verificações corretas'],
  ] as const)('%s chooses singular or plural', (locale, one, many) => {
    setLocale(locale);
    expect(tn('checks.ok.banner.one', 'checks.ok.banner.many', 1)).toBe(one);
    expect(tn('checks.ok.banner.one', 'checks.ok.banner.many', 3)).toBe(many);
  });

  it('uses the decimal comma in Spanish and Portuguese and the point in English', () => {
    expect(decimalMark()).toBe(',');
    setLocale('pt');
    expect(decimalMark()).toBe(',');
    setLocale('en');
    expect(decimalMark()).toBe('.');
  });
});

describe('changing the language', () => {
  it('tells the listeners once per real change and stops after unsubscribing', () => {
    const seen: Locale[] = [];
    const stop = onLocaleChange((locale) => seen.push(locale));
    setLocale('en');
    setLocale('en');
    setLocale('pt');
    stop();
    setLocale('es');
    expect(seen).toEqual(['en', 'pt']);
  });

  it('recognises only the three languages', () => {
    expect(['es', 'en', 'pt'].every(isLocale)).toBe(true);
    for (const value of ['fr', 'EN', '', null, undefined, 3]) expect(isLocale(value)).toBe(false);
  });
});

describe('the saved choice', () => {
  it('reads what was saved', () => {
    const getItem = vi.fn(() => 'pt');
    expect(readSavedLocale({ getItem })).toBe('pt');
    expect(getItem).toHaveBeenCalledWith(LOCALE_STORAGE_KEY);
  });

  it.each([null, 'fr', '', 'ES'])('ignores %j', (saved) => {
    expect(readSavedLocale({ getItem: () => saved })).toBeUndefined();
  });

  it('survives storage that throws or is missing', () => {
    const broken = {
      getItem: (): string | null => {
        throw new Error('blocked');
      },
      setItem: (): void => {
        throw new Error('blocked');
      },
    };
    expect(readSavedLocale(broken)).toBeUndefined();
    expect(readSavedLocale(undefined)).toBeUndefined();
    expect(saveLocale(broken, 'en')).toBe(false);
    expect(saveLocale(undefined, 'en')).toBe(false);
  });

  it('saves under its own key', () => {
    const setItem = vi.fn();
    expect(saveLocale({ setItem }, 'en')).toBe(true);
    expect(setItem).toHaveBeenCalledWith('tpi.locale', 'en');
  });
});
