import { HttpErrorResponse } from '@angular/common/http';
import { DebugElement } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { Observable, of, throwError } from 'rxjs';

import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { resetSessionState } from '../../../../core/auth/session-reset';
import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { CoursesService } from '../../../courses/data-access/courses.service';
import { AssistantKeyFacade } from '../../data-access/assistant-key.facade';
import {
  AssistantKeyCourse,
  AssistantKeyCourseView,
  AssistantKeyItem,
  AssistantKeyOverview,
} from '../../data-access/assistant-key.models';
import { AssistantKeyService } from '../../data-access/assistant-key.service';
import { AssistantKeyPageComponent } from './assistant-key-page.component';

const SECRET = 'sk-test-secret-value-1234567890';

function storedKey(overrides: Partial<AssistantKeyItem> = {}): AssistantKeyItem {
  return {
    provider: 'openai',
    maskedKey: 'sk-...7890',
    status: 'ACTIVE',
    priority: 1,
    lastFailureReason: null,
    lastFailureAt: null,
    consentVersion: 'byok-v1',
    createdAt: '2026-11-01T10:00:00Z',
    rotatedAt: null,
    lastUsedAt: '2026-11-10T10:00:00Z',
    ...overrides,
  };
}

const GEMINI = storedKey({ provider: 'gemini', maskedKey: 'AIza...4321', priority: 2 });

function overview(keys: AssistantKeyItem[] = []): AssistantKeyOverview {
  return {
    admittedProviders: [
      { provider: 'openai', label: 'OpenAI' },
      { provider: 'gemini', label: 'Google Gemini' },
    ],
    consentVersion: 'byok-v1',
    keys,
  };
}

function course(
  courseId: string,
  overrides: Partial<AssistantKeyCourse['levels'][number]> = {},
): AssistantKeyCourse {
  const level = {
    source: 'STUDENT_PRIMARY' as const,
    provider: 'openai',
    skippedKeys: [],
    unavailableReason: null,
    ...overrides,
  };
  return {
    courseId,
    practiceMode: 'STUDENT_THEN_SYSTEM',
    admittedProviders: ['openai', 'gemini'],
    levels: [
      { assistance: 'SOCRATIC_TUTOR', ...level },
      { assistance: 'ASSISTED', ...level },
      { assistance: 'AGENT', ...level },
    ],
  };
}

function view(
  offered: string[],
  courses: AssistantKeyCourse[] = [course('c1')],
): AssistantKeyCourseView {
  return { offeredProviders: offered, courses };
}

function failure(status: number, body: Record<string, unknown>): Observable<never> {
  return throwError(() => new HttpErrorResponse({ status, error: body }));
}

describe('AssistantKeyPageComponent', () => {
  let fixture: ComponentFixture<AssistantKeyPageComponent>;
  let host: HTMLElement;
  let service: {
    load: ReturnType<typeof vi.fn>;
    save: ReturnType<typeof vi.fn>;
    remove: ReturnType<typeof vi.fn>;
    test: ReturnType<typeof vi.fn>;
    reorder: ReturnType<typeof vi.fn>;
    courses: ReturnType<typeof vi.fn>;
    startCodexLogin: ReturnType<typeof vi.fn>;
    pollCodexLogin: ReturnType<typeof vi.fn>;
  };

  function render(
    initial: Observable<AssistantKeyOverview>,
    courses: Observable<AssistantKeyCourseView> = of(view(['openai', 'gemini'])),
  ): void {
    service.load.mockReturnValue(initial);
    service.courses.mockReturnValue(courses);
    fixture = TestBed.createComponent(AssistantKeyPageComponent);
    host = fixture.nativeElement as HTMLElement;
    fixture.detectChanges();
  }

  /** Opens the drawer of a provider from its card, as a person does. */
  function openCard(label: string): void {
    const card = host.querySelector<HTMLButtonElement>(`button[aria-label$="${label}"]`);
    if (!card) throw new Error(`No card button for "${label}"`);
    card.click();
    fixture.detectChanges();
  }

  /** Renders the page and opens the drawer of a provider. */
  function renderOpen(
    initial: Observable<AssistantKeyOverview>,
    courses: Observable<AssistantKeyCourseView> = of(view(['openai', 'gemini'])),
    label = 'OpenAI',
  ): void {
    render(initial, courses);
    openCard(label);
  }

  function providerCard(provider: string): HTMLElement {
    return host.querySelector<HTMLElement>(`[aria-labelledby="assistant-provider-${provider}"]`)!;
  }

  function cardNames(): string[] {
    return Array.from(host.querySelectorAll('app-assistant-key-provider .name')).map(name =>
      (name.textContent ?? '').trim(),
    );
  }

  function confirmDelete(): void {
    fixture.debugElement
      .query(el => el.name === 'app-llm-remove-provider-modal')
      .triggerEventHandler('confirmed', undefined);
    fixture.detectChanges();
  }

  function keyInput(): HTMLInputElement {
    return host.querySelector<HTMLInputElement>('generic-input input')!;
  }

  function consentInput(): HTMLInputElement {
    return host.querySelector<HTMLInputElement>('generic-checkbox input')!;
  }

  function button(label: string): HTMLButtonElement {
    const found = Array.from(host.querySelectorAll<HTMLButtonElement>('button')).find(candidate =>
      (candidate.textContent ?? '').includes(label),
    );
    if (!found) throw new Error(`No button "${label}"`);
    return found;
  }

  function type(value: string): void {
    const input = keyInput();
    input.value = value;
    input.dispatchEvent(new Event('input'));
    fixture.detectChanges();
  }

  function acceptConsent(): void {
    consentInput().click();
    fixture.detectChanges();
  }

  function save(): void {
    type(SECRET);
    acceptConsent();
    button('Guardar key').click();
    fixture.detectChanges();
  }

  /** Every string the component and the facade hold, reached through fields and signals. */
  function heldStrings(target: unknown, seen = new Set<unknown>(), depth = 0): string[] {
    if (depth > 5 || target === null || seen.has(target)) return [];
    if (typeof target === 'string') return [target];
    if (typeof target === 'function') {
      // A signal is a function with a SIGNAL symbol: read its value, do not call other functions.
      const isSignal = Object.getOwnPropertySymbols(target).length > 0;
      return isSignal ? heldStrings((target as () => unknown)(), seen, depth + 1) : [];
    }
    if (typeof target !== 'object') return [];
    seen.add(target);
    // The kit input is where the typed key is allowed to live; the page only points to it.
    if (target instanceof Node || target instanceof Observable) return [];
    if (target.constructor?.name === 'GenericInput') return [];
    return Object.values(target).flatMap(value => heldStrings(value, seen, depth + 1));
  }

  beforeEach((): void => {
    localStorage.removeItem('tpi.view.profile.assistantKey');
    service = {
      load: vi.fn(),
      save: vi.fn(),
      remove: vi.fn(),
      test: vi.fn(),
      reorder: vi.fn(),
      courses: vi.fn(),
      startCodexLogin: vi.fn(),
      pollCodexLogin: vi.fn(),
    };
    TestBed.configureTestingModule({
      imports: [AssistantKeyPageComponent],
      providers: [
        provideSpanishI18n(),
        { provide: AssistantKeyService, useValue: service },
        {
          provide: CoursesService,
          useValue: {
            getMyCohorts: (): Observable<unknown[]> =>
              of([{ id: 'c1', courseBaseName: 'Programación 1' }]),
          },
        },
      ],
    });
  });

  describe('the providers, as cards or as a list', () => {
    it('draws one card per provider some course admits, with its status in words', () => {
      render(of(overview([storedKey()])));

      expect(cardNames()).toEqual(['OpenAI', 'Google Gemini']);
      expect(providerCard('openai').textContent).toContain('Conectado');
      expect(providerCard('openai').textContent).toContain('sk-...7890');
      expect(providerCard('gemini').textContent).toContain('Sin conectar');
    });

    it('opens as cards, and the toggle switches to a list that is remembered', () => {
      render(of(overview()));
      const toggle = (): { mode(): string } =>
        fixture.debugElement.query(el => el.name === 'generic-view-toggle').componentInstance as {
          mode(): string;
        };

      expect(host.querySelector('ul.list.cards')).not.toBeNull();
      expect(host.querySelector('.provider.row')).toBeNull();
      expect(toggle().mode()).toBe('cards');

      fixture.debugElement
        .query(el => el.name === 'generic-view-toggle')
        .triggerEventHandler('modeChange', 'list');
      fixture.detectChanges();

      expect(host.querySelector('ul.list.cards')).toBeNull();
      expect(host.querySelectorAll('.provider.row')).toHaveLength(2);
      expect(localStorage.getItem('tpi.view.profile.assistantKey')).toContain('list');

      fixture.destroy();
      render(of(overview()));
      expect(host.querySelectorAll('.provider.row')).toHaveLength(2);
    });

    it('the list shows the same providers and the same actions as the cards', () => {
      render(of(overview([storedKey()])));
      fixture.debugElement
        .query(el => el.name === 'generic-view-toggle')
        .triggerEventHandler('modeChange', 'list');
      fixture.detectChanges();

      expect(cardNames()).toEqual(['OpenAI', 'Google Gemini']);
      expect(host.querySelector('button[aria-label="Administrar OpenAI"]')).not.toBeNull();
      expect(host.querySelector('button[aria-label="Conectar Google Gemini"]')).not.toBeNull();
    });

    it('counts the connected providers', () => {
      render(of(overview([storedKey()])));

      expect(host.querySelector('.count')?.textContent).toContain('1 de 2 conectados');
    });

    it('filters by status and offers to clear the filter when nothing matches', () => {
      render(of(overview([storedKey()])));
      const segmented = (): DebugElement =>
        fixture.debugElement.query(el => el.name === 'generic-segmented');

      segmented().triggerEventHandler('valueChange', 'connected');
      fixture.detectChanges();
      expect(cardNames()).toEqual(['OpenAI']);

      segmented().triggerEventHandler('valueChange', 'idle');
      fixture.detectChanges();
      expect(cardNames()).toEqual(['Google Gemini']);

      fixture.destroy();
      render(of(overview()));
      segmented().triggerEventHandler('valueChange', 'connected');
      fixture.detectChanges();
      expect(cardNames()).toEqual([]);
      expect(host.textContent).toContain('No hay proveedores en este filtro');

      button('Limpiar filtros').click();
      fixture.detectChanges();
      expect(cardNames()).toEqual(['OpenAI', 'Google Gemini']);
    });

    it('opens a drawer from the card and closes it again', () => {
      render(of(overview()));
      expect(fixture.debugElement.query(el => el.name === 'generic-drawer')).toBeNull();

      openCard('OpenAI');
      expect(fixture.debugElement.query(el => el.name === 'generic-drawer')).not.toBeNull();
      expect(host.textContent).toContain('Agregar una key');

      button('Cancelar').click();
      fixture.detectChanges();
      expect(fixture.debugElement.query(el => el.name === 'generic-drawer')).toBeNull();
    });
  });

  describe('the typed key (AC-25)', () => {
    it('asks for the key in a password input that never autocompletes nor comes prefilled', () => {
      renderOpen(of(overview([storedKey()])));

      const input = keyInput();
      expect(input.type).toBe('password');
      expect(input.getAttribute('autocomplete')).toBe('off');
      expect(input.value).toBe('');
    });

    it('keeps Save disabled until the consent is accepted', () => {
      renderOpen(of(overview()));
      type(SECRET);

      expect(button('Guardar key').disabled).toBe(true);

      acceptConsent();

      expect(button('Guardar key').disabled).toBe(false);
    });

    it('reads the key from the input on submit, sends it to the service and clears the input', () => {
      service.save.mockReturnValue(of(storedKey()));
      renderOpen(of(overview()));

      save();

      expect(service.save).toHaveBeenCalledWith('openai', SECRET, 'byok-v1', ['c1']);
      expect(keyInput().value).toBe('');
      expect(host.textContent).toContain('sk-...7890');
    });

    it('does not hold the key in the component nor in the facade at any moment', () => {
      service.save.mockReturnValue(of(storedKey()));
      renderOpen(of(overview()));
      const facade = fixture.debugElement.injector.get(AssistantKeyFacade);

      type(SECRET);
      // Typed but not sent: the only copy is in the kit input.
      expect(heldStrings(fixture.componentInstance)).not.toContain(SECRET);
      expect(heldStrings(facade)).not.toContain(SECRET);

      acceptConsent();
      button('Guardar key').click();
      fixture.detectChanges();

      expect(heldStrings(fixture.componentInstance)).not.toContain(SECRET);
      expect(heldStrings(facade)).not.toContain(SECRET);
      expect(host.innerHTML).not.toContain(SECRET);
    });

    it('clears the typed key when the drawer is closed and another provider is opened', () => {
      renderOpen(of(overview()));
      type(SECRET);

      button('Cancelar').click();
      fixture.detectChanges();
      openCard('Google Gemini');

      expect(keyInput().value).toBe('');
      expect(host.textContent).toContain('Google Gemini');
    });

    it('clears the typed key when the view is destroyed', () => {
      renderOpen(of(overview()));
      type(SECRET);
      const input = fixture.debugElement.query(el => el.name === 'generic-input')
        .componentInstance as { value(): string };

      fixture.destroy();

      expect(input.value()).toBe('');
    });

    it('tests the typed key and clears it', () => {
      service.test.mockReturnValue(of({ ok: true, latencyMs: 80 }));
      renderOpen(of(overview()));
      type(SECRET);

      button('Probar conexión').click();
      fixture.detectChanges();

      expect(service.test).toHaveBeenCalledWith('openai', SECRET, ['c1']);
      expect(keyInput().value).toBe('');
    });

    it('tests the stored key without sending any key', () => {
      service.test.mockReturnValue(of({ ok: true, latencyMs: 120 }));
      renderOpen(of(overview([storedKey()])));

      button('Probar conexión').click();
      fixture.detectChanges();

      expect(service.test).toHaveBeenCalledWith('openai', undefined, ['c1']);
      expect(host.textContent).toContain('Conexión correcta (120 ms)');
    });
  });

  describe('the test result when the refresh fails', () => {
    it('keeps the success visible and offers a retry that updates the keys', () => {
      service.test.mockReturnValue(of({ ok: true, latencyMs: 8 }));
      renderOpen(of(overview([storedKey()])));
      service.load.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 503 })));

      button('Probar conexión').click();
      fixture.detectChanges();

      expect(host.textContent).toContain('Conexión correcta (8 ms)');
      expect(host.textContent).toContain('No pudimos actualizar el estado de tus keys');
      expect(host.textContent).toContain('sk-...7890');
      expect(host.querySelector('section.page')).not.toBeNull();

      const updated = storedKey({ maskedKey: 'sk-...0000' });
      service.load.mockReturnValue(of(overview([updated])));
      button('Reintentar').click();
      fixture.detectChanges();

      expect(host.textContent).not.toContain('No pudimos actualizar el estado de tus keys');
      expect(host.textContent).toContain('Conexión correcta (8 ms)');
      expect(host.textContent).toContain('sk-...0000');
    });

    it('keeps the stored-key rejection visible when the refresh fails', () => {
      service.test.mockReturnValue(
        failure(424, { code: 'LLM_STUDENT_KEY', reason: 'STUDENT_KEY_INVALID' }),
      );
      renderOpen(of(overview([storedKey()])));
      service.load.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 503 })));

      button('Probar conexión').click();
      fixture.detectChanges();

      expect(service.test).toHaveBeenCalledWith('openai', undefined, ['c1']);
      expect(host.textContent).toContain('Tu proveedor rechazó la key. No se guardó nada.');
      expect(host.textContent).toContain('No pudimos actualizar el estado de tus keys');
      expect(host.textContent).toContain('sk-...7890');
      expect(button('Reintentar')).toBeTruthy();
    });
  });

  describe('the stored keys', () => {
    it('shows each key on the card of its provider, with its place in the order', () => {
      render(of(overview([storedKey(), GEMINI])));

      expect(host.querySelectorAll('app-assistant-key-provider')).toHaveLength(2);
      expect(providerCard('openai').textContent).toContain('sk-...7890');
      expect(providerCard('openai').textContent).toContain('Principal');
      expect(providerCard('gemini').textContent).toContain('AIza...4321');
      expect(providerCard('gemini').textContent).toContain('Respaldo');
      expect(host.textContent).toContain('Conectado');
    });

    it('shows the failing and the suspended status on the card and the reason in the drawer', () => {
      render(
        of(
          overview([
            storedKey({ status: 'FAILING', lastFailureReason: 'STUDENT_KEY_QUOTA' }),
            { ...GEMINI, status: 'SUSPENDED' },
          ]),
        ),
      );

      expect(providerCard('openai').textContent).toContain('Con fallas');
      expect(providerCard('gemini').textContent).toContain('Suspendida');

      openCard('OpenAI');
      expect(host.textContent).toContain('no tiene cuota o saldo');

      button('Cancelar').click();
      fixture.detectChanges();
      openCard('Google Gemini');
      expect(host.textContent).toContain('Tu key está suspendida');
    });

    it('makes the backup the primary with one request and without reloading the keys', () => {
      service.reorder.mockReturnValue(
        of(
          overview([
            { ...GEMINI, priority: 1 },
            { ...storedKey(), priority: 2 },
          ]),
        ),
      );
      renderOpen(of(overview([storedKey(), GEMINI])), undefined, 'Google Gemini');
      service.load.mockClear();

      button('Hacer principal').click();
      fixture.detectChanges();

      expect(service.reorder).toHaveBeenCalledWith(['gemini', 'openai']);
      expect(service.load).not.toHaveBeenCalled();
      expect(providerCard('gemini').textContent).toContain('Principal');
      expect(providerCard('openai').textContent).toContain('Respaldo');
    });

    it('deletes through the in-app confirmation, not window.confirm', () => {
      const nativeConfirm = vi.spyOn(window, 'confirm');
      service.remove.mockReturnValue(of(undefined));
      renderOpen(of(overview([storedKey()])));

      button('Eliminar').click();
      fixture.detectChanges();
      expect(service.remove).not.toHaveBeenCalled();
      expect(host.textContent).toContain('Vas a eliminar tu key de OpenAI');
      confirmDelete();

      expect(service.remove).toHaveBeenCalledWith('openai');
      expect(nativeConfirm).not.toHaveBeenCalled();
      expect(host.textContent).not.toContain('sk-...7890');
      expect(providerCard('openai').textContent).toContain('Sin conectar');
      expect(fixture.debugElement.query(el => el.name === 'generic-drawer')).toBeNull();
    });

    it('promotes the backup to primary on screen when the primary is deleted', () => {
      service.remove.mockReturnValue(of(undefined));
      renderOpen(of(overview([storedKey(), GEMINI])));

      button('Eliminar').click();
      fixture.detectChanges();
      confirmDelete();

      expect(providerCard('openai').textContent).toContain('Sin conectar');
      expect(providerCard('gemini').textContent).toContain('Conectado');
      expect(host.textContent).not.toContain('Hacer principal');
    });
  });

  describe('the providers on offer (AC-75)', () => {
    it('offers only the providers some course admits', () => {
      render(of(overview()), of(view(['gemini'])));

      expect(cardNames()).toEqual(['Google Gemini']);
    });

    it('still shows and deletes a stored key of a provider no course admits', () => {
      service.remove.mockReturnValue(of(undefined));
      render(of(overview([storedKey()])), of(view(['gemini'])));

      expect(cardNames()).toEqual(['Google Gemini', 'OpenAI']);
      expect(host.textContent).toContain('sk-...7890');

      openCard('OpenAI');
      expect(host.textContent).toContain('Ningún curso admite este proveedor');
      expect(host.querySelector('generic-input')).toBeNull();
      expect(
        Array.from(host.querySelectorAll('button')).some(candidate =>
          (candidate.textContent ?? '').includes('Probar conexión'),
        ),
      ).toBe(false);

      button('Eliminar').click();
      fixture.detectChanges();
      confirmDelete();

      expect(service.remove).toHaveBeenCalledWith('openai');
    });

    it('explains that the backup needs a second provider when only one is admitted', () => {
      render(of(overview()), of(view(['openai'])));

      expect(host.textContent).toContain('Para tener una key de respaldo necesitás un segundo');
    });

    it('does not explain it when two providers are on offer', () => {
      render(of(overview()));

      expect(host.textContent).not.toContain('Para tener una key de respaldo necesitás');
    });

    it('offers nothing when no course admits a provider', () => {
      render(of(overview()), of(view([], [])));

      expect(host.querySelector('app-assistant-key-provider')).toBeNull();
      expect(host.querySelector('generic-input')).toBeNull();
      expect(host.textContent).toContain('Ninguno de tus cursos admite keys propias');
    });
  });

  describe('"En tus cursos" (AC-75)', () => {
    it('shows one line per course when the three levels agree', () => {
      render(of(overview([storedKey()])));

      expect(host.textContent).toContain('Programación 1');
      expect(host.textContent).toContain('Se usa tu key principal de OpenAI.');
      expect(host.querySelectorAll('app-assistant-key-courses .line')).toHaveLength(1);
    });

    it('shows one line per level when they differ, and why no key of yours is used', () => {
      const mixed = course('c1');
      render(
        of(overview([storedKey()])),
        of(
          view(
            ['openai', 'gemini'],
            [
              {
                ...mixed,
                levels: [
                  mixed.levels[0],
                  {
                    ...mixed.levels[1],
                    source: 'SYSTEM',
                    provider: null,
                    skippedKeys: [{ provider: 'openai', reason: 'quota_cooldown' }],
                  },
                  { ...mixed.levels[2], source: 'STUDENT_BACKUP', provider: 'gemini' },
                ],
              },
            ],
          ),
        ),
      );

      expect(host.querySelectorAll('app-assistant-key-courses .line')).toHaveLength(3);
      expect(host.textContent).toContain('Tutor socrático');
      expect(host.textContent).toContain('Se usa tu key de respaldo de Google Gemini.');
      expect(host.textContent).toContain(
        'No se usa ninguna de tus keys; se usa la de la plataforma.',
      );
      expect(host.textContent).toContain('OpenAI: tu key está sin cuota ahora');
    });

    it('says why a level answers with no key at all', () => {
      render(
        of(overview([storedKey()])),
        of(
          view(
            ['openai'],
            [
              course('c1', {
                source: 'NONE',
                provider: null,
                unavailableReason: 'FUNCTION_DISABLED',
              }),
            ],
          ),
        ),
      );

      expect(host.textContent).toContain('la función está desactivada');
    });

    it('shows an error with a retry when the view cannot be loaded', () => {
      render(
        of(overview([storedKey()])),
        throwError(() => new HttpErrorResponse({ status: 503 })),
      );

      expect(host.textContent).toContain('No pudimos cargar qué key se usa en tus cursos');
      expect(host.querySelector('app-assistant-key-courses')).toBeNull();
    });
  });

  describe('errors on save and delete (AC-29)', () => {
    it('tells the provider rejection by its reason when the key is not stored (424)', () => {
      service.save.mockReturnValue(
        failure(424, { code: 'LLM_STUDENT_KEY', reason: 'STUDENT_KEY_INVALID' }),
      );
      renderOpen(of(overview()));

      save();

      expect(host.textContent).toContain('Tu proveedor rechazó la key. No se guardó nada.');
      expect(keyInput().value).toBe('');
    });

    it.each([
      ['STUDENT_KEY_REQUIRED', 'Necesitás cargar una key para continuar.'],
      ['STUDENT_KEY_CHANGED', 'La key cambió durante el turno. Iniciá otro turno.'],
      ['STUDENT_KEY_SUSPENDED', 'La key está suspendida. Revisala o cargá otra.'],
      [
        'STUDENT_KEY_RETENTION_NOT_ALLOWED',
        'solo está habilitado para el tutor. El docente o el administrador deben habilitarlo',
      ],
    ])('tells the shared reason %s by its specific message', (reason, message) => {
      service.test.mockReturnValue(failure(409, { code: 'LLM_STUDENT_KEY', reason }));
      renderOpen(of(overview([storedKey()])));

      button('Probar').click();
      fixture.detectChanges();

      expect(host.textContent).toContain(message);
    });

    it('tells a missing consent (422) by its reason', () => {
      service.save.mockReturnValue(failure(422, { reason: 'STUDENT_KEY_CONSENT_REQUIRED' }));
      renderOpen(of(overview()));

      save();

      expect(host.textContent).toContain('Tenés que aceptar el uso de tu propia key');
    });

    it('tells a wrong key format (422) by the code of the field', () => {
      service.save.mockReturnValue(
        failure(422, {
          code: 'VALIDATION_ERROR',
          errors: [{ field: 'api_key', code: 'STUDENT_KEY_FORMAT' }],
        }),
      );
      renderOpen(of(overview()));

      save();

      expect(host.textContent).toContain('no tiene el formato de ese proveedor');
    });

    it('tells a wrong key length (422) by the code of the field', () => {
      service.save.mockReturnValue(
        failure(422, {
          code: 'VALIDATION_ERROR',
          errors: [{ field: 'api_key', code: 'STUDENT_KEY_LENGTH' }],
        }),
      );
      renderOpen(of(overview()));

      save();

      expect(host.textContent).toContain('no tiene el largo esperado');
    });

    it('tells a provider that is gone (404) on save and says what to do', () => {
      service.save.mockReturnValue(failure(404, {}));
      renderOpen(of(overview()));

      save();

      expect(host.textContent).toContain('Ese proveedor no está disponible');
      expect(host.textContent).toContain('Elegí otro de la lista o actualizá la pantalla');
    });

    it('tells a key that is gone (404) on delete and refreshes the list', () => {
      service.remove.mockReturnValue(failure(404, {}));
      renderOpen(of(overview([storedKey()])));
      service.load.mockReturnValue(of(overview()));

      button('Eliminar').click();
      fixture.detectChanges();
      confirmDelete();

      expect(host.textContent).toContain('Esa key ya no existe');
      expect(host.textContent).not.toContain('sk-...7890');
    });

    it('tells an invalid delete (422) apart from a missing one', () => {
      service.remove.mockReturnValue(failure(422, {}));
      renderOpen(of(overview([storedKey()])));

      button('Eliminar').click();
      fixture.detectChanges();
      confirmDelete();

      expect(host.textContent).toContain('No pudimos eliminar la key');
    });

    it('keeps the drawer open when the delete fails, so it can be retried', () => {
      service.remove.mockReturnValue(failure(422, {}));
      renderOpen(of(overview([storedKey()])));

      button('Eliminar').click();
      fixture.detectChanges();
      confirmDelete();
      fixture.detectChanges();

      expect(fixture.debugElement.query(el => el.name === 'generic-drawer')).not.toBeNull();
      expect(host.textContent).toContain('No pudimos eliminar la key');
    });

    it('says when to try again after a 429, in seconds', () => {
      service.save.mockReturnValue(
        failure(429, { code: 'LLM_STUDENT_KEY_RATE_LIMITED', action: 'SAVE', retryAfter: 45 }),
      );
      renderOpen(of(overview()));

      save();

      expect(host.textContent).toContain('Volvé a intentar en 45 s');
    });

    it('says when to try again after a 429 on a test, in minutes', () => {
      service.test.mockReturnValue(
        failure(429, {
          code: 'LLM_STUDENT_KEY_RATE_LIMITED',
          action: 'CONNECTION_TEST',
          retry_after: 130,
        }),
      );
      renderOpen(of(overview([storedKey()])));

      button('Probar conexión').click();
      fixture.detectChanges();

      expect(host.textContent).toContain('demasiadas pruebas de conexión');
      expect(host.textContent).toContain('Volvé a intentar en 3 min');
    });

    it('tells a failed reorder (422) and refreshes the keys', () => {
      service.reorder.mockReturnValue(failure(422, {}));
      renderOpen(of(overview([storedKey(), GEMINI])), undefined, 'Google Gemini');

      button('Hacer principal').click();
      fixture.detectChanges();

      expect(host.textContent).toContain('El orden no coincide con tus keys guardadas');
    });
  });

  it('shows a load error on a network failure', () => {
    render(throwError(() => new HttpErrorResponse({ status: 0 })));
    expect(host.querySelector('section.page')).not.toBeNull();
    expect(host.querySelector('generic-callout[tone="danger"]')).not.toBeNull();
  });

  it('hides the page when the endpoint returns 404', () => {
    render(throwError(() => new HttpErrorResponse({ status: 404 })));

    expect(host.querySelector('section.page')).toBeNull();
    expect(host.querySelector('input')).toBeNull();
  });

  describe('session reset', () => {
    it('goes back to the initial state and loads again for the next person', () => {
      service.load.mockReturnValue(of(overview([storedKey()])));
      service.courses.mockReturnValue(of(view(['openai'])));
      const facade = TestBed.inject(AssistantKeyFacade);
      facade.ensureLoaded();
      facade.loadCourses();
      expect(facade.status()).toBe('ready');
      expect(facade.keys().length).toBe(1);
      expect(facade.courses().length).toBe(1);

      resetSessionState();

      expect(facade.status()).toBe('loading');
      expect(facade.overview()).toBeNull();
      expect(facade.courses()).toEqual([]);
      expect(facade.coursesStatus()).toBe('loading');

      service.load.mockReturnValue(of(overview([])));
      facade.ensureLoaded();
      // First read, the re-read once the courses are known, and the one of the next person.
      expect(service.load).toHaveBeenCalledTimes(3);
      expect(facade.keys()).toEqual([]);
    });
  });

  describe('ChatGPT (Codex)', () => {
    const CODEX = storedKey({ provider: 'chatgpt-codex', maskedKey: 'ChatGPT · plus' });

    function codexOverview(keys: AssistantKeyItem[] = []): AssistantKeyOverview {
      return {
        admittedProviders: [
          { provider: 'openai', label: 'OpenAI' },
          { provider: 'gemini', label: 'Google Gemini' },
          { provider: 'chatgpt-codex', label: 'ChatGPT (Codex)' },
        ],
        consentVersion: 'byok-v1',
        keys,
      };
    }

    function codexDrawer(): HTMLElement | null {
      return host.querySelector<HTMLElement>('app-chatgpt-codex-connect');
    }

    function codexConsent(): HTMLInputElement {
      return codexDrawer()!.querySelector<HTMLInputElement>('generic-checkbox input')!;
    }

    function codexButton(label: string): HTMLButtonElement {
      const found = Array.from(codexDrawer()!.querySelectorAll<HTMLButtonElement>('button')).find(
        candidate => (candidate.textContent ?? '').includes(label),
      );
      if (!found) throw new Error(`No Codex button "${label}"`);
      return found;
    }

    afterEach(() => vi.useRealTimers());

    it('shows the ChatGPT card only when a course admits chatgpt-codex', () => {
      render(of(codexOverview()), of(view(['openai'])));

      expect(cardNames()).toEqual(['OpenAI']);

      fixture.destroy();
      render(of(codexOverview()), of(view(['openai', 'chatgpt-codex'])));

      expect(cardNames()).toEqual(['OpenAI', 'ChatGPT (Codex)']);
      expect(providerCard('chatgpt-codex').textContent).toContain('Iniciar sesión');
      expect(providerCard('chatgpt-codex').textContent).not.toContain('Key de API');
    });

    it('opens the device login for ChatGPT and the key form for the others, never a key for ChatGPT', () => {
      render(of(codexOverview()), of(view(['openai', 'gemini', 'chatgpt-codex'])));

      openCard('ChatGPT (Codex)');
      expect(codexDrawer()).not.toBeNull();
      expect(host.querySelector('generic-input')).toBeNull();

      button('Cancelar').click();
      fixture.detectChanges();
      expect(codexDrawer()).toBeNull();

      openCard('OpenAI');
      expect(codexDrawer()).toBeNull();
      expect(host.querySelector('generic-input')).not.toBeNull();
    });

    it('with only chatgpt-codex offered there is no noneOffered callout', () => {
      render(of(codexOverview()), of(view(['chatgpt-codex'])));

      expect(cardNames()).toEqual(['ChatGPT (Codex)']);
      expect(host.querySelector('generic-input')).toBeNull();
      expect(host.textContent).not.toContain('Ninguno de tus cursos admite keys propias');
    });

    it('connecting end to end: start, PENDING, CONNECTED reloads the keys and shows the new key', () => {
      vi.useFakeTimers();
      const expiresAt = new Date(Date.now() + 15 * 60 * 1000).toISOString();
      service.startCodexLogin.mockReturnValue(
        of({
          loginHandle: 'h-1',
          userCode: 'ABCD-1234',
          verificationUri: 'https://auth.openai.com/codex/device',
          intervalSeconds: 5,
          expiresAt,
        }),
      );
      service.pollCodexLogin
        .mockReturnValueOnce(of({ status: 'PENDING' }))
        .mockReturnValue(of({ status: 'CONNECTED', key: CODEX }));
      render(of(codexOverview()), of(view(['openai', 'chatgpt-codex'])));
      service.load.mockReturnValue(of(codexOverview([CODEX])));
      service.load.mockClear();

      openCard('ChatGPT (Codex)');
      codexConsent().click();
      fixture.detectChanges();
      codexButton('Conectar con ChatGPT').click();
      fixture.detectChanges();

      expect(service.startCodexLogin).toHaveBeenCalledWith('byok-v1');
      expect(codexDrawer()!.textContent).toContain('ABCD-1234');

      vi.advanceTimersByTime(5000);
      fixture.detectChanges();
      expect(service.pollCodexLogin).toHaveBeenCalledWith('h-1');
      expect(codexDrawer()!.textContent).toContain('Esperando que autorices');
      expect(service.load).not.toHaveBeenCalled();

      vi.advanceTimersByTime(5000);
      fixture.detectChanges();

      expect(codexDrawer()!.textContent).toContain('Tu cuenta de ChatGPT quedó conectada');
      expect(service.load).toHaveBeenCalledTimes(1);
      expect(providerCard('chatgpt-codex').textContent).toContain('ChatGPT · plus');
      expect(providerCard('chatgpt-codex').textContent).toContain('Conectado');
    });

    it('managing the saved ChatGPT account opens the device login, not the API key form', () => {
      render(of(codexOverview([CODEX])), of(view(['openai', 'chatgpt-codex'])));

      openCard('ChatGPT (Codex)');

      expect(codexDrawer()).not.toBeNull();
      expect(codexButton('Reconectar ChatGPT')).toBeTruthy();
      expect(host.querySelector('generic-input')).toBeNull();
    });

    it('disconnecting ChatGPT confirms first, removes the saved account and closes the drawer', () => {
      service.remove.mockReturnValue(of(undefined));
      render(of(codexOverview([CODEX])), of(view(['openai', 'chatgpt-codex'])));
      openCard('ChatGPT (Codex)');

      codexButton('Desconectar').click();
      fixture.detectChanges();
      expect(service.remove).not.toHaveBeenCalled();
      confirmDelete();

      expect(service.remove).toHaveBeenCalledWith('chatgpt-codex');
      expect(codexDrawer()).toBeNull();
      expect(providerCard('chatgpt-codex').textContent).toContain('Sin conectar');
    });

    it('OpenAI and Gemini behave as before', () => {
      service.save.mockReturnValue(of(storedKey()));
      renderOpen(of(codexOverview()), of(view(['openai', 'gemini', 'chatgpt-codex'])));

      type(SECRET);
      host.querySelector<HTMLInputElement>('form generic-checkbox input')!.click();
      fixture.detectChanges();
      button('Guardar key').click();
      fixture.detectChanges();

      expect(service.save).toHaveBeenCalledWith('openai', SECRET, 'byok-v1', ['c1']);
      expect(host.textContent).toContain('sk-...7890');
    });
  });

  describe('any provider and retention (BYOK fase 2)', () => {
    function multiProvider(keys: AssistantKeyItem[] = []): AssistantKeyOverview {
      return {
        consentVersion: 'byok-v1',
        keys,
        admittedProviders: [
          {
            provider: 'openai',
            label: 'OpenAI',
            providerLabel: 'OpenAI',
            retentionClass: 'FORCED_NO_STORE',
            keyPrefix: 'sk-',
          },
          {
            provider: 'api-groq-com',
            label: 'Groq',
            providerLabel: 'Groq',
            retentionClass: 'UNKNOWN',
            keyPrefix: 'gsk_',
          },
          {
            provider: 'api-mistral-ai',
            label: 'Mistral',
            providerLabel: 'Mistral',
            retentionClass: 'OWNER_VISIBLE_POSSIBLE',
          },
        ],
      };
    }

    /** Closes the open drawer and opens the one of another provider, as a person does. */
    function switchTo(label: string): void {
      button('Cancelar').click();
      fixture.detectChanges();
      openCard(label);
    }

    const allProviders = ['openai', 'api-groq-com', 'api-mistral-ai'];

    it('lists the providers of the backend, whatever their id', () => {
      render(of(multiProvider()), of(view(allProviders)));

      expect(cardNames()).toEqual(['OpenAI', 'Groq', 'Mistral']);
    });

    it('tells what the provider does with the data according to its retention', () => {
      renderOpen(of(multiProvider()), of(view(allProviders)));
      expect(host.querySelector('.retention')?.textContent).toContain(
        'Tu código y tus consultas se envían a OpenAI con tu key; pedimos que no se guarden.',
      );

      switchTo('Groq');
      expect(host.querySelector('.retention')?.textContent).toContain(
        'No sabemos cómo Groq retiene lo que se le envía.',
      );

      switchTo('Mistral');
      expect(host.querySelector('.retention')?.textContent).toContain(
        'Mistral puede guardar lo que se le envía y mostrarlo a quien administra la cuenta.',
      );
    });

    it('reads a retention the backend did not send as the least favorable one', () => {
      const overviewWithout: AssistantKeyOverview = {
        consentVersion: 'byok-v1',
        keys: [],
        admittedProviders: [{ provider: 'openai', label: 'OpenAI' }],
      };
      renderOpen(of(overviewWithout), of(view(['openai'])));

      expect(host.querySelector('.retention')?.textContent).toContain(
        'No sabemos cómo OpenAI retiene',
      );
    });

    it('asks for the consent again when the provider changes', () => {
      renderOpen(of(multiProvider()), of(view(allProviders)));
      type(SECRET);
      acceptConsent();
      expect(button('Guardar key').disabled).toBe(false);

      switchTo('Mistral');
      type(SECRET);

      expect(consentInput().checked).toBe(false);
      expect(button('Guardar key').disabled).toBe(true);
    });

    it('validates the prefix only when the backend sends one', () => {
      renderOpen(of(multiProvider()), of(view(allProviders)), 'Groq');

      type('not-groq-key-1234567890');
      acceptConsent();
      expect(host.textContent).toContain('La key de Groq empieza con gsk_.');
      expect(button('Guardar key').disabled).toBe(true);

      type('gsk_1234567890abcdef');
      expect(host.textContent).not.toContain('La key de Groq empieza con gsk_.');
      expect(button('Guardar key').disabled).toBe(false);

      switchTo('Mistral');
      type('anything-without-prefix-1234');
      acceptConsent();
      expect(host.textContent).not.toContain('empieza con');
      expect(button('Guardar key').disabled).toBe(false);
    });

    it('tells the prefix when the backend answers a format error', () => {
      service.save.mockReturnValue(
        failure(422, {
          code: 'VALIDATION_ERROR',
          errors: [{ field: 'api_key', code: 'STUDENT_KEY_FORMAT' }],
        }),
      );
      renderOpen(of(multiProvider()), of(view(allProviders)), 'Groq');
      type('gsk_1234567890abcdef');
      acceptConsent();
      button('Guardar key').click();
      fixture.detectChanges();

      expect(service.save).toHaveBeenCalledWith('api-groq-com', 'gsk_1234567890abcdef', 'byok-v1', [
        'c1',
      ]);
      expect(host.textContent).toContain('La key de Groq empieza con gsk_.');
    });

    it('shows a key of a provider that is no longer offered, with a notice, and keeps it deletable', () => {
      const gone = storedKey({
        provider: 'api-old-com',
        providerLabel: 'Old AI',
        offered: false,
        maskedKey: 'old-...1111',
      });
      render(of(multiProvider([gone])), of(view(allProviders)));

      expect(cardNames()).toContain('Old AI');
      openCard('Old AI');
      expect(host.textContent).toContain('Tu organización ya no ofrece este proveedor');
      expect(host.querySelector('generic-input')).toBeNull();
      expect(button('Eliminar').disabled).toBe(false);
    });

    it('tells the course where no key can be used and why, and offers nothing for it', () => {
      const blocked: AssistantKeyCourse = {
        courseId: 'c1',
        practiceMode: 'SYSTEM_ONLY',
        configuredPracticeMode: 'STUDENT_ONLY',
        byokAvailable: false,
        admittedProviders: [],
        levels: (['SOCRATIC_TUTOR', 'ASSISTED', 'AGENT'] as const).map(assistance => ({
          assistance,
          source: 'NONE' as const,
          provider: null,
          skippedKeys: [],
          unavailableReason: 'FUNCTION_TEACHER_KEY_ONLY' as const,
          byokApplicable: false,
        })),
      };
      render(of(multiProvider()), of({ offeredProviders: [], courses: [blocked] }));

      const text = host.textContent ?? '';
      expect(text).toContain('En este curso no se puede usar tu key');
      expect(text).toContain('solo funciona con la key del docente');
      expect(text).toContain(
        'El docente configuró «solo tu key», pero hoy rige «solo la key de la plataforma»',
      );
      expect(host.querySelector('generic-input')).toBeNull();
    });

    it('words the skipped key whose model is not accepted for the level', () => {
      const partial = course('c1');
      const assisted = {
        ...partial,
        levels: partial.levels.map(level =>
          level.assistance === 'ASSISTED'
            ? {
                ...level,
                source: 'SYSTEM' as const,
                provider: null,
                skippedKeys: [
                  { provider: 'api-groq-com', reason: 'retention_not_allowed' as const },
                ],
              }
            : level,
        ),
      };
      render(of(multiProvider()), of({ offeredProviders: allProviders, courses: [assisted] }));

      expect(host.textContent).toContain(
        'Groq: el modelo del curso solo está habilitado con key de alumno en el tutor socrático',
      );
    });
  });

  describe('the organization student keys state', () => {
    it('tells the student when the organization turned student keys off', () => {
      render(of({ ...overview([storedKey()]), studentKeysEnabled: false }));

      expect(host.textContent).toContain('Tu organización tiene apagadas las keys de alumnos');
      expect(host.textContent).toContain(
        'Por ahora el asistente responde con los modelos de tu profesor o de la organización.',
      );
      // The rest of the page stays as it was: the stored keys and the providers are still shown.
      expect(cardNames()).toEqual(['OpenAI', 'Google Gemini']);
    });

    it('shows no callout when the field is absent or true', () => {
      render(of(overview([storedKey()])));
      expect(host.textContent).not.toContain('Tu organización tiene apagadas las keys de alumnos');

      fixture.destroy();
      render(of({ ...overview([storedKey()]), studentKeysEnabled: true }));
      expect(host.textContent).not.toContain('Tu organización tiene apagadas las keys de alumnos');
    });
  });
});
