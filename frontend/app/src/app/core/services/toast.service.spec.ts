import { signal, WritableSignal } from '@angular/core';
import { TestBed } from '@angular/core/testing';

import { beforeEach, describe, expect, it, vi } from 'vitest';

import { GenericToastData, ToastService as UiToastService } from '@2026-p4-fe/ui';

import { provideSpanishI18n } from '../i18n/i18n-testing';
import { ToastService } from './toast.service';

describe('ToastService', () => {
  let service: ToastService;
  let mockUiToasts: WritableSignal<GenericToastData[]>;
  let uiToastSpy: {
    show: ReturnType<typeof vi.fn>;
    dismiss: ReturnType<typeof vi.fn>;
    clear: ReturnType<typeof vi.fn>;
    toasts: WritableSignal<GenericToastData[]>;
  };

  beforeEach(() => {
    mockUiToasts = signal<GenericToastData[]>([]);
    uiToastSpy = {
      show: vi.fn().mockReturnValue('toast-1'),
      dismiss: vi.fn(),
      clear: vi.fn(),
      toasts: mockUiToasts,
    };

    TestBed.configureTestingModule({
      providers: [
        ToastService,
        { provide: UiToastService, useValue: uiToastSpy },
        provideSpanishI18n(),
      ],
    });

    service = TestBed.inject(ToastService);
  });

  it('delegates info calls with cyan tone and default 6000ms duration', () => {
    const id = service.info('Notice', 'System updated');

    expect(uiToastSpy.show).toHaveBeenCalledWith('Notice. System updated', {
      tone: 'info',
      duration: 6000,
    });
    expect(id).toBe('toast-1');
  });

  it('delegates success calls with green tone and default 6000ms duration', () => {
    service.success('Success', 'Profile saved');

    expect(uiToastSpy.show).toHaveBeenCalledWith('Success. Profile saved', {
      tone: 'success',
      duration: 6000,
    });
  });

  it('delegates warning calls with gold tone and default 6000ms duration', () => {
    service.warning('Warning', 'Low disk space');

    expect(uiToastSpy.show).toHaveBeenCalledWith('Warning. Low disk space', {
      tone: 'warning',
      duration: 6000,
    });
  });

  it('delegates error calls with red tone and 8000ms duration', () => {
    service.error('Error', 'Server unreachable');

    expect(uiToastSpy.show).toHaveBeenCalledWith('Error. Server unreachable', {
      tone: 'danger',
      duration: 8000,
    });
  });

  it('does not double the punctuation of a title that already ends a sentence', () => {
    service.error('No pudimos guardar los cambios.', 'Revisá tu conexión y probá de nuevo.');

    expect(uiToastSpy.show).toHaveBeenCalledWith(
      'No pudimos guardar los cambios. Revisá tu conexión y probá de nuevo.',
      { tone: 'danger', duration: 8000 },
    );
  });

  it('drops a trailing colon instead of reading as a technical prefix', () => {
    service.error('Bad Request:', 'invalid_parameters');

    expect(uiToastSpy.show).toHaveBeenCalledWith('Bad Request. invalid_parameters', {
      tone: 'danger',
      duration: 8000,
    });
  });

  it('formats message as title only when detail is omitted', () => {
    service.success('Done');

    expect(uiToastSpy.show).toHaveBeenCalledWith('Done', {
      tone: 'success',
      duration: 6000,
    });
  });

  it('formats message as detail only when title is empty', () => {
    service.error('', 'Unexpected failure');

    expect(uiToastSpy.show).toHaveBeenCalledWith('Unexpected failure', {
      tone: 'danger',
      duration: 8000,
    });
  });

  it('uses a localized fallback when both title and detail are blank', () => {
    service.error('  ', ' \n ');

    expect(uiToastSpy.show).toHaveBeenCalledWith(
      'Ocurrió un error inesperado. Volvé a intentarlo en unos segundos.',
      {
        tone: 'danger',
        duration: 8000,
      },
    );
  });

  it('delegates dismiss converting numeric id to string', () => {
    service.dismiss(42);

    expect(uiToastSpy.dismiss).toHaveBeenCalledWith('42');
  });

  it('delegates dismiss with string id', () => {
    service.dismiss('toast-99');

    expect(uiToastSpy.dismiss).toHaveBeenCalledWith('toast-99');
  });

  it('delegates clear to uiToast.clear()', () => {
    service.clear();

    expect(uiToastSpy.clear).toHaveBeenCalledTimes(1);
  });

  it('exposes the underlying toasts signal as readonly', () => {
    expect(service.toasts()).toEqual([]);
    mockUiToasts.set([
      {
        id: 'toast-1',
        message: 'Hello',
        tone: 'info',
        duration: 4000,
      },
    ]);
    expect(service.toasts()).toEqual(mockUiToasts());
  });

  it('delegates neutral calls with neutral tone and default 6000ms duration', () => {
    service.neutral('Draft restored');

    expect(uiToastSpy.show).toHaveBeenCalledWith('Draft restored', {
      tone: 'neutral',
      duration: 6000,
    });
  });

  it('omits duration when an action is given so the UI kit keeps the toast open', () => {
    const handler = vi.fn();

    service.show('neutral', 'Rule defaults were restored.', undefined, {
      action: { label: 'Undo', handler },
      dedupeKey: 'challenge-rules-reset',
    });

    expect(uiToastSpy.show).toHaveBeenCalledWith('Rule defaults were restored.', {
      tone: 'neutral',
      action: { label: 'Undo', handler },
      dedupeKey: 'challenge-rules-reset',
    });

    service.error('Could not save.', undefined, { action: { label: 'Retry', handler } });

    expect(uiToastSpy.show).toHaveBeenLastCalledWith('Could not save.', {
      tone: 'danger',
      action: { label: 'Retry', handler },
    });
  });

  it('preserves an explicit duration even when an action is provided', () => {
    const handler = vi.fn();

    service.show('neutral', 'Restored', undefined, {
      duration: 5000,
      action: { label: 'Undo', handler },
    });

    expect(uiToastSpy.show).toHaveBeenCalledWith('Restored', {
      tone: 'neutral',
      duration: 5000,
      action: { label: 'Undo', handler },
    });
  });

  it('deduplicates matching passive toasts without calling uiToast.show again', () => {
    mockUiToasts.set([
      {
        id: 'toast-existing',
        message: 'Saved.',
        tone: 'success',
        duration: 6000,
      },
    ]);

    const id = service.success('  Saved  ');

    expect(id).toBe('toast-existing');
    expect(uiToastSpy.show).not.toHaveBeenCalled();
  });

  it('replaces an active toast matching dedupeKey in place without evicting siblings', () => {
    const firstHandler = vi.fn();
    const secondHandler = vi.fn();
    mockUiToasts.set([
      {
        id: 'toast-1',
        message: 'Saved',
        tone: 'success',
        duration: 6000,
      },
      {
        id: 'toast-2',
        message: 'Rule defaults were restored.',
        tone: 'neutral',
        duration: 0,
        action: { label: 'Undo', handler: firstHandler },
        dedupeKey: 'challenge-rules-reset',
      },
    ]);

    service.show('neutral', 'Rule defaults were restored.', undefined, {
      action: { label: 'Undo', handler: secondHandler },
      dedupeKey: 'challenge-rules-reset',
    });

    expect(uiToastSpy.dismiss).not.toHaveBeenCalled();
    expect(uiToastSpy.show).toHaveBeenCalledWith('Rule defaults were restored.', {
      tone: 'neutral',
      action: { label: 'Undo', handler: secondHandler },
      dedupeKey: 'challenge-rules-reset',
    });
  });

  it('replaces a duplicate message when an action is passed without dedupeKey', () => {
    const oldHandler = vi.fn();
    const newHandler = vi.fn();
    mockUiToasts.set([
      {
        id: 'toast-old',
        message: 'Restored',
        tone: 'neutral',
        duration: 0,
        action: { label: 'Undo', handler: oldHandler },
      },
    ]);

    service.show('neutral', 'Restored', undefined, {
      action: { label: 'Undo', handler: newHandler },
    });

    expect(uiToastSpy.dismiss).toHaveBeenCalledWith('toast-old');
    expect(uiToastSpy.show).toHaveBeenCalledWith('Restored', {
      tone: 'neutral',
      action: { label: 'Undo', handler: newHandler },
    });
  });

  it('enforces the visible limit and drops milder toasts before errors', () => {
    mockUiToasts.set([
      {
        id: 'toast-err',
        message: 'Failed',
        tone: 'danger',
        duration: 8000,
      },
      {
        id: 'toast-info',
        message: 'Heads up',
        tone: 'info',
        duration: 6000,
      },
    ]);

    service.show('neutral', 'Rule defaults were restored.', undefined, {
      action: { label: 'Undo', handler: vi.fn() },
      dedupeKey: 'challenge-rules-reset',
    });

    expect(uiToastSpy.dismiss).toHaveBeenCalledTimes(1);
    expect(uiToastSpy.dismiss).toHaveBeenCalledWith('toast-info');
    expect(uiToastSpy.show).toHaveBeenCalled();
  });
});

describe('ToastService integration with UiToastService', () => {
  let service: ToastService;
  let uiToast: UiToastService;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [ToastService, provideSpanishI18n()],
    });
    service = TestBed.inject(ToastService);
    uiToast = TestBed.inject(UiToastService);
    uiToast.clear();
  });

  it('keeps actionable toasts non-expiring (duration 0) and refreshes dedupeKey handlers in place', () => {
    const firstUndo = vi.fn();
    const secondUndo = vi.fn();

    const firstId = service.show('neutral', 'Rule defaults were restored.', undefined, {
      action: { label: 'Undo', handler: firstUndo },
      dedupeKey: 'challenge-rules-reset',
    });
    const secondId = service.show('neutral', 'Rule defaults were restored.', undefined, {
      action: { label: 'Undo', handler: secondUndo },
      dedupeKey: 'challenge-rules-reset',
    });

    expect(secondId).toBe(firstId);
    expect(uiToast.toasts()).toHaveLength(1);
    expect(uiToast.toasts()[0]).toMatchObject({
      tone: 'neutral',
      duration: 0,
      message: 'Rule defaults were restored.',
      dedupeKey: 'challenge-rules-reset',
    });

    uiToast.toasts()[0].action?.handler();
    expect(firstUndo).not.toHaveBeenCalled();
    expect(secondUndo).toHaveBeenCalledTimes(1);
  });
});
