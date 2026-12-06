import { TestBed } from '@angular/core/testing';
import { beforeEach, describe, expect, it } from 'vitest';

import { ToastService } from '../../../../core/services/toast.service';
import { SaveFeedbackService } from './save-feedback.service';

describe('SaveFeedbackService', () => {
  let feedback: SaveFeedbackService;
  let toast: ToastService;

  beforeEach(() => {
    TestBed.configureTestingModule({});
    feedback = TestBed.inject(SaveFeedbackService);
    toast = TestBed.inject(ToastService);
    toast.clear();
  });

  const messages = (): string[] => toast.toasts().map(t => t.message);

  it('keeps a single success toast: a quick run of saves does not stack one per click', () => {
    feedback.ok('Orden guardado');
    feedback.ok('Orden guardado');
    feedback.ok('Orden guardado');

    expect(messages()).toEqual(['Orden guardado']);
  });

  it('replaces the previous success message with the latest one', () => {
    feedback.ok('Unidad guardada');
    feedback.ok('Orden guardado');

    expect(messages()).toEqual(['Orden guardado']);
  });

  it('does not close an error with a success: it shows beside it', () => {
    feedback.error('No se pudo mover el nodo');
    feedback.ok('Orden guardado');

    expect(messages()).toEqual(['No se pudo mover el nodo', 'Orden guardado']);
  });

  it('shows a repeated error once while it is on screen, beside the other errors', () => {
    feedback.error('No se pudo quitar el nodo');
    feedback.error('No se pudo quitar el nodo');
    feedback.error('No se pudo quitar el nodo');
    feedback.error('No se pudo mover el nodo');

    expect(messages()).toEqual(['No se pudo quitar el nodo', 'No se pudo mover el nodo']);
  });

  it('keeps at most two toasts: a third message drops the oldest, an error included', () => {
    feedback.error('No se pudo quitar el nodo');
    feedback.error('No se pudo mover el nodo');
    feedback.ok('Orden guardado');

    expect(messages()).toEqual(['No se pudo mover el nodo', 'Orden guardado']);
  });

  it('shows a new success toast after the previous one was closed by hand', () => {
    feedback.ok('Unidad guardada');
    toast.clear();
    feedback.ok('Orden guardado');

    expect(messages()).toEqual(['Orden guardado']);
  });
});
