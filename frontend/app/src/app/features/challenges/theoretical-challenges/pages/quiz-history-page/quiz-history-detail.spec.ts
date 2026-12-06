import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';

import { I18nPort } from '../../../../../core/i18n';
import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { ChallengeHistoryEntry } from '../../data-access/content-catalog.models';
import { RestoredEntry, entryDetail, entryTitle, restoredEntry } from './quiz-history-detail';

describe('entryDetail', () => {
  const questions = (count: number): { items: object[] } => ({
    items: Array.from({ length: count }, (_, index) => ({
      itemVersionId: index,
      order: index + 1,
    })),
  });
  const entry = (
    operation: ChallengeHistoryEntry['operation'],
    detail: Record<string, unknown>,
  ): ChallengeHistoryEntry => ({
    id: 1,
    contentId: 'content-2',
    versionNumber: 2,
    operation,
    actorId: 'teacher-1',
    actorRole: 'PROFESSOR',
    restoredFromContentId: null,
    detail,
    occurredAt: '2026-10-30T12:00:00Z',
  });
  const say = (item: ChallengeHistoryEntry, restored?: RestoredEntry): string =>
    entryDetail(item, restored, TestBed.inject(I18nPort));

  it('tells a creation by its questions, in the singular too', () => {
    TestBed.configureTestingModule({ providers: [provideSpanishI18n()] });

    expect(say(entry('CREATE', { before: {}, after: questions(3) }))).toBe(
      'Se creó el cuestionario con 3 preguntas.',
    );
    expect(say(entry('CREATE', { before: {}, after: questions(1) }))).toBe(
      'Se creó el cuestionario con 1 pregunta.',
    );
  });

  it('tells added, removed and moved questions by how many there were and are', () => {
    TestBed.configureTestingModule({ providers: [provideSpanishI18n()] });
    const edit = (before: number, after: number): string =>
      say(entry('EDIT_QUESTIONS', { before: questions(before), after: questions(after) }));

    expect(edit(2, 3)).toBe('Se agregó 1 pregunta; ahora hay 3.');
    expect(edit(1, 4)).toBe('Se agregaron 3 preguntas; ahora hay 4.');
    expect(edit(3, 2)).toBe('Se quitó 1 pregunta; ahora hay 2.');
    expect(edit(3, 1)).toBe('Se quitaron 2 preguntas; ahora hay 1.');
    expect(edit(2, 2)).toBe('Cambió el orden o se reemplazó alguna pregunta; hay 2.');
  });

  it('keeps the old wording for an entry that has no snapshot of how it was', () => {
    TestBed.configureTestingModule({ providers: [provideSpanishI18n()] });

    expect(say(entry('EDIT_QUESTIONS', { after: questions(2) }))).toBe(
      'El cuestionario quedó con 2 preguntas.',
    );
    expect(say(entry('EDIT_QUESTIONS', {}))).toBe('Se modificó el cuestionario.');
  });

  it('names each setting that changed, with how it was and how it is', () => {
    TestBed.configureTestingModule({ providers: [provideSpanishI18n()] });
    const before = {
      navigation: 'FREE',
      shuffleQuestions: false,
      gradeScale: 100,
      quizMode: 'STANDARD',
    };
    const after = {
      navigation: 'FORWARD_ONLY',
      shuffleQuestions: true,
      gradeScale: 10,
      quizMode: 'STANDARD',
    };

    expect(say(entry('EDIT_CONFIG', { before, after }))).toBe(
      'Configuración: Escala de nota: 100 → 10; Navegación: Libre → Secuencial; Orden aleatorio: no → sí.',
    );
  });

  it('adds the settings to the questions when one save changed both', () => {
    TestBed.configureTestingModule({ providers: [provideSpanishI18n()] });
    const detail = {
      before: { ...questions(2), shuffleQuestions: false },
      after: { ...questions(3), shuffleQuestions: true },
    };

    expect(say(entry('EDIT_QUESTIONS', detail))).toBe(
      'Se agregó 1 pregunta; ahora hay 3. Configuración: Orden aleatorio: no → sí.',
    );
  });

  it('names the edited question when the backend says which one', () => {
    TestBed.configureTestingModule({ providers: [provideSpanishI18n()] });
    expect(
      say(
        entry('EDIT_QUESTION_TEXT', {
          editedQuestions: [{ order: 1, statement: 'Hola estoy probando' }],
        }),
      ),
    ).toBe('Se editó la pregunta 1: «Hola estoy probando».');
    expect(
      say(
        entry('EDIT_QUESTION_TEXT', {
          editedQuestions: [
            { order: 1, statement: 'Uno' },
            { order: 3, statement: 'Tres' },
          ],
        }),
      ),
    ).toBe('Se editó el texto de 2 preguntas. Pregunta 1: «Uno»; Pregunta 3: «Tres».');
  });

  it('counts the questions whose text was edited', () => {
    TestBed.configureTestingModule({ providers: [provideSpanishI18n()] });

    expect(say(entry('EDIT_QUESTION_TEXT', { editedItemIds: [5] }))).toBe(
      'Se editó el texto de 1 pregunta.',
    );
    expect(say(entry('EDIT_QUESTION_TEXT', { editedItemIds: [5, 6] }))).toBe(
      'Se editó el texto de 2 preguntas.',
    );
  });

  it('says which entry a restore went back to, by its version and what it was', () => {
    TestBed.configureTestingModule({ providers: [provideSpanishI18n()] });
    const restore = entry('RESTORE', { before: questions(3), after: questions(2) });

    expect(say(restore, { versionNumber: 1, operation: 'EDIT_POINTS' })).toBe(
      'Se restauró la versión 1 (Cambio de puntajes).',
    );
    expect(say(restore)).toBe('Se restauró una versión anterior.');
  });

  it('names each entry by its operation, so repeated version numbers do not clash', () => {
    TestBed.configureTestingModule({ providers: [provideSpanishI18n()] });
    const i18n = TestBed.inject(I18nPort);

    expect(entryTitle(entry('CREATE', {}), i18n)).toBe('Creación · v2');
    expect(entryTitle(entry('EDIT_POINTS', {}), i18n)).toBe('Cambio de puntajes (sobre v2)');
    expect(entryTitle(entry('RESTORE', {}), i18n)).toBe('Restauración · v2');
    expect(entryTitle(entry('EDIT_CONFIG', {}), i18n)).toBe('Cambio de configuración · v2');
  });

  describe('restoredEntry', () => {
    const at = (
      id: number,
      contentId: string,
      operation: ChallengeHistoryEntry['operation'],
      versionNumber: number,
      occurredAt: string,
      restoredFromContentId: string | null = null,
    ): ChallengeHistoryEntry => ({
      ...entry(operation, {}),
      id,
      contentId,
      versionNumber,
      occurredAt,
      restoredFromContentId,
    });

    it('finds the entry whose content the restore copied, not the one with the same number', () => {
      const history = [
        at(1, 'content-a', 'CREATE', 1, '2026-11-01T10:00:00Z'),
        at(2, 'content-b', 'EDIT_POINTS', 1, '2026-11-01T11:00:00Z'),
        at(3, 'content-c', 'RESTORE', 2, '2026-11-01T12:00:00Z', 'content-a'),
      ];

      expect(restoredEntry(history[2], history)).toEqual({
        versionNumber: 1,
        operation: 'CREATE',
      });
    });

    it('names none when several entries of that content tell different stories', () => {
      const history = [
        at(1, 'content-a', 'CREATE', 1, '2026-11-01T10:00:00Z'),
        at(2, 'content-a', 'EDIT_POINTS', 1, '2026-11-01T11:00:00Z'),
        at(3, 'content-d', 'RESTORE', 3, '2026-11-01T12:00:00Z', 'content-a'),
      ];

      expect(restoredEntry(history[2], history)).toBeUndefined();
    });

    it('names the entry when every candidate says the same', () => {
      const history = [
        at(1, 'content-a', 'EDIT_POINTS', 1, '2026-11-01T10:00:00Z'),
        at(2, 'content-a', 'EDIT_POINTS', 1, '2026-11-01T11:00:00Z'),
        at(3, 'content-d', 'RESTORE', 3, '2026-11-01T12:00:00Z', 'content-a'),
      ];

      expect(restoredEntry(history[2], history)).toEqual({
        versionNumber: 1,
        operation: 'EDIT_POINTS',
      });
    });

    it('is undefined when the history does not hold the content it copied', () => {
      const history = [at(3, 'content-d', 'RESTORE', 3, '2026-11-01T12:00:00Z', 'content-a')];

      expect(restoredEntry(history[0], history)).toBeUndefined();
    });
  });
});
