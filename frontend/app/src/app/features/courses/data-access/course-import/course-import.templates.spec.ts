import { describe, expect, it } from 'vitest';

import es from '../../../../../assets/course-create/plantilla-curso.es.json';
import en from '../../../../../assets/course-create/plantilla-curso.en.json';
import pt from '../../../../../assets/course-create/plantilla-curso.pt.json';
import promptEs from '../../../../../assets/course-create/prompt-curso.es.md?raw';
import promptEn from '../../../../../assets/course-create/prompt-curso.en.md?raw';
import promptPt from '../../../../../assets/course-create/prompt-curso.pt.md?raw';
import { parseCourseImport } from './course-import.parser';

/** Contract: each shipped template is a valid import, and all three describe the same course. */
describe('course import templates', () => {
  it.each([
    ['es', es],
    ['en', en],
    ['pt', pt],
  ])('the %s template parses without errors or warnings', (_lang, template) => {
    const result = parseCourseImport(JSON.stringify(template));
    expect(result.errors).toEqual([]);
    expect(result.warnings).toEqual([]);
    expect(result.ok).toBe(true);
  });

  it('the three templates have the same canonical document', () => {
    const spanish = parseCourseImport(JSON.stringify(es)).document;
    const english = parseCourseImport(JSON.stringify(en)).document;
    const portuguese = parseCourseImport(JSON.stringify(pt)).document;

    expect(english).not.toBeNull();
    expect(spanish).toEqual(english);
    expect(portuguese).toEqual(english);
  });

  const prompts: Record<string, string> = { es: promptEs, en: promptEn, pt: promptPt };
  const readPrompt = (lang: string): string => prompts[lang];

  /** Catalog values the prompt backticks in capitals (`PRACTICAL`, `JAVA`, ...): language neutral. */
  const catalogValues = (prompt: string): string[] =>
    [...new Set([...prompt.matchAll(/`([A-Z][A-Z_]+)`/g)].map(match => match[1]))].sort();

  it.each(['es', 'en', 'pt'])('the %s prompt points to its own template and the format', lang => {
    const prompt = readPrompt(lang);
    expect(prompt).toContain(`plantilla-curso.${lang}.json`);
    expect(prompt).toContain('tpi.course-create/v1');
  });

  // The values are localized on purpose (PRACTICO / PRACTICAL / PRATICO), like the template keys,
  // so the contract is that every language enumerates the same amount, not the same words.
  it('the three prompts enumerate the same number of catalog values', () => {
    const spanish = catalogValues(readPrompt('es'));
    expect(spanish.length).toBeGreaterThan(0);
    expect(catalogValues(readPrompt('en'))).toHaveLength(spanish.length);
    expect(catalogValues(readPrompt('pt'))).toHaveLength(spanish.length);
  });

  it('does not recommend retired static frontends or hand-authored recovery challenges', () => {
    for (const prompt of Object.values(prompts)) {
      expect(prompt).not.toMatch(/`static`/i);
      expect(prompt).toMatch(/RECOVERY|RECUPERACION/i);
    }
  });
});
