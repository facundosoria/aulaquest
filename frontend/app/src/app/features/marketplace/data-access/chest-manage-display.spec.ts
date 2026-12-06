import { HttpErrorResponse } from '@angular/common/http';

import { describe, expect, it } from 'vitest';

import { spanishI18n } from '../../../core/i18n/i18n-testing';
import { ChestStatus } from './chest.models';
import { chestActionsFor, chestCommandFailure, chestEditorFailure } from './chest-manage-display';

const i18n = spanishI18n();

describe('chest manage display', () => {
  describe('chestActionsFor', () => {
    it.each<[ChestStatus, string[]]>([
      ['DRAFT', ['viewDetail', 'publish', 'edit', 'discardDraft']],
      ['PUBLISHED', ['viewDetail', 'edit', 'deactivate']],
      ['DEACTIVATED', ['viewDetail', 'reactivate', 'edit']],
    ])('offers a %s chest %j', (status, actions) => {
      expect(chestActionsFor(status, false)).toEqual(actions);
    });

    it.each<ChestStatus>(['DRAFT', 'PUBLISHED', 'DEACTIVATED'])(
      'only lets a read-only professor view a %s chest',
      status => {
        expect(chestActionsFor(status, true)).toEqual(['viewDetail']);
      },
    );

    it('offers only the detail for a status it does not know', () => {
      expect(chestActionsFor('ARCHIVED' as ChestStatus, false)).toEqual(['viewDetail']);
    });
  });

  describe('chestCommandFailure', () => {
    const problem = (
      status: number,
      slug: string,
      code: string,
      detail = 'Texto del backend',
    ): HttpErrorResponse =>
      new HttpErrorResponse({
        status,
        error: { type: `https://tpi.utn.frc/errors/${slug}`, code, detail, status },
      });

    it('explains why a chest that cannot be drawn is not published', () => {
      const failure = chestCommandFailure(
        i18n,
        'publish',
        problem(400, 'chest-invalid-parameters', 'VALIDATION_ERROR'),
      );
      expect(failure.message).toContain('al menos un premio');
      expect(failure.message).not.toContain('Texto del backend');
      expect(failure.stale).toBe(false);
    });

    it('reads the same 400 on reactivate', () => {
      expect(
        chestCommandFailure(
          i18n,
          'reactivate',
          problem(400, 'chest-invalid-parameters', 'VALIDATION_ERROR'),
        ).message,
      ).toContain('al menos un premio');
    });

    it('does not call a 400 of another command a chest that cannot be drawn', () => {
      const failure = chestCommandFailure(
        i18n,
        'deactivate',
        problem(400, 'chest-invalid-parameters', 'VALIDATION_ERROR'),
      );
      expect(failure.message).toBe(
        'No se pudo desactivar el cofre. Probá de nuevo en unos segundos.',
      );
    });

    it('marks a state conflict as stale with the text of the detail page', () => {
      const failure = chestCommandFailure(
        i18n,
        'publish',
        problem(409, 'chest-state-conflict', 'MARKET_CHEST_STATE_CONFLICT'),
      );
      expect(failure.message).toBe(i18n.t('marketplace.chests.errors.stateConflict'));
      expect(failure.stale).toBe(true);
    });

    it('marks a chest someone else discarded as stale', () => {
      const failure = chestCommandFailure(
        i18n,
        'discardDraft',
        problem(404, 'chest-not-found', 'MARKET_CHEST_NOT_FOUND'),
      );
      expect(failure.message).toBe(i18n.t('marketplace.chests.errors.notFound'));
      expect(failure.stale).toBe(true);
    });

    it('never shows the backend detail of an unknown failure', () => {
      const failure = chestCommandFailure(
        i18n,
        'discardDraft',
        problem(500, 'internal-error', 'INTERNAL_ERROR', 'NullPointerException en ChestService'),
      );
      expect(failure.message).toBe(
        'No se pudo descartar el borrador. Probá de nuevo en unos segundos.',
      );
      expect(failure.stale).toBe(false);
    });

    it('treats a dropped connection as a failure of the command', () => {
      const failure = chestCommandFailure(i18n, 'reactivate', new HttpErrorResponse({ status: 0 }));
      expect(failure.message).toBe(
        'No se pudo reactivar el cofre. Probá de nuevo en unos segundos.',
      );
      expect(failure.stale).toBe(false);
    });
  });
  describe('chestEditorFailure', () => {
    const problem = (status: number, slug: string, code: string): HttpErrorResponse =>
      new HttpErrorResponse({
        status,
        error: {
          type: `https://tpi.utn.frc/errors/${slug}`,
          code,
          detail: 'Texto del backend',
          status,
        },
      });

    it('offers to reload the chest after a version conflict', () => {
      const failure = chestEditorFailure(
        i18n,
        'saveChanges',
        problem(409, 'chest-version-conflict', 'MARKET_CHEST_VERSION_CONFLICT'),
      );
      expect(failure.recovery).toBe('reload');
      expect(failure.message).toContain('Alguien guard');
      expect(failure.message).not.toContain('Texto del backend');
    });

    it('offers to reload the chest after a state conflict, also on a command', () => {
      const failure = chestEditorFailure(
        i18n,
        'deactivate',
        problem(409, 'chest-state-conflict', 'MARKET_CHEST_STATE_CONFLICT'),
      );
      expect(failure.recovery).toBe('reload');
      expect(failure.message).toContain('desactivó o reactivó el cofre');
    });

    it('offers to retry without connection', () => {
      const failure = chestEditorFailure(i18n, 'publish', new HttpErrorResponse({ status: 0 }));
      expect(failure).toEqual({
        message: 'No pudimos conectar con la tienda. Probá de nuevo en unos momentos.',
        recovery: 'retry',
      });
    });

    it('offers to retry after a server failure, with its own text', () => {
      const failure = chestEditorFailure(i18n, 'saveDraft', problem(503, 'internal', 'X'));
      expect(failure.recovery).toBe('retry');
      expect(failure.message).toBe('El borrador no se guardó. Probá de nuevo en unos segundos.');
    });

    it('never shows the backend text of an unknown refusal', () => {
      const failure = chestEditorFailure(i18n, 'saveChanges', problem(400, 'other', 'OTHER'));
      expect(failure.recovery).toBeNull();
      expect(failure.message).toBe('Los cambios no se guardaron. Probá de nuevo en unos segundos.');
    });

    it('reads a chest that cannot be drawn as the list does', () => {
      const failure = chestEditorFailure(
        i18n,
        'publish',
        problem(400, 'chest-invalid-parameters', 'VALIDATION_ERROR'),
      );
      expect(failure.message).toContain('al menos un premio');
      expect(failure.recovery).toBeNull();
    });
  });
});
