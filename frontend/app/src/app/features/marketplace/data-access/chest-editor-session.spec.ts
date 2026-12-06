import { HttpErrorResponse } from '@angular/common/http';
import { Injector, runInInjectionContext } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { Subject, of, throwError } from 'rxjs';
import { describe, expect, it, vi } from 'vitest';

import { provideSpanishI18n, spanishI18n } from '../../../core/i18n/i18n-testing';
import { ToastService } from '../../../core/services/toast.service';
import {
  ChestEditorSession,
  ChestEditorSubmit,
  chestEditorFieldErrors,
} from './chest-editor-session';
import { ChestManageService } from './chest-manage.service';
import { ChestRequest, ChestResponse } from './chest.models';

const chest = (overrides: Partial<ChestResponse> = {}): ChestResponse => ({
  chestId: 7,
  courseId: 'c1',
  name: 'Cofre Dorado',
  coinPrice: 100,
  status: 'DRAFT',
  showProbabilities: true,
  rarityWeights: { common: 60, rare: 25, epic: 12, legendary: 3 },
  prizes: [],
  warnings: [],
  createdAt: '',
  updatedAt: '',
  version: 2,
  ...overrides,
});

const request: ChestRequest = { name: 'Cofre Dorado', coinPrice: 100, prizes: [] };

const submit = (
  action: ChestEditorSubmit['action'],
  dirty = true,
  prizeNames: readonly string[] = [],
): ChestEditorSubmit => ({ action, request, dirty, prizeNames });

const problem = (
  status: number,
  slug: string,
  code: string,
  errors?: unknown[],
): HttpErrorResponse =>
  new HttpErrorResponse({
    status,
    error: {
      type: `https://tpi.utn.frc/errors/${slug}`,
      code,
      detail: 'Texto del backend',
      status,
      errors,
    },
  });

describe('ChestEditorSession', () => {
  let service: {
    create: ReturnType<typeof vi.fn>;
    update: ReturnType<typeof vi.fn>;
    publish: ReturnType<typeof vi.fn>;
    deactivate: ReturnType<typeof vi.fn>;
    fetch: ReturnType<typeof vi.fn>;
  };
  let toast: { show: ReturnType<typeof vi.fn> };
  let done: ReturnType<typeof vi.fn<() => void>>;

  function build(loaded: ChestResponse | null): ChestEditorSession {
    service = {
      create: vi.fn(() => of(chest())),
      update: vi.fn((_c: string, _id: number, body: ChestRequest) =>
        of(chest({ version: (body.version ?? 0) + 1 })),
      ),
      publish: vi.fn(() => of(chest({ status: 'PUBLISHED' }))),
      deactivate: vi.fn(() => of(chest({ status: 'DEACTIVATED' }))),
      fetch: vi.fn(() => of(chest({ version: 9, name: 'Versión de otro' }))),
    };
    toast = { show: vi.fn() };
    done = vi.fn<() => void>();
    TestBed.configureTestingModule({
      providers: [
        provideSpanishI18n(),
        { provide: ChestManageService, useValue: service },
        { provide: ToastService, useValue: toast },
      ],
    });
    return runInInjectionContext(
      TestBed.inject(Injector),
      () => new ChestEditorSession({ courseId: () => 'c1', chest: () => loaded, done }),
    );
  }

  afterEach(() => TestBed.resetTestingModule());

  it('creates a draft, toasts it and leaves', () => {
    const session = build(null);
    session.submit(submit('saveDraft'));

    expect(service.create).toHaveBeenCalledWith('c1', request);
    expect(service.publish).not.toHaveBeenCalled();
    expect(toast.show).toHaveBeenCalledWith('success', 'Guardaste «Cofre Dorado» como borrador.');
    expect(done).toHaveBeenCalledOnce();
    expect(session.busy()).toBeNull();
  });

  it('publishes a new chest in two calls: the draft first', () => {
    const session = build(null);
    session.submit(submit('publish'));

    expect(service.create).toHaveBeenCalledOnce();
    expect(service.publish).toHaveBeenCalledWith('c1', 7);
    expect(toast.show).toHaveBeenCalledWith('success', 'Publicaste «Cofre Dorado».');
    expect(done).toHaveBeenCalledOnce();
  });

  it('keeps the draft when publishing fails, and the retry only publishes', () => {
    const session = build(null);
    service.publish.mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 0 })));

    session.submit(submit('publish'));

    expect(session.chest()?.chestId).toBe(7);
    expect(session.error()).toEqual(
      expect.objectContaining({ action: 'publish', recovery: 'retry', saved: true }),
    );
    expect(done).not.toHaveBeenCalled();

    // The editor now holds the saved draft, so nothing is left to save.
    session.submit(submit('publish', false));

    expect(service.create).toHaveBeenCalledOnce();
    expect(service.update).not.toHaveBeenCalled();
    expect(service.publish).toHaveBeenCalledTimes(2);
    expect(done).toHaveBeenCalledOnce();
  });

  it('ignores a second action while the first runs', () => {
    const session = build(null);
    const pending = new Subject<ChestResponse>();
    service.create.mockReturnValueOnce(pending);

    session.submit(submit('saveDraft'));
    session.submit(submit('saveDraft'));
    session.submit(submit('publish'));

    expect(session.busy()).toBe('saveDraft');
    expect(service.create).toHaveBeenCalledOnce();
    pending.next(chest());
    pending.complete();
    expect(session.busy()).toBeNull();
  });

  it('saves the changes of a loaded chest with its version', () => {
    const session = build(chest({ status: 'PUBLISHED', version: 4 }));
    session.submit(submit('saveChanges'));

    expect(service.update).toHaveBeenCalledWith('c1', 7, { ...request, version: 4 });
    expect(toast.show).toHaveBeenCalledWith('success', 'Guardaste los cambios de «Cofre Dorado».');
  });

  it('publishes a draft without changes in one call', () => {
    const session = build(chest());
    session.submit(submit('publish', false));

    expect(service.update).not.toHaveBeenCalled();
    expect(service.publish).toHaveBeenCalledOnce();
  });

  it('saves pending changes before deactivating or reactivating', () => {
    const session = build(chest({ status: 'PUBLISHED' }));
    session.submit(submit('deactivate'));

    expect(service.update).toHaveBeenCalledOnce();
    expect(service.deactivate).toHaveBeenCalledWith('c1', 7);
    expect(toast.show).toHaveBeenCalledWith(
      'success',
      'Desactivaste «Cofre Dorado»: ya no se puede comprar.',
    );

    TestBed.resetTestingModule();
    const deactivated = build(chest({ status: 'DEACTIVATED' }));
    deactivated.submit(submit('reactivate', false));
    expect(service.update).not.toHaveBeenCalled();
    expect(service.publish).toHaveBeenCalledOnce();
  });

  it('offers to reload after a version conflict and says the changes are gone', () => {
    const session = build(chest());
    service.update.mockReturnValueOnce(
      throwError(() => problem(409, 'chest-version-conflict', 'MARKET_CHEST_VERSION_CONFLICT')),
    );

    session.submit(submit('saveChanges'));

    expect(session.error()).toEqual(
      expect.objectContaining({ action: 'saveChanges', recovery: 'reload', saved: false }),
    );
    expect(session.error()?.message).not.toContain('Texto del backend');

    session.reload();

    expect(service.fetch).toHaveBeenCalledWith('c1', 7);
    expect(session.chest()?.version).toBe(9);
    expect(session.error()).toBeNull();
    expect(session.reloaded()).toBe(true);

    // The notice stays until the next action.
    session.submit(submit('saveChanges'));
    expect(session.reloaded()).toBe(false);
    expect(service.update).toHaveBeenLastCalledWith('c1', 7, { ...request, version: 9 });
  });

  it('keeps offering to reload when the chest cannot be read again', () => {
    const session = build(chest());
    service.fetch.mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 0 })));

    session.reload();

    expect(session.error()).toEqual(
      expect.objectContaining({ action: 'reload', recovery: 'reload' }),
    );
    expect(session.reloaded()).toBe(false);
  });

  it('marks the refused fields with its own text and names the refused prizes', () => {
    const session = build(null);
    service.create.mockReturnValueOnce(
      throwError(() =>
        problem(400, 'validation', 'VALIDATION_ERROR', [
          { field: 'coin_price', message: 'must be greater than 0' },
          { field: 'prizes[1].source_offer_id', message: 'La oferta no existe en este curso.' },
        ]),
      ),
    );

    session.submit(submit('saveDraft', true, ['Escudo', 'Vida extra']));

    expect(session.serverErrors()).toEqual({
      coinPrice: 'La tienda no aceptó este valor. Revisalo y probá de nuevo.',
      prizes: 'La tienda no aceptó este valor. Revisalo y probá de nuevo.',
    });
    expect(session.error()).toEqual(
      expect.objectContaining({ recovery: null, refusedPrizes: ['Vida extra'] }),
    );
    expect(JSON.stringify(session.error())).not.toContain('greater than');
  });
});

describe('chestEditorFieldErrors', () => {
  const i18n = spanishI18n();

  it('names a coins prize the market refused, by its amount', () => {
    const result = chestEditorFieldErrors(
      [{ field: 'prizes[0].reward_kind', message: 'Coins prizes are not available.' }],
      ['1.500 monedas'],
      i18n,
    );
    expect(result.refusedPrizes).toEqual(['1.500 monedas']);
    expect(result.fields['prizes']).not.toContain('Coins');
  });

  it.each([
    ['name', 'name'],
    ['description', 'description'],
    ['coin_price', 'coinPrice'],
    ['coinPrice', 'coinPrice'],
    ['purchase_limit.max_per_student', 'limitMax'],
    ['purchaseLimit.period', 'limitMax'],
    ['rarity_weights.common', 'rarityWeights'],
  ])('reads %s as the editor field %s', (field, key) => {
    expect(Object.keys(chestEditorFieldErrors([{ field, message: 'x' }], [], i18n).fields)).toEqual(
      [key],
    );
  });

  it('leaves out a field the editor does not know', () => {
    expect(chestEditorFieldErrors([{ field: 'version', message: 'x' }], [], i18n).fields).toEqual(
      {},
    );
  });
});
