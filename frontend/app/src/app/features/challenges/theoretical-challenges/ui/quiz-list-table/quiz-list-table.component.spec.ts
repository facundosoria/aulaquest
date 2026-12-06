import { provideSpanishI18n, spanishI18n } from '../../../../../core/i18n/i18n-testing';
import { TestBed } from '@angular/core/testing';

import { describe, expect, it, beforeEach } from 'vitest';

import { ContentSummary } from '../../data-access/content-catalog.models';

import { QuizListTableComponent, toQuizRows } from './quiz-list-table.component';

const i18n = spanishI18n();
const formatter = { dateTime: (value: string): string => `formatted:${value}` };

describe('QuizListTableComponent', () => {
  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideSpanishI18n()] });
  });

  const summary = (overrides: Partial<ContentSummary> = {}): ContentSummary => ({
    contentId: 'content-1',
    totalPoints: 100,
    correction: 'IMMEDIATE',
    itemCount: 4,
    createdAt: '2026-10-04T12:00:00Z',
    ...overrides,
  });

  describe('toQuizRows (HU71)', () => {
    it('shows the total and the scale of a content on 10', () => {
      const [row] = toQuizRows(i18n, [summary({ gradeScale: 10 })], formatter);

      expect(row.totalPoints).toBe('10,00');
      expect(row.gradeScale).toBe('0 a 10');
    });

    it('shows the total and the scale of a content on 100', () => {
      const [row] = toQuizRows(i18n, [summary({ gradeScale: 100 })], formatter);

      expect(row.totalPoints).toBe('100,00');
      expect(row.gradeScale).toBe('0 a 100');
    });

    it('reads a content without a scale as one on 100 (CA3)', () => {
      const [row] = toQuizRows(i18n, [summary()], formatter);

      expect(row.totalPoints).toBe('100,00');
      expect(row.gradeScale).toBe('0 a 100');
    });

    it('keeps the content id and the rest of the columns', () => {
      const [row] = toQuizRows(
        i18n,
        [summary({ correction: 'DEFERRED', itemCount: 7 })],
        formatter,
      );

      expect(row.contentId).toBe('content-1');
      expect(row.correction).toBe('Diferida');
      expect(row.itemCount).toBe(7);
    });
  });

  describe('mode column (H7)', () => {
    it('shows Arcade for an arcade content and Clásico for a classic one', () => {
      const rows = toQuizRows(
        i18n,
        [
          summary({ contentId: 'a', presentationMode: 'ARCADE' }),
          summary({ contentId: 'c', presentationMode: 'CLASSIC' }),
        ],
        formatter,
      );

      expect(rows.map(row => row.mode)).toEqual(['Arcade', 'Clásico']);
    });

    it('reads a content without a mode as classic', () => {
      const [row] = toQuizRows(i18n, [summary()], formatter);

      expect(row.mode).toBe('Clásico');
    });

    it('renders the "Modo" column', () => {
      const fixture = TestBed.createComponent(QuizListTableComponent);
      fixture.componentRef.setInput('items', [summary({ presentationMode: 'ARCADE' })]);
      fixture.detectChanges();

      const shown = (fixture.nativeElement as HTMLElement).textContent?.replace(/s+/g, ' ') ?? '';
      expect(shown).toContain('Modo');
      expect(shown).toContain('Arcade');
    });
  });

  it('renders an "Escala" column with the scale of each content', () => {
    const fixture = TestBed.createComponent(QuizListTableComponent);
    fixture.componentRef.setInput('items', [summary({ gradeScale: 10 })]);
    fixture.detectChanges();

    const shown = (fixture.nativeElement as HTMLElement).textContent?.replace(/\s+/g, ' ') ?? '';
    expect(shown).toContain('Escala');
    expect(shown).toContain('0 a 10');
    expect(shown).toContain('10,00');
  });
});
