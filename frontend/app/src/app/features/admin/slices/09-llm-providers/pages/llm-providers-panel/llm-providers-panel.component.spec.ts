import { HttpErrorResponse } from '@angular/common/http';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { Event as RouterEvent, NavigationStart, Router } from '@angular/router';
import { Observable, of, Subject, throwError } from 'rxjs';
import { afterEach, beforeEach, it, vi } from 'vitest';

import { provideSystemSettingsTesting } from '../../../../../../core/config/system-settings/system-settings.testing';
import { provideEnglishI18n, provideSpanishI18n } from '../../../../../../core/i18n/i18n-testing';
import { ApiError, ProblemDetails } from '../../../../../../core/models/problem-details.model';
import { PermissionsService } from '../../../../../../core/services/permissions.service';
import { ToastService } from '../../../../../../core/services/toast.service';
import {
  ANTHROPIC_CARD,
  GROQ_CARD,
  ONNX_CARD,
  PROTOCOLS,
} from '../../data-access/llm-provider.fixture';
import {
  ConnectionTest,
  GLOBAL_SCOPE,
  MINE_SCOPE,
  LlmScope,
  NewProvider,
  ProviderCard,
  ProviderProtocol,
  SecretStoreStatus,
} from '../../data-access/llm-provider.models';
import { FakeHttpResource, fakeHttpResource } from '../../data-access/fake-resource.testing';
import { LlmProvidersService } from '../../data-access/llm-providers.service';
import { LlmProvidersPanelComponent } from './llm-providers-panel.component';
import { AiConsumptionService } from '../../../17-ai-consumption/data-access/ai-consumption.service';
import { By } from '@angular/platform-browser';
import { KeyFundsDrawerComponent } from '../../../17-ai-consumption/ui/key-funds-drawer/key-funds-drawer.component';

const problem = (status: number, body: Record<string, unknown>): HttpErrorResponse =>
  new HttpErrorResponse({ status, error: body });

const NEW_GROQ: NewProvider = {
  providerKey: 'openai-compatible',
  displayName: 'Groq 2',
  configuration: { baseUrl: 'https://api.groq.com/openai/v1' },
  secrets: { apiKey: 'gsk_secret' },
};

describe('LlmProvidersPanelComponent', () => {
  let fixture: ComponentFixture<LlmProvidersPanelComponent>;
  let panel: LlmProvidersPanelComponent;
  let navigation: Subject<RouterEvent>;
  let cards: FakeHttpResource<readonly ProviderCard[]>;
  let protocols: FakeHttpResource<readonly ProviderProtocol[]>;
  let status: FakeHttpResource<SecretStoreStatus | undefined>;
  let service: Record<string, ReturnType<typeof vi.fn>>;
  let toast: { success: ReturnType<typeof vi.fn>; error: ReturnType<typeof vi.fn> };
  let granted: ReadonlySet<string>;

  function render(
    scope: LlmScope = GLOBAL_SCOPE,
    list: readonly ProviderCard[] = [GROQ_CARD, ANTHROPIC_CARD, ONNX_CARD],
    language: 'en' | 'es' = 'es',
    capabilities: readonly string[] = ['manageAiProviders', 'manageAiFunds'],
  ): HTMLElement {
    granted = new Set(capabilities);
    navigation = new Subject<RouterEvent>();
    cards = fakeHttpResource<readonly ProviderCard[]>(list);
    status = fakeHttpResource<SecretStoreStatus | undefined>({ store: 'VAULT', reachable: true });
    protocols = fakeHttpResource<readonly ProviderProtocol[]>([
      ...PROTOCOLS,
      { key: 'fake', displayName: 'Fake (modo de prueba)', credentialFields: [] },
    ]);
    service = {
      cardsResource: vi.fn(() => cards),
      protocolsResource: vi.fn(() => protocols),
      statusResource: vi.fn(() => status),
      testNew: vi.fn(() => of<ConnectionTest>({ latencyMs: 120, models: [] })),
      create: vi.fn(() => of(GROQ_CARD)),
      testExisting: vi.fn(() => of<ConnectionTest>({ latencyMs: 90, models: [] })),
      // The backend stores what the edit sends and answers with the card as it stays.
      update: vi.fn(
        (_scope: unknown, _id: unknown, changes: Partial<ProviderCard>): Observable<ProviderCard> =>
          of({ ...GROQ_CARD, ...changes }),
      ),
      rotate: vi.fn(() => of(GROQ_CARD)),
      remove: vi.fn(() => of(undefined)),
    };
    toast = { success: vi.fn(), error: vi.fn() };
    TestBed.configureTestingModule({
      imports: [LlmProvidersPanelComponent],
      providers: [
        language === 'en' ? provideEnglishI18n() : provideSpanishI18n(),
        provideSystemSettingsTesting(),
        { provide: Router, useValue: { events: navigation } },
        { provide: LlmProvidersService, useValue: service },
        { provide: ToastService, useValue: toast },
        {
          provide: PermissionsService,
          useValue: { can: (code: string): boolean => granted.has(code) },
        },
        { provide: AiConsumptionService, useValue: { changeKeyFunds: vi.fn() } },
      ],
    });
    fixture = TestBed.createComponent(LlmProvidersPanelComponent);
    panel = fixture.componentInstance;
    fixture.componentRef.setInput('scope', scope);
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  afterEach(() => fixture?.destroy());

  /** Opens the help beside the title and reads every step of it, going through "Siguiente". */
  function helpSteps(host: HTMLElement): string {
    host.querySelector<HTMLButtonElement>('app-help-hint button[aria-haspopup="dialog"]')?.click();
    fixture.detectChanges();
    let text = '';
    for (let step = 0; step < 4; step++) {
      const dialog = document.querySelector('[role="dialog"]');
      text += ` ${dialog?.textContent ?? ''}`;
      const next = Array.from(dialog?.querySelectorAll<HTMLButtonElement>('button') ?? []).find(
        button => button.textContent?.includes('Siguiente'),
      );
      if (!next) {
        break;
      }
      next.click();
      fixture.detectChanges();
    }
    return text;
  }

  it('theHelpBesideTheTitleExplainsWhatAProviderIs', () => {
    const host = render();

    host.querySelector<HTMLButtonElement>('app-help-hint button[aria-haspopup="dialog"]')?.click();
    fixture.detectChanges();

    expect(document.querySelector('[role="dialog"]')?.textContent).toContain(
      'Un proveedor es la empresa que ofrece los modelos de IA',
    );
  });

  it('theTestProtocolIsNotOfferedAsAProvider', () => {
    render();

    expect(panel.addableProtocols().map(protocol => protocol.key)).not.toContain('fake');
    expect(panel.addableProtocols().length).toBe(PROTOCOLS.length);
  });

  it('theGlobalProvidersAreReadOnlyWithoutThePlatformWriteCodes', () => {
    const host = render(GLOBAL_SCOPE, [GROQ_CARD], 'es', []);

    expect(panel.canEdit()).toBe(false);
    expect(panel.canEditFunds()).toBe(false);
    expect(host.textContent).not.toContain('Agregar proveedor');
  });

  it('courseKeysStayEditableWhateverTheGlobalWriteCodes', () => {
    render({ kind: 'course', courseId: 'c-1' }, [GROQ_CARD], 'es', []);

    expect(panel.canEdit()).toBe(true);
    expect(panel.canEditFunds()).toBe(true);
  });

  it('personalKeysDoNotOfferTheLocalEmbeddingsProtocol', () => {
    render(MINE_SCOPE);

    expect(panel.addableProtocols().map(protocol => protocol.key)).not.toContain('onnx-local');
  });

  describe('reordering the providers', () => {
    it('explainsThatTheOrderIsLocalAndVisual', () => {
      render();
      expect(document.body.textContent).toContain(
        'El orden es solo visual y se guarda en este navegador',
      );
    });

    beforeEach(() => localStorage.clear());
    afterEach(() => localStorage.clear());

    const names = (host: HTMLElement): string[] =>
      Array.from(host.querySelectorAll('li[data-item]')).map(li => li.getAttribute('data-item')!);

    it('draggingAProvider_changesTheOrder_andTheNextVisitFindsItThere', () => {
      const host = render();
      const first = names(host);
      expect(first.length).toBe(3);

      panel.drop({ previousIndex: 2, currentIndex: 0 } as never);
      fixture.detectChanges();

      const moved = names(host);
      expect(moved).toEqual([first[2], first[0], first[1]]);

      // A new visit reads the saved order.
      fixture.destroy();
      TestBed.resetTestingModule();
      expect(names(render())).toEqual(moved);
    });

    it('theHandleMovesAProviderOnePlaceWithTheKeyboard_andTheEndsDoNotMove', () => {
      const host = render();
      const first = names(host);

      panel.moveCard(1, -1);
      fixture.detectChanges();
      expect(names(host)).toEqual([first[1], first[0], first[2]]);

      panel.moveCard(0, -1);
      panel.moveCard(2, 1);
      fixture.detectChanges();
      expect(names(host)).toEqual([first[1], first[0], first[2]]);
    });

    it('everyCardHasAHandleWithItsOwnName', () => {
      const host = render();

      const handles = Array.from(host.querySelectorAll('.card-handle'));
      expect(handles.length).toBe(3);
      expect(handles[0].getAttribute('aria-label')).toContain('Mover');
    });
  });

  it('showsOneCardPerProviderAndTheVaultLine', () => {
    const host = render();
    const text = host.textContent ?? '';

    expect(host.querySelectorAll('app-llm-provider-card').length).toBe(3);
    expect(text).toContain('Claves activas');
    expect(text).toContain('Proveedores: 3 · Claves: 2');
    // The platform note now lives in the help beside the title.
    expect(text).not.toContain('Configuración global.');
    expect(host.querySelector('.intro .note')).toBeNull();
    // The title keeps its "i"; how the keys are kept is a lock beside the status, with no text.
    expect(host.querySelectorAll('app-help-hint').length).toBe(1);
    expect(host.querySelector('.secure-trigger')?.textContent?.trim()).toBe('');
    expect(
      host.querySelector('button[aria-label="Tus claves se guardan de forma segura"]'),
    ).not.toBeNull();
    expect(panel.destination(GROQ_CARD, 'detail')).toBe('api.groq.com');
    expect(panel.destination(ANTHROPIC_CARD, 'detail')).toBe('api.anthropic.com');
    expect(panel.destination(ONNX_CARD, 'detail')).toBe('dentro de llm-service');
    expect(panel.destination(GROQ_CARD, 'card')).toBe('api.groq.com');
    expect(panel.present()).toEqual(['onnx-local']);
  });

  it('theToxicityCardNamesOnlyThePlatform_theDetailTheFullHost_andWithoutUrlItIsNotConfigured', () => {
    render();
    const toxicity: ProviderCard = {
      ...GROQ_CARD,
      providerKey: 'onnx-toxicity',
      configuration: { baseUrl: 'https://tpi-llm-toxicity.env.chilecentral.azurecontainerapps.io' },
    };

    expect(panel.destination(toxicity, 'card')).toBe('azurecontainerapps.io');
    expect(panel.destination(toxicity, 'detail')).toBe(
      'tpi-llm-toxicity.env.chilecentral.azurecontainerapps.io',
    );

    const withoutUrl: ProviderCard = { ...toxicity, configuration: {} };
    expect(panel.destination(withoutUrl, 'card')).toBe('sin configurar');
    expect(panel.destination(withoutUrl, 'detail')).toBe('sin configurar');
  });

  it('theCourseVariantExplainsTheBudgetAndItsEmptyState', () => {
    const host = render({ kind: 'course', courseId: 'c-1' }, []);
    const text = host.textContent ?? '';

    expect(text).toContain('Claves del curso');
    // The budget note is the second step of the help beside the title, not a paragraph.
    expect(text).not.toContain('descuenta del presupuesto');
    expect(helpSteps(host)).toContain(
      'El consumo con estas claves también descuenta del presupuesto de IA del curso.',
    );
    expect(text).toContain('Este curso usa las claves de la organización');
  });

  it('myKeysExplainTheyAreUsedOnlyWhereITurnThemOn', () => {
    const host = render(MINE_SCOPE, []);
    const text = host.textContent ?? '';

    expect(text).toContain('Mis claves');
    // The note lives in the help beside the title, not in a paragraph under it.
    expect(text).not.toContain('no cuenta contra el presupuesto');
    expect(helpSteps(host)).toContain('no cuenta contra el presupuesto');
    expect(text).toContain('Todavía no cargaste claves');
    expect(host.querySelector('#providers-title-mine')).not.toBeNull();
  });

  it('withTheVaultDownAddingIsBlocked', () => {
    const host = render();
    status.value.set({ store: 'VAULT', reachable: false });
    fixture.detectChanges();

    expect(host.textContent).toContain('Claves inactivas');
    expect(host.textContent).not.toContain('Claves activas');
    // The lock stays the same grey: only the dot and the text tell the state.
    expect(host.querySelector('.secure-trigger')).not.toBeNull();
    expect(panel.vaultDown()).toBe(true);
  });

  it('protocolLoadFailureShowsSafeRetryAndPreventsAddingWithoutProtocols', () => {
    const host = render();
    protocols.error.set(new Error('SECRET: protocol catalogue internals'));
    fixture.detectChanges();

    expect(host.textContent).toContain('No se pudieron cargar los proveedores disponibles');
    expect(host.textContent).toContain(
      'No pod\u00e9s agregar un proveedor hasta que se recupere la lista. Reintent\u00e1 la consulta.',
    );
    expect(host.textContent).not.toContain('SECRET: protocol catalogue internals');
    expect(host.querySelector<HTMLButtonElement>('.head generic-button button')?.disabled).toBe(
      true,
    );

    const retry = Array.from(
      host.querySelectorAll<HTMLButtonElement>('generic-callout generic-button button'),
    ).find(button => button.textContent?.includes('Reintentar'));
    retry?.click();
    expect(protocols.reload).toHaveBeenCalledTimes(1);
  });

  it('vaultStatusReadFailureShowsSafeRetryAndNeverExposesBackendDetail', () => {
    const host = render();
    status.error.set(new Error('SECRET: vault topology and credentials'));
    fixture.detectChanges();

    expect(host.textContent).toContain('No pudimos verificar las claves protegidas');
    expect(host.textContent).toContain(
      'Pod\u00e9s seguir viendo los proveedores, pero no pudimos confirmar si el servicio de claves est\u00e1 disponible. Reintent\u00e1 la consulta.',
    );
    expect(host.textContent).not.toContain('SECRET: vault topology and credentials');

    const retry = Array.from(
      host.querySelectorAll<HTMLButtonElement>('generic-callout generic-button button'),
    ).find(button => button.textContent?.includes('Reintentar'));
    retry?.click();
    expect(status.reload).toHaveBeenCalledTimes(1);
    expect(host.textContent).not.toContain('Vault conectado');
  });

  it('providersReadFailureShowsItsRetryInsteadOfThrowingFromTheHeader', () => {
    const host = render();
    cards.error.set(new Error('SECRET: provider list internals'));
    fixture.detectChanges();

    expect(panel.total()).toBe(0);
    expect(host.textContent).toContain('No se pudieron cargar los proveedores');
    expect(host.textContent).not.toContain('SECRET: provider list internals');
    expect(host.querySelector('app-llm-provider-card')).toBeNull();

    const retry = Array.from(
      host.querySelectorAll<HTMLButtonElement>('generic-empty-state generic-button button'),
    ).find(button => button.textContent?.includes('Reintentar'));
    retry?.click();
    expect(cards.reload).toHaveBeenCalledTimes(1);
  });

  it('addTestsFirst_andARejectedKeyStoresNothing', () => {
    render();
    service['testNew'].mockReturnValue(
      throwError(() =>
        problem(422, {
          detail: 'El proveedor rechazó la clave.',
          provider_code: 'PROVIDER_AUTHENTICATION_FAILED',
        }),
      ),
    );
    panel.openAdd();

    panel.add(NEW_GROQ);

    expect(service['create']).not.toHaveBeenCalled();
    expect(panel.drawerError()?.title).toBe('La clave no es válida');
    expect(panel.drawerError()?.body).toBe(
      'No se guardó nada. Revisá la clave e intentá de nuevo.',
    );
    expect(panel.drawerError()?.body).not.toContain('El proveedor rechazó la clave.');
    expect(panel.drawerTest()).toEqual({ status: 'error', message: 'Rechazada por el proveedor' });
    expect(panel.overlay()?.kind).toBe('add');
  });

  it('usesTheEnglishStaticRejectionCopyWithoutShowingBackendDetails', () => {
    render(GLOBAL_SCOPE, [GROQ_CARD, ANTHROPIC_CARD, ONNX_CARD], 'en');
    service['testNew'].mockReturnValue(
      throwError(() => problem(422, { detail: 'SECRET: invalid API credential' })),
    );
    panel.openAdd();

    panel.add(NEW_GROQ);

    expect(panel.drawerError()?.body).toBe('Nothing was saved. Check the key and try again.');
    expect(panel.drawerError()?.body).not.toContain('SECRET: invalid API credential');
  });

  it('usesTheSafe422CopyForAnApiErrorWithoutShowingItsRawDetail', () => {
    render();
    const rejectedCredential: ProblemDetails & { error: string } = {
      type: 'https://api.example/errors/provider-rejected',
      title: 'Unprocessable Entity',
      status: 422,
      detail: 'SECRET: provider authentication diagnostics',
      instance: '/llm/admin/providers',
      requestId: 'req-1',
      error: 'provider_unavailable',
    };
    service['create'].mockReturnValue(throwError(() => new ApiError(rejectedCredential, null)));
    panel.openAdd();

    panel.add(NEW_GROQ);

    expect(panel.drawerError()?.title).toBe('La clave no es válida');
    expect(panel.drawerError()?.body).toBe(
      'No se guardó nada. Revisá la clave e intentá de nuevo.',
    );
    expect(panel.drawerError()?.body).not.toContain('SECRET: provider authentication diagnostics');
  });

  it('addSavesAfterTheTest_closesTheDrawerAndReloads', () => {
    render();
    service['testNew'].mockReturnValue(
      of<ConnectionTest>({
        latencyMs: 80,
        models: [{ modelId: 'a', displayName: 'a', kind: 'chat' }],
      }),
    );
    panel.openAdd();

    panel.add(NEW_GROQ);

    expect(service['create']).toHaveBeenCalledWith(GLOBAL_SCOPE, NEW_GROQ);
    expect(panel.overlay()).toBeNull();
    expect(cards.reload).toHaveBeenCalled();
    expect(toast.success).toHaveBeenCalledWith(
      'Groq agregado',
      'Modelos encontrados: 1. Asignalos en Funciones.',
    );
  });

  it('aDuplicatedNameOrUrlMarksTheField', () => {
    render();
    service['create'].mockReturnValue(
      throwError(() => problem(409, { error: 'credential_duplicated', field: 'baseUrl' })),
    );
    panel.openAdd();

    panel.add(NEW_GROQ);

    expect(panel.fieldErrors()).toEqual({ baseUrl: 'Ya hay un proveedor con esa URL.' });
  });

  it('theVaultDownWhileSavingSaysNothingWasStored', () => {
    render();
    service['create'].mockReturnValue(
      throwError(() => problem(503, { error: 'secret_store_unavailable' })),
    );
    panel.openAdd();

    panel.add(NEW_GROQ);

    expect(panel.drawerError()).toEqual({
      title: 'No podemos acceder a las claves protegidas',
      body: 'No se guardó nada. Probá de nuevo en unos minutos.',
    });
    expect(status.reload).toHaveBeenCalled();
  });

  it('aRejectedRotationKeepsTheCurrentKey', () => {
    render();
    service['rotate'].mockReturnValue(throwError(() => problem(422, { detail: 'invalid' })));
    panel.onAction(GROQ_CARD, 'rotate');

    panel.rotate({ apiKey: 'gsk_bad' });

    expect(panel.drawerError()?.title).toBe('El proveedor rechazó la clave nueva');
    expect(panel.drawerError()?.body).toContain('La clave actual sigue activa.');
  });

  it('editAndRotateCloseTheDrawerOnSuccess', () => {
    render();
    panel.onAction(GROQ_CARD, 'edit');
    panel.edit({ displayName: 'Groq', configuration: {} });
    expect(service['update']).toHaveBeenCalledWith(GLOBAL_SCOPE, 'p1', {
      displayName: 'Groq',
      configuration: {},
    });
    expect(panel.overlay()).toBeNull();

    panel.onAction(GROQ_CARD, 'rotate');
    panel.rotate({ apiKey: 'gsk_new' });
    expect(service['rotate']).toHaveBeenCalledWith(GLOBAL_SCOPE, 'p1', { apiKey: 'gsk_new' });
    expect(panel.overlay()).toBeNull();
    expect(toast.success).toHaveBeenCalledWith(
      'Clave de Groq rotada',
      'Las funciones siguen con los mismos modelos.',
    );
  });

  it('removingAProviderInUseShowsWhoUsesIt', () => {
    render();
    service['remove'].mockReturnValue(
      throwError(() =>
        problem(409, { error: 'credential_in_use', usages: ['TUTOR · principal · llama'] }),
      ),
    );
    panel.onAction(ANTHROPIC_CARD, 'remove');

    panel.remove();

    expect(panel.removeUsages()).toEqual(['TUTOR · principal · llama']);
    expect(panel.overlay()?.kind).toBe('remove');
  });

  it('removingAFreeProviderDeletesIt', () => {
    render();
    panel.onAction(ANTHROPIC_CARD, 'remove');

    panel.remove();

    expect(service['remove']).toHaveBeenCalledWith(GLOBAL_SCOPE, 'p2');
    expect(panel.overlay()).toBeNull();
    expect(toast.success).toHaveBeenCalledWith('Anthropic quitado', 'Se borró su clave del vault.');
  });

  it('aProviderAlreadyGoneRefreshesTheList', () => {
    render();
    service['remove'].mockReturnValue(throwError(() => problem(404, { detail: 'No existe.' })));
    panel.onAction(ANTHROPIC_CARD, 'remove');

    panel.remove();

    expect(toast.error).toHaveBeenCalledWith(
      'No se pudo completar la operación',
      'El proveedor ya no está disponible. Actualizá la lista e intentá de nuevo.',
    );
    expect(cards.reload).toHaveBeenCalled();
  });

  it('uses localized safe fallbacks for network, server and unrecognized client failures', () => {
    render();
    const failures = [
      {
        status: 0,
        detail: 'network secret',
        expected:
          'El servicio de proveedores de IA no se encuentra disponible. Por favor, intentá de nuevo en unos minutos.',
      },
      {
        status: 503,
        detail: 'SQL password=secret',
        expected:
          'El servicio de proveedores de IA no se encuentra disponible. Por favor, intentá de nuevo en unos minutos.',
      },
      {
        status: 400,
        detail: 'worker internals',
        expected: 'No pudimos quitar el proveedor. Actualizá la lista y volvé a intentar.',
      },
    ];

    failures.forEach((failure, index) => {
      service['remove'].mockReturnValueOnce(
        throwError(() => problem(failure.status, { detail: failure.detail })),
      );
      panel.onAction(ANTHROPIC_CARD, 'remove');
      panel.remove();

      expect(toast.error.mock.calls[index]).toEqual([
        'No se pudo completar la operación',
        failure.expected,
      ]);
    });
  });

  it('aGenericFailureOfEachActionSaysWhatFailedAndNeverItsDetail', () => {
    render();
    const generic = (): HttpErrorResponse => problem(400, { detail: 'worker internals' });

    service['testNew'].mockReturnValueOnce(throwError(generic));
    panel.openAdd();
    panel.testNew({ providerKey: 'openai-compatible', configuration: {}, secrets: {} });
    expect(panel.drawerError()?.body).toBe(
      'No pudimos probar la conexión con el proveedor. Revisá la URL y la clave, y volvé a intentar.',
    );

    service['create'].mockReturnValueOnce(throwError(generic));
    panel.openAdd();
    panel.add(NEW_GROQ);
    expect(panel.drawerError()?.body).toBe(
      'No pudimos guardar el proveedor. Revisá los datos ingresados y volvé a intentar.',
    );

    service['update'].mockReturnValueOnce(throwError(generic));
    panel.onAction(GROQ_CARD, 'edit');
    panel.edit({ displayName: 'Groq', configuration: {} });
    expect(panel.drawerError()?.body).toBe(
      'No pudimos guardar el proveedor. Revisá los datos ingresados y volvé a intentar.',
    );

    service['rotate'].mockReturnValueOnce(throwError(generic));
    panel.onAction(GROQ_CARD, 'rotate');
    panel.rotate({ apiKey: 'gsk_new' });
    expect(panel.drawerError()?.body).toBe(
      'No pudimos cambiar la clave. La clave actual sigue activa; volvé a intentar en unos minutos.',
    );
    expect(panel.drawerError()?.body).not.toContain('worker internals');
  });

  it('anAgreedErrorTypeShowsItsAgreedTextInsteadOfTheScreenText', () => {
    render();
    const denied: ProblemDetails = {
      type: 'https://tpi.utn.edu.ar/errors/access-denied',
      title: 'Forbidden',
      status: 403,
      detail: 'SECRET: role check failed for user 3fa85f64',
      instance: '/llm/admin/providers/p1',
      requestId: 'req-2',
    };
    service['update'].mockReturnValue(throwError(() => new ApiError(denied, 'access-denied')));
    panel.onAction(GROQ_CARD, 'edit');

    panel.edit({ displayName: 'Groq', configuration: {} });

    expect(panel.drawerError()?.body).toBe('No tenés permisos para realizar esta acción.');
    expect(panel.drawerError()?.body).not.toContain('3fa85f64');
  });

  it('theTitlesInEnglishDoNotCarryHttpCodes', () => {
    render(GLOBAL_SCOPE, [GROQ_CARD, ANTHROPIC_CARD, ONNX_CARD], 'en');
    service['create'].mockReturnValue(
      throwError(() => problem(503, { error: 'secret_store_unavailable' })),
    );
    panel.openAdd();

    panel.add(NEW_GROQ);

    expect(panel.drawerError()?.title).toBe('We cannot reach the protected keys');
  });

  it('aNewUrlIsTestedWithTheStoredKeyRightAfterSaving_andTheNameAloneIsNot', () => {
    render();
    panel.onAction(GROQ_CARD, 'edit');
    panel.edit({
      displayName: 'Groq',
      configuration: { baseUrl: 'https://api.groq.com/openai/v1' },
    });
    expect(service['testExisting']).not.toHaveBeenCalled();

    service['testExisting'].mockReturnValue(throwError(() => problem(502, {})));
    panel.onAction(GROQ_CARD, 'edit');
    panel.edit({ displayName: 'Groq', configuration: { baseUrl: 'https://other.example/v1' } });
    expect(service['testExisting']).toHaveBeenCalledWith(GLOBAL_SCOPE, 'p1', { quiet: true });
    expect(panel.tests()['p1']).toEqual({ status: 'error', message: 'No responde' });
  });

  it('aRenameIsNotTested_whenTheStoredConfigurationHasKeysTheDrawerDoesNotSend', () => {
    const extra: ProviderCard = {
      ...GROQ_CARD,
      configuration: { ...GROQ_CARD.configuration, region: 'us' },
    };
    render(GLOBAL_SCOPE, [extra]);
    // The backend keeps the key the drawer does not show, so nothing the connection uses changed.
    service['update'].mockReturnValueOnce(of({ ...extra, displayName: 'Groq 2' }));
    panel.onAction(extra, 'edit');

    panel.edit({ displayName: 'Groq 2', configuration: GROQ_CARD.configuration });

    expect(service['testExisting']).not.toHaveBeenCalled();
  });

  it('aChangedHeaderIsTestedToo_soTheCardDoesNotKeepTheOldResult', () => {
    render();
    panel.onAction(GROQ_CARD, 'edit');
    panel.edit({
      displayName: 'Groq',
      configuration: { ...GROQ_CARD.configuration, organization: 'org-2' },
    });

    expect(service['testExisting']).toHaveBeenCalledWith(GLOBAL_SCOPE, 'p1', { quiet: true });
    expect(panel.tests()['p1']).toEqual({ status: 'ok', latencyMs: 90 });
  });

  it('aRotatedKeyReplacesTheStaleRejection_withTheResultOfANewQuietTest', () => {
    render();
    service['testExisting'].mockReturnValueOnce(throwError(() => problem(422, {})));
    panel.onAction(GROQ_CARD, 'test');
    expect(panel.tests()['p1']).toEqual({ status: 'error', message: 'Rechazada por el proveedor' });

    panel.onAction(GROQ_CARD, 'rotate');
    panel.rotate({ apiKey: 'gsk_new' });

    expect(service['testExisting']).toHaveBeenCalledTimes(2);
    expect(service['testExisting']).toHaveBeenCalledWith(GLOBAL_SCOPE, 'p1', { quiet: true });
    expect(panel.tests()['p1']).toEqual({ status: 'ok', latencyMs: 90 });
  });

  it('aRotatedKeyThatTheProviderStillRefuses_saysItOnTheCardWithoutAnErrorToast', () => {
    render();
    service['testExisting'].mockReturnValue(throwError(() => problem(422, {})));

    panel.onAction(GROQ_CARD, 'rotate');
    panel.rotate({ apiKey: 'gsk_still_bad' });

    expect(panel.tests()['p1']).toEqual({ status: 'error', message: 'Rechazada por el proveedor' });
    expect(toast.error).not.toHaveBeenCalled();
  });

  it('removingTheLastCardOfAPageGoesBackToThePreviousPage', () => {
    const many = Array.from({ length: 13 }, (_, i) => ({ ...GROQ_CARD, id: `g${i}` }));
    render(GLOBAL_SCOPE, many);
    panel.page.set(1);
    expect(panel.visible().length).toBe(1);

    cards.value.set(many.slice(0, 12));

    expect(panel.page()).toBe(0);
    expect(panel.visible().length).toBe(12);
  });

  it('switchingTheViewKeepsTheFirstVisibleProviderOnScreen', () => {
    const many = Array.from({ length: 20 }, (_, i) => ({ ...GROQ_CARD, id: `g${i}` }));
    render(GLOBAL_SCOPE, many);
    panel.page.set(1);
    expect(panel.visible()[0].id).toBe('g12');

    panel.setMode('list');

    expect(panel.visible()[0].id).toBe('g10');
    expect(panel.visible().map(card => card.id)).toContain('g12');
    panel.setMode('cards');
    expect(panel.visible()[0].id).toBe('g0');
  });

  it.each<[string, 'topUp' | 'correctFunds', 'TOP_UP' | 'SET']>([
    ['add', 'topUp', 'TOP_UP'],
    ['correct', 'correctFunds', 'SET'],
  ])('loadingTheBalance_%s_opensTheFormForThatKeyInThisScope', (_case, action, kind) => {
    render(MINE_SCOPE);
    const drawer = fixture.debugElement.query(By.directive(KeyFundsDrawerComponent))
      .componentInstance as KeyFundsDrawerComponent;
    const open = vi.spyOn(drawer, 'openFor');

    panel.onAction(GROQ_CARD, action);

    expect(open).toHaveBeenCalledWith(
      {
        scope: MINE_SCOPE,
        credentialId: GROQ_CARD.id,
        displayName: GROQ_CARD.displayName,
        funds: null,
      },
      kind,
    );
  });

  it('aLoadedBalance_reloadsTheCardsAndTellsWhoeverShowsTheSameKeys', () => {
    render();
    const changed = vi.fn();
    panel.changed.subscribe(changed);

    panel.onFundsUpdated();

    expect(cards.reload).toHaveBeenCalled();
    expect(changed).toHaveBeenCalled();
  });

  it('testingAProviderShowsTheResultOnItsCard', () => {
    render();
    const pending = new Subject<ConnectionTest>();
    service['testExisting'].mockReturnValue(pending);

    panel.onAction(GROQ_CARD, 'test');
    expect(panel.tests()['p1']).toEqual({ status: 'running' });

    pending.next({ latencyMs: 300, models: [] });
    expect(panel.tests()['p1']).toEqual({ status: 'ok', latencyMs: 300 });

    service['testExisting'].mockReturnValue(throwError(() => problem(502, {})));
    panel.onAction(GROQ_CARD, 'test');
    expect(panel.tests()['p1']).toEqual({ status: 'error', message: 'No responde' });
    expect(service['testExisting']).toHaveBeenCalledWith(GLOBAL_SCOPE, 'p1', {
      quiet: true,
    });
  });

  describe('manual limits of a model', () => {
    const LIMITS = {
      contextWindowTokens: 1_000_000,
      tokenizerId: 'deepseek',
      reason: 'Documentación oficial del modelo',
    };
    const model = GROQ_CARD.models[0];

    function openLimits(clear = false): void {
      render();
      service['setCapabilityLimits'] = vi.fn(() => of({ source: 'MANUAL' }));
      service['clearCapabilityLimits'] = vi.fn(() => of(undefined));
      panel.onAction(GROQ_CARD, 'detail');
      panel.openLimits(model, clear);
      fixture.detectChanges();
    }

    it('aPlatformAdminManagesThem', () => {
      render(GLOBAL_SCOPE);
      expect(panel.canManageLimits()).toBe(true);
    });

    it('withoutTheCapabilityNobodyManagesThem', () => {
      render(GLOBAL_SCOPE, undefined, 'es', []);
      expect(panel.canManageLimits()).toBe(false);
    });

    it('aCourseScopeNeverManagesThem', () => {
      render({ kind: 'course', courseId: 'c1' });
      expect(panel.canManageLimits()).toBe(false);
    });

    it('savingSendsThemToTheDeploymentToastsRefreshesAndReturnsToTheDetail', () => {
      openLimits();

      panel.saveLimits(LIMITS);

      expect(service['setCapabilityLimits']).toHaveBeenCalledWith('p1', 'd1', LIMITS);
      expect(toast.success).toHaveBeenCalled();
      expect(panel.overlay()?.kind).toBe('detail');
      expect(panel.busy()).toBe(false);
    });

    it('aProviderThatAlreadyPublishesThemIsExplainedInsideTheModal', () => {
      openLimits();
      service['setCapabilityLimits'].mockReturnValue(
        throwError(() => problem(409, { code: 'PROVIDER_LIMITS_PUBLISHED', detail: 'x' })),
      );

      panel.saveLimits(LIMITS);

      expect(panel.limitsError()).toBe(
        'El proveedor ya publica este dato; no hace falta cargarlo.',
      );
      expect(panel.overlay()?.kind).toBe('limits');
      expect(panel.busy()).toBe(false);
    });

    it('aServerFailureKeepsTheFormOpenWithAGenericError', () => {
      openLimits();
      service['setCapabilityLimits'].mockReturnValue(throwError(() => problem(500, {})));

      panel.saveLimits(LIMITS);

      expect(panel.limitsError()).toContain('No pudimos guardar');
      expect(panel.overlay()?.kind).toBe('limits');
    });

    it('removingConfirmsThenClearsAndReturnsToTheDetail', () => {
      openLimits(true);

      panel.clearLimits();

      expect(service['clearCapabilityLimits']).toHaveBeenCalledWith('p1', 'd1');
      expect(toast.success).toHaveBeenCalled();
      expect(panel.overlay()?.kind).toBe('detail');
    });

    it('aFailedRemovalShowsTheErrorAndCancelGoesBackToTheDetail', () => {
      openLimits(true);
      service['clearCapabilityLimits'].mockReturnValue(throwError(() => problem(404, {})));

      panel.clearLimits();
      expect(panel.limitsError()).toContain('ya no existe');

      panel.closeLimits();
      expect(panel.overlay()?.kind).toBe('detail');
      expect(panel.limitsError()).toBeNull();
    });
  });

  describe('provider detail', () => {
    const drawer = (host: HTMLElement): HTMLElement | null =>
      host.querySelector('app-llm-provider-detail-drawer');
    const cardNamed = (host: HTMLElement, name: string): HTMLElement =>
      Array.from(host.querySelectorAll<HTMLElement>('app-llm-provider-card')).find(
        card => card.querySelector('h3')?.textContent?.trim() === name,
      )!;
    const nameButton = (host: HTMLElement, name: string): HTMLButtonElement =>
      cardNamed(host, name).querySelector<HTMLButtonElement>('h3 button')!;

    it('seeDetailInTheMenuOpensTheReadOnlyDrawerOfThatProvider', () => {
      const host = render();

      panel.onAction(GROQ_CARD, 'detail');
      fixture.detectChanges();

      expect(drawer(host)?.textContent).toContain('Groq');
      expect(drawer(host)?.textContent).toContain('gsk_••••a91F');
      expect(host.querySelector('app-llm-provider-drawer')).toBeNull();
    });

    it('theProviderNameOpensItsDetail_andMarksItExpanded', () => {
      const host = render();

      nameButton(host, 'Anthropic').click();
      fixture.detectChanges();

      expect(drawer(host)?.textContent).toContain('Anthropic');
      expect(nameButton(host, 'Anthropic').getAttribute('aria-expanded')).toBe('true');
      expect(nameButton(host, 'Groq').getAttribute('aria-expanded')).toBe('false');
    });

    it('closingTheDetailGivesFocusBackToTheProviderName', async () => {
      const host = render();
      nameButton(host, 'Anthropic').click();
      fixture.detectChanges();

      panel.closeOverlay();
      fixture.detectChanges();
      await fixture.whenStable();

      expect(drawer(host)).toBeNull();
      expect(document.activeElement).toBe(nameButton(host, 'Anthropic'));
    });

    it('closingTheDetailOpenedFromTheMenuAlsoGivesFocusToTheProviderName', async () => {
      const host = render();
      panel.onAction(GROQ_CARD, 'detail');
      fixture.detectChanges();

      panel.closeOverlay();
      fixture.detectChanges();
      await fixture.whenStable();

      expect(document.activeElement).toBe(nameButton(host, 'Groq'));
    });

    it('showsTheLastTestOfThatProvider', () => {
      const host = render();
      service['testExisting'].mockReturnValue(of<ConnectionTest>({ latencyMs: 250, models: [] }));
      panel.onAction(GROQ_CARD, 'test');

      panel.onAction(GROQ_CARD, 'detail');
      fixture.detectChanges();

      expect(drawer(host)?.textContent).toContain('OK · 250 ms');
    });

    it('followsTheListWhenItReloads_insteadOfShowingAnOldCopy', () => {
      const host = render();
      panel.onAction(GROQ_CARD, 'detail');
      fixture.detectChanges();

      cards.value.set([{ ...GROQ_CARD, mask: 'gsk_••••NEW1' }, ANTHROPIC_CARD, ONNX_CARD]);
      fixture.detectChanges();

      expect(drawer(host)?.textContent).toContain('gsk_••••NEW1');
      expect(drawer(host)?.textContent).not.toContain('gsk_••••a91F');
    });

    it('closesWhenTheProviderIsGoneAfterAReload', () => {
      const host = render();
      panel.onAction(GROQ_CARD, 'detail');
      fixture.detectChanges();

      cards.value.set([ANTHROPIC_CARD, ONNX_CARD]);
      fixture.detectChanges();

      expect(drawer(host)).toBeNull();
      expect(panel.overlay()).toBeNull();
    });

    it('staysOpenWhileTheListIsStillLoading', () => {
      const host = render();
      panel.onAction(GROQ_CARD, 'detail');
      fixture.detectChanges();

      cards.isLoading.set(true);
      cards.value.set([]);
      fixture.detectChanges();
      expect(panel.overlay()).not.toBeNull();

      cards.value.set([GROQ_CARD]);
      cards.isLoading.set(false);
      fixture.detectChanges();
      expect(drawer(host)?.textContent).toContain('Groq');
    });
  });

  it('goToModelsClosesTheConfirmation', () => {
    render();
    const go = vi.fn();
    panel.goToModels.subscribe(go);
    panel.onAction(GROQ_CARD, 'remove');

    panel.onGoToModels();

    expect(go).toHaveBeenCalled();
    expect(panel.overlay()).toBeNull();
  });

  it('switchesToTheListView_evenWithoutStorage', () => {
    const host = render();

    panel.setMode('list');
    fixture.detectChanges();

    expect(panel.mode()).toBe('list');
    expect(host.querySelector('ul.list.cards')).toBeNull();
    expect(host.querySelectorAll('app-llm-provider-card').length).toBe(3);
  });

  // jsdom does not lay anything out, so these check the declarations that guarantee the layout in
  // a real browser. Both regressions came from them: cards of different heights (the cell did not
  // stretch the card) and a pager drawn as a vertical column (a flex wrapper collapses the kit's
  // `container-type: inline-size` host to zero width).
  describe('layout', () => {
    const providers = (count: number): ProviderCard[] =>
      Array.from({ length: count }, (_, index) => ({
        ...ANTHROPIC_CARD,
        id: `provider-${index}`,
        displayName: `Provider ${index}`,
      }));

    it('makesEveryCardTheSameSizeAndLetsItFillItsGridCell', () => {
      const host = render();
      panel.setMode('cards');
      fixture.detectChanges();
      const grid = host.querySelector<HTMLElement>('ul.list.cards')!;
      const cells = Array.from(grid.querySelectorAll<HTMLElement>(':scope > li'));

      expect(getComputedStyle(grid).gridAutoRows).toBe('1fr');
      expect(cells.length).toBe(3);
      for (const cell of cells) {
        expect(getComputedStyle(cell).display).toBe('grid');
      }
    });

    it('laysThePagerOutAsAFullWidthBlockSoItsControlsStayHorizontal', () => {
      const host = render(GLOBAL_SCOPE, providers(13));
      panel.setMode('cards');
      fixture.detectChanges();
      const wrapper = host.querySelector<HTMLElement>('.pagination');

      expect(wrapper).not.toBeNull();
      expect(getComputedStyle(wrapper!).display).toBe('block');
    });
  });
  it.each(['detail', 'edit', 'rotate', 'remove'] as const)(
    'navigationClosesTheProviderOverlay: %s',
    action => {
      // The removal is a confirmation, so it is an alertdialog; the others are dialogs.
      const overlay = '[role="dialog"], [role="alertdialog"]';
      const host = render();
      panel.onAction(GROQ_CARD, action);
      fixture.detectChanges();
      expect(host.querySelector(overlay)).not.toBeNull();
      navigation.next(new NavigationStart(2, '/admin/llm/models'));
      fixture.detectChanges();
      expect(panel.overlay()).toBeNull();
      expect(host.querySelector(overlay)).toBeNull();
    },
  );

  it('navigationClosesTheAddDrawerAndClearsTransientValidation', () => {
    render();
    panel.openAdd();
    panel.fieldErrors.set({ displayName: 'invalid' });
    panel.drawerTest.set({ status: 'error', message: 'failed' });
    navigation.next(new NavigationStart(2, '/admin/llm/calibration'));
    fixture.detectChanges();
    expect(panel.overlay()).toBeNull();
    expect(panel.fieldErrors()).toEqual({});
    expect(panel.drawerTest()).toBeNull();
  });

  it('navigationClosesTheKeyFundsDrawerAndReleasesItsOverlay', () => {
    const host = render();
    panel.onAction(GROQ_CARD, 'topUp');
    fixture.detectChanges();
    const drawer = fixture.debugElement.query(By.directive(KeyFundsDrawerComponent))
      .componentInstance as KeyFundsDrawerComponent;
    expect(drawer.open()).toBe(true);
    expect(host.querySelector('[role="dialog"]')).not.toBeNull();
    navigation.next(new NavigationStart(2, '/admin/llm/models'));
    fixture.detectChanges();
    expect(drawer.open()).toBe(false);
    expect(host.querySelector('[role="dialog"]')).toBeNull();
  });

  it('changingCourseClearsThePreviousCoursesOverlayAndTestState', () => {
    render({ kind: 'course', courseId: 'a' });
    panel.onAction(GROQ_CARD, 'detail');
    panel.tests.set({ p1: { status: 'ok', latencyMs: 10 } });
    fixture.componentRef.setInput('scope', { kind: 'course', courseId: 'b' });
    fixture.detectChanges();
    expect(panel.overlay()).toBeNull();
    expect(panel.tests()).toEqual({});
  });

  it('switchingCardsAndRowsClosesStaleOverlaysWithoutChangingNavigation', () => {
    const host = render();
    panel.onAction(GROQ_CARD, 'detail');
    fixture.detectChanges();
    panel.setMode('list');
    fixture.detectChanges();
    expect(panel.mode()).toBe('list');
    expect(panel.overlay()).toBeNull();
    expect(host.querySelector('[role="dialog"]')).toBeNull();
    panel.setMode('cards');
    fixture.detectChanges();
    expect(panel.mode()).toBe('cards');
    expect(panel.overlay()).toBeNull();
  });

  it('navigationSubscriptionsAreDisposedWithThePanel', () => {
    render();
    fixture.destroy();
    expect(() => navigation.next(new NavigationStart(2, '/admin/llm/models'))).not.toThrow();
    expect(navigation.observed).toBe(false);
  });
  it.each(['view', 'route'] as const)(
    'closesTheActualActionsMenuAndBackdropOnChange: %s',
    change => {
      const host = render();
      host.querySelector<HTMLButtonElement>('generic-dropdown button')!.click();
      fixture.detectChanges();
      expect(document.querySelector('[role="menu"]')).not.toBeNull();
      if (change === 'view') {
        panel.setMode(panel.mode() === 'cards' ? 'list' : 'cards');
      } else {
        navigation.next(new NavigationStart(2, '/admin/llm/calibration'));
      }
      fixture.detectChanges();
      expect(document.querySelector('[role="menu"]')).toBeNull();
      expect(document.querySelector('.cdk-overlay-backdrop-showing')).toBeNull();
      panel.setMode('cards');
    },
  );

  it('anInvalidStoredViewCannotOpenAnOverlayOrBlockNavigation', () => {
    const key = 'tpi.view.admin.llmProviders';
    const previous = localStorage.getItem(key);
    localStorage.setItem(key, 'invalid');
    try {
      const host = render();
      expect(panel.mode()).toBe('cards');
      expect(panel.overlay()).toBeNull();
      expect(host.querySelector('[role="dialog"]')).toBeNull();
      expect(() => navigation.next(new NavigationStart(2, '/admin/llm/models'))).not.toThrow();
    } finally {
      if (previous === null) localStorage.removeItem(key);
      else localStorage.setItem(key, previous);
    }
  });

  it('aViewPreferenceWriteFailureDoesNotKeepAnOverlayOpen', () => {
    render();
    panel.onAction(GROQ_CARD, 'detail');
    const write = vi.spyOn(Storage.prototype, 'setItem').mockImplementation(() => {
      throw new Error('storage blocked');
    });
    try {
      expect(() => panel.setMode('list')).not.toThrow();
      fixture.detectChanges();
      expect(panel.mode()).toBe('list');
      expect(panel.overlay()).toBeNull();
    } finally {
      write.mockRestore();
      panel.setMode('cards');
    }
  });
});
