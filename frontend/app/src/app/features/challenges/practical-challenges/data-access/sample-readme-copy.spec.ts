import { describe, expect, it } from 'vitest';

import en from '../../../../../assets/i18n/en.json';
import es from '../../../../../assets/i18n/es.json';
import pt from '../../../../../assets/i18n/pt.json';

interface SampleCopy {
  readonly bugFixingReadme: string;
  readonly refactoringReadme: string;
  readonly springBugFixingReadme: string;
  readonly springRefactoringReadme: string;
}

const LANGUAGES: readonly { name: string; copy: SampleCopy }[] = [
  { name: 'es', copy: es.practicalAuthoringV2.loadSample },
  { name: 'en', copy: en.practicalAuthoringV2.loadSample },
  { name: 'pt', copy: pt.practicalAuthoringV2.loadSample },
];

const MODULE = 'components/api';
const headings = (text: string): string[] =>
  text.split('\n').filter(line => line.startsWith('## '));
const withoutModuleSection = (text: string): string =>
  text.replace(/\n\n## [^\n]*\n\n[^\n]*components\/api[^\n]*/, '');

describe('the README of the Spring Boot samples', () => {
  for (const { name, copy } of LANGUAGES) {
    describe(name, () => {
      it('tells where the module lives and how to run its tests from there', () => {
        for (const readme of [copy.springBugFixingReadme, copy.springRefactoringReadme]) {
          expect(readme).toContain('`' + MODULE + '`');
          expect(readme).toContain('cd ' + MODULE + '\nmvn test');
          expect(readme).toContain('src/main/java');
          expect(readme).toContain('src/test/java');
        }
      });

      it('is not the README of the plain Java sample, which has no module folder', () => {
        for (const plain of [copy.bugFixingReadme, copy.refactoringReadme]) {
          expect(plain).not.toContain(MODULE);
        }
        expect(copy.springBugFixingReadme).not.toBe(copy.bugFixingReadme);
        expect(copy.springRefactoringReadme).not.toBe(copy.refactoringReadme);
      });

      it('keeps every section and the exercise rules of the plain README, adding only the module one', () => {
        const pairs: readonly [string, string][] = [
          [copy.bugFixingReadme, copy.springBugFixingReadme],
          [copy.refactoringReadme, copy.springRefactoringReadme],
        ];
        for (const [plain, spring] of pairs) {
          expect(headings(spring)).toHaveLength(headings(plain).length + 1);
          for (const heading of headings(plain)) expect(headings(spring)).toContain(heading);
          expect(spring).toContain('mvn test');
          const rules = plain.slice(plain.indexOf('\n\n##'), plain.indexOf('## ', 8));
          expect(spring).toContain(rules.trim().split('\n')[1] ?? '');
        }
      });

      it('names the class of its exercise and the numbers its tests check', () => {
        expect(copy.springBugFixingReadme).toContain('ShippingCalculator.shippingCostCents');
        for (const amount of ['799', '5000', '1500']) {
          expect(copy.springBugFixingReadme).toContain(amount);
        }
        expect(copy.springRefactoringReadme).toContain('TicketPricer.priceCents');
        for (const amount of ['600', '800', '900', '1200']) {
          expect(copy.springRefactoringReadme).toContain(amount);
        }
      });

      it('is text for the student: it ships no solution and no private path other than the folder name', () => {
        for (const readme of [copy.springBugFixingReadme, copy.springRefactoringReadme]) {
          expect(readme).not.toContain('>=');
          expect(readme).not.toContain('tests/reference');
          expect(readme).not.toContain('grading.yml');
          expect(readme).not.toContain('refactoring.yml');
        }
      });

      it('differs from its plain README only by the module section, the title line and the command', () => {
        const pairs: readonly [string, string][] = [
          [copy.bugFixingReadme, copy.springBugFixingReadme],
          [copy.refactoringReadme, copy.springRefactoringReadme],
        ];
        for (const [plain, spring] of pairs) {
          const restored = withoutModuleSection(spring).replace('cd ' + MODULE + '\n', '');
          const normalize = (text: string): string =>
            text
              .split('\n')
              .filter(
                line =>
                  !line.startsWith('Proyecto') &&
                  !line.startsWith('Módulo') &&
                  !line.startsWith('Sample') &&
                  !line.startsWith('Projeto'),
              )
              .join('\n');

          expect(normalize(restored)).toBe(normalize(plain));
        }
      });
    });
  }
});
