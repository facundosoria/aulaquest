import { provideHttpClient, withInterceptors } from '@angular/common/http';
import {
  HttpTestingController,
  TestRequest,
  provideHttpClientTesting,
} from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { Router } from '@angular/router';
import { expect } from 'vitest';

import { AuthService } from '../../../../../../core/auth/auth.service';
import { HttpGenericService } from '../../../../../../core/http/http-generic.service';
import { I18nPort } from '../../../../../../core/i18n';
import { provideSwitchableI18n } from '../../../../../../core/i18n/i18n-testing';
import { authInterceptor } from '../../../../../../core/interceptors/auth.interceptor';
import { caseConverterInterceptor } from '../../../../../../core/interceptors/case-converter.interceptor';
import { ToastService } from '../../../../../../core/services/toast.service';
import { TokenStoreService } from '../../../../../../core/services/token-store.service';
import { UserLookupService } from '../../../../data-access/user-lookup.service';
import { EvaluatorBaseGuidePageComponent } from './evaluator-base-guide-page.component';

const BASE = '/api/llm/evaluator-base-guide';

const wireVersion = (version: number, overrides: Record<string, unknown> = {}): object => ({
  version,
  text: `Texto de la versión ${version}`,
  source: 'ORGANIZATION',
  reason: `Motivo ${version}`,
  author_id: 'u-secreto-1',
  created_at: '2026-11-19T10:00:00Z',
  reverted_from: null,
  ...overrides,
});

const HISTORY = {
  versions: [
    {
      version: 3,
      source: 'REVERT',
      reason: 'Volvemos',
      author_id: 'u-secreto-1',
      created_at: '2026-11-19T10:00:00Z',
      reverted_from: 1,
      floor_changed: false,
      current: true,
    },
    {
      version: 2,
      source: 'ORGANIZATION',
      reason: 'Más estricta',
      author_id: 'u-secreto-1',
      created_at: '2026-11-18T10:00:00Z',
      reverted_from: null,
      floor_changed: true,
      current: false,
    },
    {
      version: 1,
      source: 'PLATFORM',
      reason: null,
      author_id: null,
      created_at: '2026-11-17T10:00:00Z',
      reverted_from: null,
      floor_changed: false,
      current: false,
    },
  ],
};

const DIFF = {
  from: 2,
  to: 3,
  floor_changed: true,
  lines: [
    { type: 'SAME', text: 'Línea igual' },
    { type: 'REMOVED', text: 'Línea vieja' },
    { type: 'ADDED', text: 'Línea nueva' },
  ],
};

function problemBody(status: number, code?: string, extra: object = {}): object {
  return {
    type: 'about:blank',
    title: 'Detalle técnico en inglés',
    status,
    detail: 'base_version must not be null',
    instance: '/api/llm/evaluator-base-guide',
    request_id: 'r-1',
    ...(code ? { code } : {}),
    ...extra,
  };
}

describe('EvaluatorBaseGuidePageComponent', () => {
  let fixture: ComponentFixture<EvaluatorBaseGuidePageComponent>;
  let http: HttpTestingController;

  const el = (): HTMLElement => fixture.nativeElement as HTMLElement;
  const text = (): string => el().textContent ?? '';

  /** Lets the resources resolve and the effects run; `whenStable` would wait for pending requests. */
  async function settle(): Promise<void> {
    for (let round = 0; round < 4; round++) {
      fixture.detectChanges();
      await new Promise<void>(resolve => setTimeout(resolve, 0));
    }
    fixture.detectChanges();
  }

  function req(url: string, method = 'GET'): TestRequest {
    return http.expectOne(r => r.url === url && r.method === method);
  }

  function buttonByText(label: string): HTMLButtonElement {
    const found = Array.from(el().querySelectorAll('button')).find(button =>
      (button.textContent ?? '').includes(label),
    );
    if (!found) throw new Error(`No button "${label}"`);
    return found;
  }

  function type(label: string, value: string): void {
    const field = Array.from(el().querySelectorAll('generic-textarea')).find(host =>
      (host.textContent ?? '').includes(label),
    );
    const area = field?.querySelector('textarea');
    if (!area) throw new Error(`No textarea "${label}"`);
    area.value = value;
    area.dispatchEvent(new Event('input', { bubbles: true }));
  }

  async function load(options: { historyOk?: boolean } = {}): Promise<void> {
    fixture = TestBed.createComponent(EvaluatorBaseGuidePageComponent);
    fixture.detectChanges();
    req(BASE).flush(wireVersion(3, { source: 'REVERT', reverted_from: 1 }));
    req(`${BASE}/history`).flush(options.historyOk === false ? problemBody(500) : HISTORY, {
      status: options.historyOk === false ? 500 : 200,
      statusText: 'x',
    });
    await settle();
    if (options.historyOk !== false) {
      req(`${BASE}/diff`).flush(DIFF);
      await settle();
    }
  }

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [EvaluatorBaseGuidePageComponent],
      providers: [
        provideHttpClient(withInterceptors([authInterceptor, caseConverterInterceptor])),
        provideHttpClientTesting(),
        HttpGenericService,
        provideSwitchableI18n(),
        { provide: AuthService, useValue: { clearLocalSession: (): undefined => undefined } },
        {
          provide: Router,
          useValue: {
            url: '/admin',
            navigate: (): undefined => undefined,
            navigateByUrl: (): undefined => undefined,
          },
        },
        { provide: TokenStoreService, useValue: { patchClaims: (): undefined => undefined } },
        { provide: ToastService, useValue: { error: (): undefined => undefined } },
      ],
    });
    TestBed.overrideComponent(EvaluatorBaseGuidePageComponent, {
      set: {
        providers: [
          {
            provide: UserLookupService,
            useValue: {
              request: (): undefined => undefined,
              retryFailed: (): undefined => undefined,
              users: (): Map<string, unknown> =>
                new Map([
                  [
                    'u-secreto-1',
                    { id: 'u-secreto-1', firstNames: 'Ana', lastNames: 'Gómez', email: null },
                  ],
                ]),
              unknown: (): Set<string> => new Set<string>(),
              failed: (): Set<string> => new Set<string>(),
            },
          },
        ],
      },
    });
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    http.match(() => true);
  });

  it('showsTheVersionInForceItsAuthorAndTheTextToEdit', async () => {
    await load();
    expect(text()).toContain('Guía base del evaluador');
    expect(text()).toContain('Versión 3');
    expect(text()).toContain('Guardada por Ana Gómez el');
    const area = el().querySelector('textarea')!;
    expect(area.value).toBe('Texto de la versión 3');
    expect(text()).toContain('20000');
  });

  it('showsTheFixedRecalibrationNoticeInEveryLanguage', async () => {
    await load();
    expect(text()).toContain(
      'Al publicar una versión nueva, los cursos que ya tienen calibración van a tener que recalibrar para aplicarla.',
    );
    const i18n = TestBed.inject(I18nPort);
    await i18n.setLang('en');
    await settle();
    expect(text()).toContain('courses that already have a calibration will need to recalibrate');
    await i18n.setLang('pt');
    await settle();
    expect(text()).toContain('os cursos que já têm calibração terão de recalibrar');
  });

  it('listsTheHistoryWithReadableOriginsAndMarksTheVersionInForce', async () => {
    await load();
    const history = el().querySelector('app-base-guide-history')!;
    const items = Array.from(history.querySelectorAll('li.version'));
    expect(items).toHaveLength(3);
    expect(items[0].textContent).toContain('En uso');
    expect(items[0].textContent).toContain('Restaurada de la versión 1');
    expect(items[1].textContent).toContain('Editada por la organización');
    expect(items[1].textContent).toContain('Cambia las reglas que ningún docente puede modificar');
    expect(items[2].textContent).toContain('Versión de plataforma');
    expect(items[2].textContent).toContain('La plataforma');
    expect(items[2].textContent).toContain('Sin motivo registrado');
    expect(items[0].textContent).toContain('Ana Gómez');
    expect(items[1].textContent).not.toContain('Volver a esta versión'.repeat(2));
    // The version in force has no restore button.
    expect(items[0].textContent).not.toContain('Volver a esta versión');
    expect(items[1].textContent).toContain('Volver a esta versión');
  });

  it('neverRendersTechnicalNames', async () => {
    await load();
    for (const forbidden of [
      'PLATFORM',
      'ORGANIZATION',
      'REVERT',
      'LLM_BASE_GUIDE',
      'confirm_floor_change',
      'base_version',
      'floor_changed',
      'u-secreto-1',
      'SAME',
      'ADDED',
      'REMOVED',
    ]) {
      expect(text()).not.toContain(forbidden);
    }
  });

  it('comparesTheVersionInForceWithTheOneBeforeAndMarksEachLineWithTextNotOnlyColor', async () => {
    await load();
    const diffBlock = el().querySelector('app-base-guide-diff')!;
    const lines = Array.from(diffBlock.querySelectorAll('li.line'));
    expect(lines).toHaveLength(3);
    expect(lines[0].textContent).toContain('Línea sin cambios:');
    expect(lines[1].textContent).toContain('Línea quitada:');
    expect(lines[1].querySelector('.mark')?.textContent).toBe('−');
    expect(lines[2].textContent).toContain('Línea agregada:');
    expect(lines[2].querySelector('.mark')?.textContent).toBe('+');
    expect(lines[1].querySelector('.mark')?.getAttribute('aria-hidden')).toBe('true');
    expect(diffBlock.textContent).toContain('1 líneas agregadas y 1 líneas quitadas.');
    expect(diffBlock.textContent).toContain('cambia las reglas que ningún docente puede modificar');
  });

  it('comparesAnotherVersionAgainstItsPrevious_andSaysWhenThereIsNoPrevious', async () => {
    await load();
    buttonByText('Ver diferencias').click();
    // First button belongs to version 3 (already shown); pick version 2 explicitly.
    const buttons = Array.from(el().querySelectorAll('app-base-guide-history button')).filter(
      button => (button.textContent ?? '').includes('Ver diferencias'),
    ) as HTMLButtonElement[];
    buttons[1].click();
    await settle();
    const diffReq = http.expectOne(
      r => r.url === `${BASE}/diff` && r.params.get('from') === '1' && r.params.get('to') === '2',
    );
    diffReq.flush({ ...DIFF, from: 1, to: 2, lines: [{ type: 'ADDED', text: 'x' }] });
    await settle();

    buttons[2].click();
    await settle();
    http.expectNone(r => r.url === `${BASE}/diff`);
    expect(text()).toContain('Esta es la primera versión');
  });

  it('keepsSaveDisabledUntilThereIsAChangeAndAReason', async () => {
    await load();
    const save = buttonByText('Guardar nueva versión');
    expect(save.disabled).toBe(true);
    type('Texto de la guía', 'Texto nuevo');
    await settle();
    expect(buttonByText('Guardar nueva versión').disabled).toBe(true);
    type('Motivo del cambio', 'Porque sí');
    await settle();
    expect(buttonByText('Guardar nueva versión').disabled).toBe(false);
  });

  it('savesANewVersionWithTheLoadedBaseVersionAndTakesItAsTheOneInForce', async () => {
    await load();
    type('Texto de la guía', 'Texto nuevo');
    type('Motivo del cambio', '  Porque sí ');
    await settle();
    buttonByText('Guardar nueva versión').click();
    await settle();
    const save = req(`${BASE}/versions`, 'POST');
    expect(save.request.body).toEqual({
      text: 'Texto nuevo',
      reason: 'Porque sí',
      base_version: 3,
    });
    save.flush(wireVersion(4, { text: 'Texto nuevo' }), { status: 201, statusText: 'Created' });
    await settle();
    req(`${BASE}/history`).flush(HISTORY);
    await settle();
    http.match(r => r.url === `${BASE}/diff`).forEach(r => r.flush(DIFF));
    await settle();
    expect(text()).toContain('Versión 4');
    expect(el().querySelector('textarea')!.value).toBe('Texto nuevo');
    expect(buttonByText('Guardar nueva versión').disabled).toBe(true);
  });

  it('doesNotSendTwiceWhileASaveIsInFlight', async () => {
    await load();
    type('Texto de la guía', 'Texto nuevo');
    type('Motivo del cambio', 'Porque sí');
    await settle();
    const component = fixture.componentInstance;
    component.save();
    component.save();
    await settle();
    expect(http.match(r => r.url === `${BASE}/versions`)).toHaveLength(1);
    expect(buttonByText('Guardando…').disabled).toBe(true);
  });

  it('tellsAValidationFailureInOwnWordsWithoutTheServerTextOrCode', async () => {
    await load();
    type('Texto de la guía', 'Texto nuevo');
    type('Motivo del cambio', 'Porque sí');
    await settle();
    buttonByText('Guardar nueva versión').click();
    await settle();
    req(`${BASE}/versions`, 'POST').flush(
      problemBody(400, 'VALIDATION_FAILED', {
        errors: [{ field: 'reason', code: 'VALIDATION_SIZE', params: {} }],
      }),
      { status: 400, statusText: 'Bad Request' },
    );
    await settle();
    expect(text()).toContain('El motivo no es válido');
    expect(text()).not.toContain('base_version must not be null');
    expect(text()).not.toContain('VALIDATION_FAILED');
    // The failure frees the button: the person can fix it and send again.
    expect(buttonByText('Guardar nueva versión').disabled).toBe(false);
  });

  it('tellsThePermissionAndTheServerFailures', async () => {
    await load();
    type('Texto de la guía', 'Texto nuevo');
    type('Motivo del cambio', 'Porque sí');
    await settle();
    buttonByText('Guardar nueva versión').click();
    await settle();
    req(`${BASE}/versions`, 'POST').flush(problemBody(403), {
      status: 403,
      statusText: 'Forbidden',
    });
    await settle();
    expect(text()).toContain('No tenés permiso');

    buttonByText('Guardar nueva versión').click();
    await settle();
    req(`${BASE}/versions`, 'POST').flush(problemBody(500), { status: 500, statusText: 'Error' });
    await settle();
    expect(text()).toContain('no se guardó nada');
    expect(text()).not.toContain('No tenés permiso');
  });

  it('onAVersionConflictWarnsAndReloadsKeepingTheDraft', async () => {
    await load();
    type('Texto de la guía', 'Mi borrador');
    type('Motivo del cambio', 'Porque sí');
    await settle();
    buttonByText('Guardar nueva versión').click();
    await settle();
    req(`${BASE}/versions`, 'POST').flush(problemBody(409, 'LLM_BASE_GUIDE_VERSION_CONFLICT'), {
      status: 409,
      statusText: 'Conflict',
    });
    await settle();
    expect(text()).toContain('Otra persona guardó antes que vos');
    expect(text()).not.toContain('LLM_BASE_GUIDE_VERSION_CONFLICT');

    buttonByText('Recargar y conservar mi borrador').click();
    await settle();
    req(BASE).flush(wireVersion(4, { text: 'Texto de otra persona' }));
    req(`${BASE}/history`).flush(HISTORY);
    await settle();
    http.match(r => r.url === `${BASE}/diff`).forEach(r => r.flush(DIFF));
    await settle();
    expect(text()).not.toContain('Otra persona guardó antes que vos');
    expect(text()).toContain('Versión 4');
    // The draft survives; the next save is based on the version just loaded.
    expect(el().querySelector('textarea')!.value).toBe('Mi borrador');
    buttonByText('Guardar nueva versión').click();
    await settle();
    expect(req(`${BASE}/versions`, 'POST').request.body).toMatchObject({ base_version: 4 });
  });

  it('asksForAnExplicitConfirmationWhenTheFloorChangesAndResendsConfirmed', async () => {
    await load();
    type('Texto de la guía', 'Toca el piso');
    type('Motivo del cambio', 'Porque sí');
    await settle();
    buttonByText('Guardar nueva versión').click();
    await settle();
    req(`${BASE}/versions`, 'POST').flush(
      problemBody(409, 'LLM_BASE_GUIDE_FLOOR_CONFIRMATION_REQUIRED'),
      { status: 409, statusText: 'Conflict' },
    );
    await settle();
    expect(text()).toContain('Estás cambiando reglas que ningún docente puede pisar');
    expect(text()).not.toContain('LLM_BASE_GUIDE_FLOOR_CONFIRMATION_REQUIRED');
    const confirm = buttonByText('Cambiar las reglas y guardar');
    expect(confirm.disabled).toBe(true);

    const check = el().querySelector<HTMLInputElement>('generic-modal input[type="checkbox"]')!;
    check.click();
    await settle();
    expect(buttonByText('Cambiar las reglas y guardar').disabled).toBe(false);
    buttonByText('Cambiar las reglas y guardar').click();
    await settle();
    expect(req(`${BASE}/versions`, 'POST').request.body).toEqual({
      text: 'Toca el piso',
      reason: 'Porque sí',
      base_version: 3,
      confirm_floor_change: true,
    });
  });

  it('cancellingTheFloorConfirmationSendsNothingAndKeepsTheDraft', async () => {
    await load();
    type('Texto de la guía', 'Toca el piso');
    type('Motivo del cambio', 'Porque sí');
    await settle();
    buttonByText('Guardar nueva versión').click();
    await settle();
    req(`${BASE}/versions`, 'POST').flush(
      problemBody(409, 'LLM_BASE_GUIDE_FLOOR_CONFIRMATION_REQUIRED'),
      { status: 409, statusText: 'Conflict' },
    );
    await settle();
    const dialog = el().querySelector('generic-modal')!;
    Array.from(dialog.querySelectorAll('button'))
      .find(b => b.textContent?.includes('Cancelar'))!
      .click();
    await settle();
    http.expectNone(r => r.url === `${BASE}/versions`);
    expect(el().querySelector('generic-modal')).toBeNull();
    expect(el().querySelector('textarea')!.value).toBe('Toca el piso');
  });

  it('goesBackToAnEarlierVersionWithAMandatoryReason', async () => {
    await load();
    const restore = Array.from(el().querySelectorAll('app-base-guide-history button')).find(b =>
      b.textContent?.includes('Volver a esta versión'),
    ) as HTMLButtonElement;
    restore.click();
    await settle();
    expect(text()).toContain('Volver a la versión 2');
    expect(text()).toContain('Al publicar una versión nueva');
    const confirm = (): HTMLButtonElement =>
      Array.from(el().querySelectorAll('generic-modal button')).find(b =>
        b.textContent?.includes('Volver a esta versión'),
      ) as HTMLButtonElement;
    expect(confirm().disabled).toBe(true);

    const area = el().querySelector<HTMLTextAreaElement>('generic-modal textarea')!;
    area.value = 'Era mejor';
    area.dispatchEvent(new Event('input', { bubbles: true }));
    await settle();
    expect(confirm().disabled).toBe(false);
    confirm().click();
    await settle();
    const revert = req(`${BASE}/revert`, 'POST');
    expect(revert.request.body).toEqual({ version: 2, reason: 'Era mejor', base_version: 3 });
    revert.flush(wireVersion(4, { source: 'REVERT', reverted_from: 2 }), {
      status: 201,
      statusText: 'Created',
    });
    await settle();
    req(`${BASE}/history`).flush(HISTORY);
    await settle();
    http.match(r => r.url === `${BASE}/diff`).forEach(r => r.flush(DIFF));
    await settle();
    expect(el().querySelector('generic-modal')).toBeNull();
    expect(text()).toContain('Versión 4');
  });

  it('asksTheFloorConfirmationAlsoWhenGoingBackAndResendsTheSameRestore', async () => {
    await load();
    const restore = Array.from(el().querySelectorAll('app-base-guide-history button')).find(b =>
      b.textContent?.includes('Volver a esta versión'),
    ) as HTMLButtonElement;
    restore.click();
    await settle();
    const area = el().querySelector<HTMLTextAreaElement>('generic-modal textarea')!;
    area.value = 'Era mejor';
    area.dispatchEvent(new Event('input', { bubbles: true }));
    await settle();
    (
      Array.from(el().querySelectorAll('generic-modal button')).find(b =>
        b.textContent?.includes('Volver a esta versión'),
      ) as HTMLButtonElement
    ).click();
    await settle();
    req(`${BASE}/revert`, 'POST').flush(
      problemBody(409, 'LLM_BASE_GUIDE_FLOOR_CONFIRMATION_REQUIRED'),
      { status: 409, statusText: 'Conflict' },
    );
    await settle();
    expect(text()).toContain('Confirmá el cambio de reglas');
    el().querySelector<HTMLInputElement>('generic-modal input[type="checkbox"]')!.click();
    await settle();
    buttonByText('Cambiar las reglas y guardar').click();
    await settle();
    expect(req(`${BASE}/revert`, 'POST').request.body).toEqual({
      version: 2,
      reason: 'Era mejor',
      base_version: 3,
      confirm_floor_change: true,
    });
  });

  it('showsAnErrorStateWithRetryWhenTheGuideCannotBeRead', async () => {
    fixture = TestBed.createComponent(EvaluatorBaseGuidePageComponent);
    fixture.detectChanges();
    req(BASE).flush(problemBody(500), { status: 500, statusText: 'Error' });
    req(`${BASE}/history`).flush(problemBody(500), { status: 500, statusText: 'Error' });
    await settle();
    expect(text()).toContain('No pudimos mostrar la guía base');
    expect(el().querySelector('textarea')).toBeNull();
    buttonByText('Reintentar').click();
    await settle();
    expect(http.match(r => r.url === BASE && r.method === 'GET')).toHaveLength(1);
  });

  it('doesNotOfferRetryWhenThePermissionIsMissing', async () => {
    fixture = TestBed.createComponent(EvaluatorBaseGuidePageComponent);
    fixture.detectChanges();
    req(BASE).flush(problemBody(403), { status: 403, statusText: 'Forbidden' });
    req(`${BASE}/history`).flush(problemBody(403), { status: 403, statusText: 'Forbidden' });
    await settle();
    expect(text()).toContain('No tenés permiso');
    expect(
      Array.from(el().querySelectorAll('button')).some(b => b.textContent?.includes('Reintentar')),
    ).toBe(false);
  });

  it('showsTheLoadingStateBeforeTheAnswer', () => {
    fixture = TestBed.createComponent(EvaluatorBaseGuidePageComponent);
    fixture.detectChanges();
    expect(el().querySelector('[aria-busy="true"]')).not.toBeNull();
    expect(text()).toContain('Cargando la guía base');
  });

  it('keepsTheEditorWhenOnlyTheHistoryFails', async () => {
    await load({ historyOk: false });
    expect(el().querySelector('textarea')).not.toBeNull();
    expect(text()).toContain('No pudimos cargar el historial');
  });

  it('saysThereAreNoVersionsWhenTheHistoryComesEmpty', async () => {
    fixture = TestBed.createComponent(EvaluatorBaseGuidePageComponent);
    fixture.detectChanges();
    req(BASE).flush(wireVersion(1, { source: 'PLATFORM', author_id: null, reason: null }));
    req(`${BASE}/history`).flush({ versions: [] });
    await settle();
    expect(text()).toContain('Todavía no hay versiones guardadas.');
  });

  it('discardsTheDraftBackToTheTextInForce', async () => {
    await load();
    type('Texto de la guía', 'Algo distinto');
    await settle();
    buttonByText('Descartar mis cambios').click();
    await settle();
    expect(el().querySelector('textarea')!.value).toBe('Texto de la versión 3');
  });

  it('refusesATextOverTheLimit', async () => {
    await load();
    type('Texto de la guía', 'a'.repeat(20001));
    type('Motivo del cambio', 'Porque sí');
    await settle();
    expect(buttonByText('Guardar nueva versión').disabled).toBe(true);
  });

  it('lets the admin leave and reload without asking while there is no unsaved draft', async () => {
    await load();
    expect(fixture.componentInstance.canLeave()).toBe(true);
    const event = new Event('beforeunload', { cancelable: true });
    window.dispatchEvent(event);
    expect(event.defaultPrevented).toBe(false);
  });

  it('asks before leaving with an unsaved draft and warns before the tab unloads', async () => {
    await load();
    type('Texto de la guía', 'Algo distinto');
    await settle();

    const event = new Event('beforeunload', { cancelable: true });
    window.dispatchEvent(event);
    expect(event.defaultPrevented).toBe(true);

    const decision = fixture.componentInstance.canLeave();
    expect(decision).toBeInstanceOf(Promise);
    await settle();
    expect(fixture.componentInstance.confirmLeave()).toBe(true);
    expect(text()).toContain('¿Salir sin guardar la guía base?');
    fixture.componentInstance.resolveLeave(false);
    await expect(decision).resolves.toBe(false);
    expect(fixture.componentInstance.confirmLeave()).toBe(false);

    const second = fixture.componentInstance.canLeave();
    fixture.componentInstance.resolveLeave(true);
    await expect(second).resolves.toBe(true);
  });
});
