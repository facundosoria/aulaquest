import { Type } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { provideRouter } from '@angular/router';

import {
  GenericCheckbox,
  GenericPagination,
  GenericRadioGroup,
  GenericSelect,
  GenericTooltip,
  GenericViewToggle,
} from '@2026-p4-fe/ui';
import { afterEach, vi } from 'vitest';

import {
  mockOverlayLayout,
  press,
  settle,
} from '../../../../core/a11y/testing/overlay-focus-test-helpers';
import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { StudentKeysPanelComponent } from './student-keys-panel.component';
import type {
  StudentKeysCatalogView,
  StudentKeysModelDraft,
  StudentKeysModelView,
  StudentKeysProviderDraft,
  StudentKeysPanelView,
  StudentKeysProviderView,
} from './student-keys-panel.types';

function provider(overrides: Partial<StudentKeysProviderView> = {}): StudentKeysProviderView {
  return {
    id: 'openai',
    label: 'OpenAI',
    auth: 'apiKey',
    enabled: true,
    modelsTotal: 2,
    modelsEnabled: 1,
    ...overrides,
  };
}

function model(overrides: Partial<StudentKeysModelView> = {}): StudentKeysModelView {
  return {
    deploymentId: 'd-openai-1',
    modelId: 'gpt-4.1',
    enabled: true,
    retentionClass: 'FORCED_NO_STORE',
    accepted: true,
    needsAcceptance: false,
    probeMode: 'MODELS',
    position: null,
    lastEnabled: false,
    ...overrides,
  };
}

function panelView(overrides: Partial<StudentKeysPanelView> = {}): StudentKeysPanelView {
  return {
    role: 'admin',
    main: 'on',
    notice: null,
    fallback: null,
    providers: [provider()],
    selectedProvider: 'openai',
    models: [model()],
    busy: false,
    error: null,
    addError: null,
    ...overrides,
  };
}

describe('StudentKeysPanelComponent', () => {
  let fixture: ComponentFixture<StudentKeysPanelComponent>;
  let host: HTMLElement;

  function render(view: StudentKeysPanelView): void {
    fixture = TestBed.createComponent(StudentKeysPanelComponent);
    host = fixture.nativeElement as HTMLElement;
    fixture.componentRef.setInput('view', view);
    fixture.detectChanges();
  }

  function update(view: StudentKeysPanelView): void {
    fixture.componentRef.setInput('view', view);
    fixture.detectChanges();
  }

  function buttons(label: string): HTMLButtonElement[] {
    return Array.from(host.querySelectorAll<HTMLButtonElement>('button')).filter(button =>
      (button.textContent ?? '').includes(label),
    );
  }

  function button(label: string): HTMLButtonElement {
    const found = buttons(label)[0];
    if (!found) throw new Error(`No button "${label}"`);
    return found;
  }

  function switchInputs(scope = ''): HTMLInputElement[] {
    return Array.from(
      host.querySelectorAll<HTMLInputElement>(`${scope} generic-switch input[role="switch"]`),
    );
  }

  function typeIn(input: HTMLInputElement, value: string): void {
    input.value = value;
    input.dispatchEvent(new Event('input'));
    fixture.detectChanges();
  }

  beforeEach((): void => {
    localStorage.clear();
    TestBed.configureTestingModule({
      imports: [StudentKeysPanelComponent],
      providers: [provideSpanishI18n(), provideRouter([])],
    });
  });

  afterEach((): void => {
    document.body.replaceChildren();
    vi.restoreAllMocks();
  });

  it('P1: admin on shows the providers and the models of the selected one', () => {
    render(panelView({ providers: [provider(), provider({ id: 'gemini', label: 'Gemini' })] }));

    expect(host.querySelector('section.providers')?.getAttribute('aria-label')).toBe('Proveedores');
    expect(host.querySelector('#student-keys-providers-title')).toBeNull();
    expect(host.textContent).toContain('OpenAI');
    expect(host.textContent).toContain('Modelos de OpenAI');
    expect(host.textContent).toContain('gpt-4.1');
    expect(host.querySelector('.provider-cards')).not.toBeNull();
  });

  it('P2: off shows the off notice and keeps the providers and models reachable', () => {
    render(panelView({ main: 'off', notice: 'off' }));

    expect(host.textContent).toContain('Las keys de alumnos están apagadas para la organización');
    expect(host.querySelector('.provider-cards')).not.toBeNull();
    expect(host.querySelector('#student-keys-models-title')).not.toBeNull();

    for (const main of ['lockedByAgent', 'lockedByOrg'] as const) {
      update(panelView({ main, notice: 'agentOff' }));
      expect(host.querySelector('.provider-cards')).toBeNull();
      expect(host.querySelector('#student-keys-models-title')).toBeNull();
    }
  });

  it('P3: lockedByAgent disables the main switch and links only for the admin', () => {
    render(panelView({ main: 'lockedByAgent', notice: 'agentOff' }));

    expect(switchInputs()[0].disabled).toBe(true);
    expect(host.querySelector('a[href="/admin/llm/models"]')).not.toBeNull();

    render(
      panelView({ role: 'teacher', main: 'lockedByAgent', notice: 'agentOff', fallback: null }),
    );
    expect(host.querySelector('a[href="/admin/llm/models"]')).toBeNull();
    expect(host.textContent).toContain('Lo prende el administrador de la organización');
  });

  it('P4: lockedByOrg is the teacher notice when the organization turned keys off', () => {
    render(panelView({ role: 'teacher', main: 'lockedByOrg', notice: 'orgOff' }));

    expect(host.textContent).toContain('La organización tiene apagadas las keys de alumnos');
    expect(switchInputs()[0].disabled).toBe(true);
  });

  it('P5: the fallback appears only for a teacher with the course on', () => {
    render(panelView({ fallback: null }));
    expect(host.textContent).not.toContain('Si la key del alumno no sirve');

    render(panelView({ role: 'teacher', fallback: 'STUDENT_THEN_SYSTEM' }));
    expect(host.textContent).toContain('Si la key del alumno no sirve');
    expect(fixture.debugElement.query(By.directive(GenericRadioGroup))).not.toBeNull();
  });

  it('P6: STUDENT_ONLY shows the warning under the fallback', () => {
    render(panelView({ role: 'teacher', fallback: 'STUDENT_ONLY' }));

    expect(host.textContent).toContain('En este modo, si la key del alumno falla, no hay IA.');
  });

  it('P6b: the live-mode notice shows under the fallback for the teacher only', () => {
    render(panelView({ role: 'teacher', fallback: 'STUDENT_THEN_SYSTEM' }));
    expect(host.textContent).toContain('rige desde el próximo mensaje');

    render(panelView({ fallback: null }));
    expect(host.textContent).not.toContain('rige desde el próximo mensaje');
  });

  it('P6c: a model the organization disabled shows in its provider list, off and locked', async () => {
    const staleModels = [
      { deploymentId: 'd-groq-1', modelId: 'llama-3', provider: 'groq', providerLabel: 'Groq' },
    ];
    render(
      panelView({
        role: 'teacher',
        fallback: 'STUDENT_THEN_SYSTEM',
        providers: [provider({ id: 'groq', label: 'Groq' })],
        selectedProvider: 'groq',
        models: [],
        staleModels,
      }),
    );
    await settle(fixture);

    expect(host.textContent).toContain('llama-3');
    expect(host.querySelector('section.stale')).toBeNull();
    const toggles = host.querySelectorAll<HTMLInputElement>('generic-switch input[role="switch"]');
    const toggle = toggles[toggles.length - 1];
    expect(toggle.checked).toBe(false);
    expect(toggle.disabled).toBe(true);
    const tooltip = fixture.debugElement
      .queryAll(By.directive(GenericTooltip))
      .map(debug => (debug.componentInstance as GenericTooltip).text())
      .find(text => text === 'La organización lo deshabilitó; no podés cambiarlo.');
    expect(tooltip).toBeDefined();
  });

  it('P6c2: a model the organization disabled shows no retention it does not know', () => {
    const staleModels = [
      { deploymentId: 'd-groq-1', modelId: 'llama-3', provider: 'groq', providerLabel: 'Groq' },
    ];
    render(
      panelView({
        role: 'teacher',
        fallback: 'STUDENT_THEN_SYSTEM',
        providers: [provider({ id: 'groq', label: 'Groq' })],
        selectedProvider: 'groq',
        models: [],
        staleModels,
      }),
    );

    const models = host.querySelector('#student-keys-models-title')!;
    expect(models.textContent).toContain('Deshabilitado por la organización');
    expect(models.textContent).not.toContain('Falta aceptar');

    button('Detalles').click();
    fixture.detectChanges();
    const drawer = host.querySelector('generic-drawer')!;
    expect(drawer.textContent).toContain('La organización dejó de habilitar este modelo.');
    expect(drawer.textContent).not.toContain('Retención del proveedor');
    expect(drawer.textContent).not.toContain('No sabemos cómo lo retiene.');
    expect(drawer.textContent).not.toContain('La aceptó el administrador de la organización.');
  });

  it('P6c3: the teacher removes a model the organization disabled from its details', () => {
    const removed: string[] = [];
    const staleModels = [
      { deploymentId: 'd-groq-1', modelId: 'llama-3', provider: 'groq', providerLabel: 'Groq' },
    ];
    const view = (busy: boolean): StudentKeysPanelView =>
      panelView({
        role: 'teacher',
        fallback: 'STUDENT_THEN_SYSTEM',
        providers: [provider({ id: 'groq', label: 'Groq' })],
        selectedProvider: 'groq',
        models: [],
        staleModels,
        busy,
      });
    render(view(false));
    fixture.componentInstance.staleModelRemoved.subscribe(id => removed.push(id));

    button('Detalles').click();
    fixture.detectChanges();
    const remove = Array.from(
      host.querySelectorAll<HTMLButtonElement>('generic-drawer button'),
    ).find(b => b.textContent?.includes('Quitar del curso'))!;
    expect(
      Array.from(host.querySelectorAll('generic-drawer button')).some(b =>
        b.textContent?.includes('Quitar del catálogo'),
      ),
    ).toBe(false);
    remove.click();
    expect(removed).toEqual(['d-groq-1']);

    update(view(true));
    expect(
      Array.from(host.querySelectorAll<HTMLButtonElement>('generic-drawer button')).find(b =>
        b.textContent?.includes('Quitar del curso'),
      )!.disabled,
    ).toBe(true);
  });

  it('P6e: a disabled model whose provider is not listed keeps its own list and can be removed', () => {
    const removed: string[] = [];
    const staleModels = [
      { deploymentId: 'd-groq-1', modelId: 'llama-3', provider: 'groq', providerLabel: 'Groq' },
    ];
    render(
      panelView({
        role: 'teacher',
        fallback: 'STUDENT_THEN_SYSTEM',
        providers: [provider({ id: 'acme-1', label: 'Acme' })],
        selectedProvider: 'acme-1',
        models: [],
        staleModels,
      }),
    );
    fixture.componentInstance.staleModelRemoved.subscribe(id => removed.push(id));

    expect(host.querySelector('#student-keys-models-title')!.textContent).not.toContain('llama-3');
    const orphans = host.querySelector('.orphan-list')!;
    expect(orphans.textContent).toContain('llama-3');
    expect(orphans.textContent).toContain('Groq');
    expect(host.textContent).toContain('Modelos deshabilitados por la organización');
    button('Quitar del curso').click();
    expect(removed).toEqual(['d-groq-1']);
  });

  it('P6g: with the course keys off a disabled model stays in its provider list and removable', () => {
    const removed: string[] = [];
    const staleModels = [
      { deploymentId: 'd-groq-1', modelId: 'llama-3', provider: 'groq', providerLabel: 'Groq' },
    ];
    render(
      panelView({
        role: 'teacher',
        main: 'off',
        fallback: null,
        providers: [provider({ id: 'groq', label: 'Groq' })],
        selectedProvider: 'groq',
        models: [],
        staleModels,
      }),
    );
    fixture.componentInstance.staleModelRemoved.subscribe(id => removed.push(id));

    expect(host.querySelector('.orphan-list')).toBeNull();
    expect(host.querySelector('#student-keys-models-title')!.textContent).toContain('llama-3');
    button('Detalles').click();
    fixture.detectChanges();
    Array.from(host.querySelectorAll<HTMLButtonElement>('generic-drawer button'))
      .find(b => b.textContent?.includes('Quitar del curso'))!
      .click();
    expect(removed).toEqual(['d-groq-1']);
  });

  it('P6i: a failed removal shows its error inside the details drawer, not behind it', () => {
    const staleModels = [
      { deploymentId: 'd-groq-1', modelId: 'llama-3', provider: 'groq', providerLabel: 'Groq' },
    ];
    const view = (error: string | null): StudentKeysPanelView =>
      panelView({
        role: 'teacher',
        fallback: 'STUDENT_THEN_SYSTEM',
        providers: [provider({ id: 'groq', label: 'Groq' })],
        selectedProvider: 'groq',
        models: [],
        staleModels,
        error,
      });
    render(view(null));
    button('Detalles').click();
    fixture.detectChanges();

    const message = 'Dejá al menos un modelo habilitado o apagá las keys de alumnos del curso.';
    update(view(message));

    expect(host.querySelector('generic-drawer')!.textContent).toContain(message);
    const behind = Array.from(host.querySelectorAll('generic-callout')).filter(
      callout => !callout.closest('generic-drawer') && callout.textContent?.includes(message),
    );
    expect(behind.length).toBe(0);
  });

  it('P6h: the admin never sees the teacher list of disabled models', () => {
    const staleModels = [
      { deploymentId: 'd-groq-1', modelId: 'llama-3', provider: 'groq', providerLabel: 'Groq' },
    ];
    render(panelView({ staleModels }));
    expect(host.querySelector('.orphan-list')).toBeNull();
  });

  it('P6f: stale models are hidden when the organization locked the keys', () => {
    const staleModels = [
      { deploymentId: 'd-groq-1', modelId: 'llama-3', provider: 'groq', providerLabel: 'Groq' },
    ];
    render(
      panelView({
        role: 'teacher',
        main: 'lockedByOrg',
        notice: 'orgOff',
        fallback: null,
        staleModels,
      }),
    );
    expect(host.textContent).not.toContain('Modelos deshabilitados por la organización');
  });

  it('P6d: the probe mode is disabled for a model that is off', () => {
    render(panelView({ models: [model({ enabled: false, probeMode: 'MODELS' })] }));
    button('Detalles').click();
    fixture.detectChanges();

    const inputs = host.querySelectorAll<HTMLInputElement>(
      'generic-drawer generic-radio-group input',
    );
    expect(inputs.length).toBeGreaterThan(0);
    expect(Array.from(inputs).every(input => input.disabled)).toBe(true);
    expect(host.textContent).toContain('Habilitá el modelo para elegir cómo se prueba.');
  });

  it('P7: the "enabled only" filter hides disabled providers', () => {
    render(
      panelView({
        providers: [provider(), provider({ id: 'gemini', label: 'Gemini', enabled: false })],
      }),
    );
    expect(host.textContent).toContain('Gemini');

    button('Solo habilitados').click();
    fixture.detectChanges();

    expect(host.textContent).not.toContain('Gemini');
    expect(host.textContent).toContain('OpenAI');
  });

  it('P8: picking a provider emits providerSelected', () => {
    const emitted: string[] = [];
    render(panelView({ providers: [provider(), provider({ id: 'gemini', label: 'Gemini' })] }));
    fixture.componentInstance.providerSelected.subscribe(value => emitted.push(value));

    const buttons = host.querySelectorAll<HTMLElement>('.provider-cards generic-button');
    buttons[1].click();
    fixture.detectChanges();

    expect(emitted).toEqual(['gemini']);
  });

  it('P9: the provider switch emits the new state', () => {
    const emitted: { provider: string; enabled: boolean }[] = [];
    render(panelView({ providers: [provider({ enabled: false, modelsEnabled: 0 })] }));
    fixture.componentInstance.providerToggled.subscribe(value => emitted.push(value));

    const input = host.querySelector<HTMLInputElement>(
      'generic-section-card generic-switch input[role="switch"]',
    );
    input!.click();
    fixture.detectChanges();

    expect(emitted).toEqual([{ provider: 'openai', enabled: true }]);
  });

  it('P9b: the admin turns a provider with no organization models off and back on', () => {
    // The admin count only covers organization models: a provider the courses use can show 0 of 0.
    const emitted: { provider: string; enabled: boolean }[] = [];
    const courseOnly = (enabled: boolean): StudentKeysPanelView =>
      panelView({
        providers: [
          provider({ id: 'groq', label: 'Groq', enabled, modelsTotal: 0, modelsEnabled: 0 }),
        ],
        selectedProvider: 'groq',
        models: [],
      });
    const providerSwitch = (): HTMLInputElement =>
      host.querySelector<HTMLInputElement>(
        'generic-section-card generic-switch input[role="switch"]',
      )!;
    render(courseOnly(true));
    fixture.componentInstance.providerToggled.subscribe(value => emitted.push(value));

    expect(providerSwitch().disabled).toBe(false);
    providerSwitch().click();
    fixture.detectChanges();
    update(courseOnly(false));

    expect(providerSwitch().disabled).toBe(false);
    expect(host.textContent).not.toContain('Agregá un modelo a este proveedor para habilitarlo.');
    providerSwitch().click();
    fixture.detectChanges();

    expect(emitted).toEqual([
      { provider: 'groq', enabled: false },
      { provider: 'groq', enabled: true },
    ]);
  });

  it('P10: list and cards show the same data, and the view is remembered', () => {
    render(panelView({ providers: [provider()], models: [model()] }));
    expect(host.querySelector('generic-table')).not.toBeNull();
    expect(host.textContent).toContain('Detalles');

    const toggle = fixture.debugElement.queryAll(By.directive(GenericViewToggle)).at(-1)!
      .componentInstance as GenericViewToggle;
    toggle.mode.set('cards');
    fixture.detectChanges();

    expect(host.querySelectorAll('ul.cards:not(.provider-cards) > li').length).toBe(1);
    expect(host.textContent).toContain('gpt-4.1');
    expect(localStorage.getItem('tpi.view.student-keys.admin')).toBe('cards');

    fixture.destroy();
    render(panelView({ providers: [provider()], models: [model()] }));
    expect(host.querySelectorAll('ul.cards:not(.provider-cards) > li').length).toBe(1);
  });

  it('P11: search filters the models and "clear search" brings them back', () => {
    render(panelView({ models: [model(), model({ deploymentId: 'd2', modelId: 'gemini-pro' })] }));

    typeIn(host.querySelector<HTMLInputElement>('generic-search-field input')!, 'zzz');
    expect(host.textContent).toContain('Ningún modelo coincide con "zzz"');

    button('Limpiar búsqueda').click();
    fixture.detectChanges();

    expect(host.textContent).toContain('gpt-4.1');
    expect(host.textContent).toContain('gemini-pro');
  });

  it('P12: a model that needs acceptance has its switch blocked, with the reason', () => {
    render(
      panelView({
        models: [
          model({
            retentionClass: 'OWNER_VISIBLE_POSSIBLE',
            accepted: false,
            needsAcceptance: true,
          }),
        ],
      }),
    );

    const rowSwitch = host.querySelector<HTMLInputElement>(
      'generic-table generic-switch input[role="switch"]',
    );
    expect(rowSwitch!.disabled).toBe(true);
    const tooltip = fixture.debugElement
      .queryAll(By.directive(GenericTooltip))
      .map(debug => (debug.componentInstance as GenericTooltip).text())
      .find(text => text.includes('Aceptá la retención'));
    expect(tooltip).toBeDefined();
  });

  it('P13: the last enabled model of the course cannot be turned off', () => {
    render(
      panelView({
        role: 'teacher',
        fallback: 'STUDENT_THEN_SYSTEM',
        models: [model({ lastEnabled: true, position: 1 })],
      }),
    );

    const rowSwitch = host.querySelector<HTMLInputElement>(
      'generic-table generic-switch input[role="switch"]',
    );
    expect(rowSwitch!.disabled).toBe(true);
    const tooltip = fixture.debugElement
      .queryAll(By.directive(GenericTooltip))
      .map(debug => (debug.componentInstance as GenericTooltip).text())
      .find(text => text.includes('Dejá al menos un modelo'));
    expect(tooltip).toBeDefined();
  });

  it('P14: a teacher moves a model up or down; the admin has no reorder controls', () => {
    const emitted: { deploymentId: string; direction: number }[] = [];
    render(
      panelView({
        role: 'teacher',
        fallback: 'STUDENT_THEN_SYSTEM',
        models: [
          model({ deploymentId: 'd1', modelId: 'first', position: 1 }),
          model({ deploymentId: 'd2', modelId: 'second', position: 2 }),
        ],
      }),
    );
    fixture.componentInstance.modelMoved.subscribe(value => emitted.push(value));

    host.querySelector<HTMLButtonElement>('button[aria-label="Subir second"]')!.click();
    fixture.detectChanges();

    expect(emitted).toEqual([{ deploymentId: 'd2', direction: -1 }]);

    render(panelView({ models: [model()] }));
    expect(host.querySelector('button[aria-label^="Subir"]')).toBeNull();
  });

  it('P15: the detail drawer edits acceptance and probe as admin, and reads only as teacher', () => {
    const accepted: { deploymentId: string; accepted: boolean }[] = [];
    const probes: { deploymentId: string; probeMode: string }[] = [];
    render(
      panelView({
        models: [
          model({
            retentionClass: 'OWNER_VISIBLE_POSSIBLE',
            accepted: false,
            probeMode: 'MODELS',
          }),
        ],
      }),
    );
    fixture.componentInstance.acceptanceChanged.subscribe(value => accepted.push(value));
    fixture.componentInstance.probeChanged.subscribe(value => probes.push(value));

    button('Detalles').click();
    fixture.detectChanges();

    expect(host.textContent).toContain('Retención del proveedor');
    expect(host.querySelector('generic-drawer generic-checkbox')).not.toBeNull();

    host.querySelector<HTMLInputElement>('generic-drawer generic-checkbox input')!.click();
    fixture.detectChanges();
    expect(accepted).toEqual([{ deploymentId: 'd-openai-1', accepted: true }]);

    const chat = Array.from(
      host.querySelectorAll<HTMLInputElement>('generic-drawer generic-radio-group input'),
    ).find(input => input.value === 'CHAT_1_TOKEN');
    chat!.click();
    fixture.detectChanges();
    expect(probes).toEqual([{ deploymentId: 'd-openai-1', probeMode: 'CHAT_1_TOKEN' }]);

    fixture.destroy();
    render(
      panelView({
        role: 'teacher',
        fallback: 'STUDENT_THEN_SYSTEM',
        models: [
          model({
            retentionClass: 'OWNER_VISIBLE_POSSIBLE',
            accepted: true,
            probeMode: null,
            position: 1,
          }),
        ],
      }),
    );
    button('Detalles').click();
    fixture.detectChanges();
    expect(host.textContent).toContain('La aceptó el administrador de la organización');
    expect(host.querySelector('generic-drawer generic-checkbox')).toBeNull();
    expect(host.querySelector('generic-drawer generic-radio-group')).toBeNull();
  });

  it('P16: adding a Codex model validates locally, detects duplicates and shows the server error', () => {
    const added: string[] = [];
    render(
      panelView({
        providers: [
          provider({ id: 'chatgpt-codex', label: 'ChatGPT Codex', auth: 'chatgptAccount' }),
        ],
        selectedProvider: 'chatgpt-codex',
        models: [model({ deploymentId: 'codex-1', modelId: 'gpt-5.6-luna' })],
      }),
    );
    fixture.componentInstance.catalogAdd.subscribe(value => added.push(value));

    button('Agregar modelo').click();
    fixture.detectChanges();
    const input = host.querySelector<HTMLInputElement>('generic-drawer generic-input input')!;

    typeIn(input, 'bad id!');
    button('Agregar al catálogo').click();
    fixture.detectChanges();
    expect(host.textContent).toContain('El id no es válido');

    typeIn(input, 'gpt-5.6-luna');
    button('Agregar al catálogo').click();
    fixture.detectChanges();
    expect(host.textContent).toContain('ya está en el catálogo');

    typeIn(input, 'gpt-5.6-sol');
    button('Agregar al catálogo').click();
    fixture.detectChanges();
    expect(added).toEqual(['gpt-5.6-sol']);

    update(
      panelView({
        providers: [
          provider({ id: 'chatgpt-codex', label: 'ChatGPT Codex', auth: 'chatgptAccount' }),
        ],
        selectedProvider: 'chatgpt-codex',
        models: [model({ deploymentId: 'codex-1', modelId: 'gpt-5.6-luna' })],
        addError: 'El catálogo rechazó el pedido.',
      }),
    );
    expect(host.textContent).toContain('El catálogo rechazó el pedido.');
  });

  it('P17: removal opens and cancels the confirmation, restores focus and refreshes the list', async () => {
    mockOverlayLayout();
    const removed: string[] = [];
    const codexView = (models: StudentKeysModelView[]): StudentKeysPanelView =>
      panelView({
        providers: [
          provider({ id: 'chatgpt-codex', label: 'ChatGPT Codex', auth: 'chatgptAccount' }),
        ],
        selectedProvider: 'chatgpt-codex',
        models,
      });
    render(codexView([model({ deploymentId: 'codex-1', modelId: 'gpt-5.6-luna' })]));
    document.body.appendChild(host);
    fixture.componentInstance.catalogRemove.subscribe(value => removed.push(value));

    const details = button('Detalles');
    details.focus();
    details.click();
    await settle(fixture);
    expect(
      host.querySelector('generic-drawer [role="dialog"]')?.contains(document.activeElement),
    ).toBe(true);

    const removeButton = button('Quitar del catálogo');
    removeButton.focus();
    removeButton.click();
    await settle(fixture);
    expect(host.querySelector('generic-confirm-modal')).not.toBeNull();
    expect(host.textContent).toContain('¿Quitar gpt-5.6-luna del catálogo?');

    const modalButtons = (): HTMLButtonElement[] =>
      Array.from(host.querySelectorAll<HTMLButtonElement>('generic-confirm-modal button'));
    modalButtons()
      .find(candidate => (candidate.textContent ?? '').trim() === 'Cancelar')!
      .click();
    await settle(fixture);
    expect(host.querySelector('generic-confirm-modal .overlay')).toBeNull();
    expect(document.activeElement).toBe(removeButton);

    press('Escape');
    await settle(fixture);
    expect(host.querySelector('generic-drawer')).toBeNull();
    expect(document.activeElement).toBe(details);

    details.click();
    await settle(fixture);
    button('Quitar del catálogo').click();
    await settle(fixture);
    modalButtons()
      .find(candidate => (candidate.textContent ?? '').trim() === 'Quitar')!
      .click();
    await settle(fixture);
    expect(removed).toEqual(['codex-1']);
    expect(host.querySelector('generic-confirm-modal .overlay')).toBeNull();

    update(codexView([]));
    await settle(fixture);
    expect(host.querySelector('generic-drawer')).toBeNull();
    expect(document.activeElement?.id).toBe('student-keys-models-title');
  });

  it('P19: while a save is pending the fallback, provider, filter and search controls are disabled', () => {
    const teacherView = (busy: boolean): StudentKeysPanelView =>
      panelView({
        role: 'teacher',
        fallback: 'STUDENT_THEN_SYSTEM',
        providers: [provider(), provider({ id: 'gemini', label: 'Gemini' })],
        models: [model()],
        busy,
      });
    render(teacherView(false));
    update(teacherView(true));

    const fallbackRadios = Array.from(
      host.querySelectorAll<HTMLInputElement>('.fallback generic-radio-group input'),
    );
    expect(fallbackRadios.length).toBe(2);
    expect(fallbackRadios.every(input => input.disabled)).toBe(true);
    expect(
      Array.from(host.querySelectorAll<HTMLInputElement>('generic-option-cards input')).every(
        input => input.getAttribute('aria-disabled') === 'true',
      ),
    ).toBe(true);
    expect(
      Array.from(host.querySelectorAll<HTMLButtonElement>('generic-segmented button')).every(
        candidate => candidate.disabled,
      ),
    ).toBe(true);
    expect(host.querySelector<HTMLInputElement>('generic-search-field input')!.disabled).toBe(true);
  });

  it('P19b: a pending save disables the catalog add, remove and confirmation controls', () => {
    const codexView = (busy: boolean): StudentKeysPanelView =>
      panelView({
        providers: [
          provider({ id: 'chatgpt-codex', label: 'ChatGPT Codex', auth: 'chatgptAccount' }),
        ],
        selectedProvider: 'chatgpt-codex',
        models: [model({ deploymentId: 'codex-1', modelId: 'gpt-5.6-luna' })],
        busy,
      });
    render(codexView(false));
    button('Detalles').click();
    fixture.detectChanges();
    button('Quitar del catálogo').click();
    fixture.detectChanges();

    update(codexView(true));

    expect(button('Agregar modelo').disabled).toBe(true);
    expect(button('Quitar del catálogo').disabled).toBe(true);
    const confirm = Array.from(
      host.querySelectorAll<HTMLButtonElement>('generic-confirm-modal button'),
    ).find(candidate => (candidate.textContent ?? '').trim() === 'Quitar');
    const cancel = Array.from(
      host.querySelectorAll<HTMLButtonElement>('generic-confirm-modal button'),
    ).find(candidate => (candidate.textContent ?? '').trim() === 'Cancelar');
    expect(confirm!.disabled).toBe(true);
    expect(cancel!.disabled).toBe(true);
  });

  it('P19c: a pending save blocks details, clear search, the view toggle and the pager', () => {
    const many = (): StudentKeysModelView[] =>
      Array.from({ length: 11 }, (_, index) =>
        model({ deploymentId: `d-${index}`, modelId: `gpt-5.${index}` }),
      );
    const view = (busy: boolean): StudentKeysPanelView => panelView({ models: many(), busy });
    const cardsToggle = (): HTMLButtonElement =>
      Array.from(
        host.querySelectorAll<HTMLButtonElement>('.view-mode generic-view-toggle button'),
      ).find(candidate => (candidate.textContent ?? '').includes('Tarjetas'))!;
    const nextPage = (): HTMLButtonElement =>
      host.querySelector<HTMLButtonElement>(
        'generic-pagination button[aria-label="Página siguiente"]',
      )!;

    render(view(false));
    typeIn(host.querySelector<HTMLInputElement>('generic-search-field input')!, 'zzz');
    expect(button('Limpiar búsqueda').disabled).toBe(false);

    update(view(true));
    expect(button('Limpiar búsqueda').disabled).toBe(true);
    button('Limpiar búsqueda').click();
    fixture.detectChanges();
    expect(host.textContent).toContain('Ningún modelo coincide con "zzz"');

    update(view(false));
    button('Limpiar búsqueda').click();
    fixture.detectChanges();
    expect(host.querySelectorAll('generic-table tbody tr').length).toBe(10);

    update(view(true));
    expect(button('Detalles').disabled).toBe(true);
    button('Detalles').click();
    fixture.detectChanges();
    expect(host.querySelector('generic-drawer')).toBeNull();

    const viewMode = host.querySelector('.view-mode')!;
    expect(viewMode.hasAttribute('inert')).toBe(true);
    cardsToggle().click();
    fixture.detectChanges();
    expect(host.querySelector('generic-table')).not.toBeNull();
    expect(host.querySelector('ul.cards:not(.provider-cards)')).toBeNull();

    const pagination = host.querySelector('.pagination')!;
    expect(pagination.hasAttribute('inert')).toBe(true);
    nextPage().click();
    fixture.detectChanges();
    expect(host.querySelectorAll('generic-table tbody tr').length).toBe(10);

    update(view(false));
    expect(button('Detalles').disabled).toBe(false);
    expect(host.querySelector('.view-mode')!.hasAttribute('inert')).toBe(false);
    expect(host.querySelector('.pagination')!.hasAttribute('inert')).toBe(false);

    // A fresh panel, so the toggle starts in the remembered list mode and every control works.
    fixture.destroy();
    render(view(false));
    cardsToggle().click();
    fixture.detectChanges();
    expect(host.querySelectorAll('ul.cards:not(.provider-cards) > li').length).toBe(10);

    nextPage().click();
    fixture.detectChanges();
    expect(host.querySelectorAll('ul.cards:not(.provider-cards) > li').length).toBe(1);

    button('Detalles').click();
    fixture.detectChanges();
    expect(host.querySelector('generic-drawer')).not.toBeNull();
  });

  it('P20: deleting the last model of the last page clamps the list and cards views', () => {
    const eleven = (): StudentKeysModelView[] =>
      Array.from({ length: 11 }, (_, index) =>
        model({ deploymentId: `codex-${index}`, modelId: `gpt-5.${index}` }),
      );
    const codexView = (models: StudentKeysModelView[]): StudentKeysPanelView =>
      panelView({
        providers: [
          provider({ id: 'chatgpt-codex', label: 'ChatGPT Codex', auth: 'chatgptAccount' }),
        ],
        selectedProvider: 'chatgpt-codex',
        models,
      });
    const nextPage = (): void => {
      host
        .querySelector<HTMLButtonElement>(
          'generic-pagination button[aria-label="Página siguiente"]',
        )!
        .click();
      fixture.detectChanges();
    };

    render(codexView(eleven()));
    document.body.appendChild(host);
    nextPage();
    expect(host.querySelectorAll('generic-table tbody tr').length).toBe(1);
    expect(document.activeElement?.id).toBe('student-keys-models-title');

    update(codexView(eleven().slice(0, 10)));
    fixture.detectChanges();
    expect(host.querySelectorAll('generic-table tbody tr').length).toBe(10);

    const toggle = fixture.debugElement.queryAll(By.directive(GenericViewToggle)).at(-1)!
      .componentInstance as GenericViewToggle;
    update(codexView(eleven()));
    toggle.mode.set('cards');
    fixture.detectChanges();
    nextPage();
    expect(host.querySelectorAll('ul.cards:not(.provider-cards) > li').length).toBe(1);

    update(codexView(eleven().slice(0, 10)));
    fixture.detectChanges();
    expect(host.querySelectorAll('ul.cards:not(.provider-cards) > li').length).toBe(10);
  });

  it('P21: the pager takes every label from the dictionary', () => {
    render(
      panelView({
        providers: [
          provider({ id: 'chatgpt-codex', label: 'ChatGPT Codex', auth: 'chatgptAccount' }),
        ],
        selectedProvider: 'chatgpt-codex',
        models: Array.from({ length: 11 }, (_, index) =>
          model({ deploymentId: `codex-${index}`, modelId: `gpt-5.${index}` }),
        ),
      }),
    );

    const pager = fixture.debugElement.query(By.directive(GenericPagination))
      .componentInstance as GenericPagination;
    expect(pager.customPageSizeOptionLabel()).toBe('Otro…');
    expect(pager.customPageSizeLabel()).toBe('Cantidad por página');
    expect(pager.customPageSizeInvalidLabel()).toBe('Ingresá un número entero entre 1 y 100.');
    expect(pager.decreaseSizeLabel()).toBe('Menos por página');
    expect(pager.increaseSizeLabel()).toBe('Más por página');
  });

  it('P18: a failure shows the danger callout and retry emits', () => {
    let retried = 0;
    render(panelView({ error: 'No pudimos guardar los cambios.' }));
    fixture.componentInstance.retry.subscribe(() => (retried += 1));

    expect(host.textContent).toContain('No pudimos guardar los cambios.');
    button('Reintentar').click();

    expect(retried).toBe(1);
  });

  it('never shows the word BYOK', () => {
    render(
      panelView({
        providers: [provider(), provider({ id: 'chatgpt-codex', label: 'Codex' })],
        models: [model()],
      }),
    );

    expect(host.textContent).not.toContain('BYOK');
    update(
      panelView({
        providers: [provider(), provider({ id: 'chatgpt-codex', label: 'Codex' })],
        selectedProvider: 'chatgpt-codex',
        models: [model()],
      }),
    );
    expect(host.textContent).not.toContain('BYOK');
  });

  describe('catalog without credential', () => {
    const catalog = (overrides: Partial<StudentKeysCatalogView> = {}): StudentKeysCatalogView => ({
      canAdd: true,
      known: [{ knownId: 'groq', label: 'Groq', baseUrl: 'https://api.groq.com/openai/v1' }],
      providers: [
        {
          id: 'p-org',
          provider: 'acme-1',
          label: 'Acme',
          baseUrl: 'https://llm.acme.test/v1',
          models: 2,
          scope: 'ORGANIZATION',
          removable: true,
        },
        {
          id: 'p-course',
          provider: 'beta-1',
          label: 'Beta',
          baseUrl: 'https://llm.beta.test/v1',
          models: 0,
          scope: 'COURSE',
          removable: false,
        },
      ],
      ...overrides,
    });

    function kit<T>(type: Type<T>): T {
      return fixture.debugElement.query(By.directive(type)).componentInstance as T;
    }

    function open(label: string): void {
      button(label).click();
      fixture.detectChanges();
    }

    function drawerInputs(): HTMLInputElement[] {
      return Array.from(
        host.querySelectorAll<HTMLInputElement>('generic-drawer generic-input input'),
      );
    }

    const catalogAdmin = (overrides: Partial<StudentKeysPanelView> = {}): StudentKeysPanelView =>
      panelView({
        catalog: catalog(),
        providers: [provider({ id: 'acme-1', label: 'Acme' })],
        selectedProvider: 'acme-1',
        ...overrides,
      });

    it('lists each provider once and offers Quitar inside the selected one only where removable', () => {
      render(panelView({ catalog: catalog(), teachersCanAdd: false }));
      const section = host.querySelector('.catalog')!;
      expect(section.textContent).not.toContain('Acme');
      expect(section.textContent).not.toContain('Beta');

      const quitar = (): HTMLButtonElement[] =>
        Array.from(
          host.querySelectorAll<HTMLButtonElement>('#student-keys-models-title button'),
        ).filter(b => b.textContent?.includes('Quitar del catálogo'));
      update(catalogAdmin());
      expect(quitar().length).toBe(1);
      update(
        catalogAdmin({
          providers: [provider({ id: 'beta-1', label: 'Beta' })],
          selectedProvider: 'beta-1',
        }),
      );
      expect(quitar().length).toBe(0);
    });

    it('hides the add buttons when the role cannot add and tells the teacher why', () => {
      render(
        panelView({
          role: 'teacher',
          fallback: 'STUDENT_THEN_SYSTEM',
          catalog: catalog({ canAdd: false }),
        }),
      );

      expect(buttons('Agregar proveedor').length).toBe(0);
      expect(buttons('Agregar modelo').length).toBe(0);
      expect(host.textContent).toContain('no permite que los profesores agreguen');
    });

    it('shows the teachers switch to the admin only and emits its value', () => {
      const emitted: boolean[] = [];
      render(panelView({ catalog: catalog(), teachersCanAdd: false }));
      fixture.componentInstance.teachersCanAddChanged.subscribe(v => emitted.push(v));

      expect(switchInputs('.catalog').length).toBe(1);
      switchInputs('.catalog')[0].click();
      fixture.detectChanges();
      expect(emitted).toEqual([true]);

      render(panelView({ role: 'teacher', fallback: 'STUDENT_THEN_SYSTEM', catalog: catalog() }));
      expect(switchInputs('.catalog').length).toBe(0);
    });

    it('adds a known provider with only its id', () => {
      const drafts: StudentKeysProviderDraft[] = [];
      render(panelView({ catalog: catalog() }));
      fixture.componentInstance.catalogProviderAdded.subscribe(d => drafts.push(d));
      open('Agregar proveedor');
      Array.from(host.querySelectorAll<HTMLButtonElement>('generic-drawer button'))
        .filter(b => b.textContent?.includes('Agregar proveedor'))
        .pop()!
        .click();
      fixture.detectChanges();
      expect(drafts).toEqual([]);
      expect(host.textContent).toContain('Elegí un proveedor');

      kit(GenericRadioGroup).value.set('groq');
      fixture.detectChanges();
      Array.from(
        host.querySelectorAll<HTMLButtonElement>(
          'generic-drawer footer button, generic-drawer button',
        ),
      )
        .filter(b => b.textContent?.includes('Agregar proveedor'))
        .pop()!
        .click();
      expect(drafts).toEqual([{ knownId: 'groq' }]);
    });

    it('validates name and https url of another provider, then emits both', () => {
      const drafts: StudentKeysProviderDraft[] = [];
      render(panelView({ catalog: catalog() }));
      fixture.componentInstance.catalogProviderAdded.subscribe(d => drafts.push(d));
      open('Agregar proveedor');
      kit(GenericRadioGroup).value.set('__other__');
      fixture.detectChanges();
      expect(host.textContent).toContain(
        'Solo se aceptan endpoints compatibles con OpenAI, por https.',
      );

      const submit = (): void =>
        Array.from(host.querySelectorAll<HTMLButtonElement>('generic-drawer button'))
          .filter(b => b.textContent?.includes('Agregar proveedor'))
          .pop()!
          .click();
      submit();
      fixture.detectChanges();
      expect(drafts).toEqual([]);
      expect(host.textContent).toContain('Escribí un nombre');
      expect(host.textContent).toContain('debe empezar con https://');

      const [label, url] = drawerInputs();
      typeIn(label, 'Acme');
      typeIn(url, 'http://llm.acme.test/v1');
      submit();
      expect(drafts).toEqual([]);

      typeIn(url, ' https://llm.acme.test/v1 ');
      submit();
      expect(drafts).toEqual([{ label: 'Acme', baseUrl: 'https://llm.acme.test/v1' }]);
    });

    it('validates the model id before sending anything', () => {
      const drafts: StudentKeysModelDraft[] = [];
      render(catalogAdmin());
      fixture.componentInstance.catalogModelAdded.subscribe(d => drafts.push(d));
      open('Agregar modelo');
      expect(fixture.debugElement.query(By.directive(GenericSelect))).toBeNull();

      const submit = (): void =>
        Array.from(host.querySelectorAll<HTMLButtonElement>('generic-drawer button'))
          .filter(b => b.textContent?.includes('Agregar modelo'))
          .pop()!
          .click();
      typeIn(drawerInputs()[0], 'bad id!');
      submit();
      fixture.detectChanges();
      expect(drafts).toEqual([]);
      expect(host.textContent).toContain('El id no es válido');

      typeIn(drawerInputs()[0], 'm-1');
      submit();
      expect(drafts).toEqual([{ provider: 'acme-1', modelId: 'm-1', acceptRetention: false }]);
    });

    it('sends the provider it was opened from and the retention accepted', () => {
      const drafts: StudentKeysModelDraft[] = [];
      render(catalogAdmin());
      fixture.componentInstance.catalogModelAdded.subscribe(d => drafts.push(d));
      open('Agregar modelo');
      expect(host.textContent).toContain('Acepto la retención y habilito el modelo');
      kit(GenericCheckbox).checked.set(true);
      typeIn(drawerInputs()[0], 'm-1');

      Array.from(host.querySelectorAll<HTMLButtonElement>('generic-drawer button'))
        .filter(b => b.textContent?.includes('Agregar modelo'))
        .pop()!
        .click();

      expect(drafts).toEqual([{ provider: 'acme-1', modelId: 'm-1', acceptRetention: true }]);
    });

    it('sends a Codex model through the existing catalog add', () => {
      const codex: string[] = [];
      render(
        panelView({
          catalog: catalog(),
          providers: [
            provider({ id: 'chatgpt-codex', label: 'ChatGPT Codex', auth: 'chatgptAccount' }),
          ],
          selectedProvider: 'chatgpt-codex',
        }),
      );
      fixture.componentInstance.catalogAdd.subscribe(v => codex.push(v));
      open('Agregar modelo');
      expect(fixture.debugElement.query(By.directive(GenericSelect))).toBeNull();
      expect(host.textContent).not.toContain('Acepto la retención y habilito el modelo');
      typeIn(drawerInputs()[0], 'gpt-5.6-sol');
      button('Agregar al catálogo').click();

      expect(codex).toEqual(['gpt-5.6-sol']);
    });

    it('asks before removing a provider and emits its id', async () => {
      const removed: string[] = [];
      render(catalogAdmin());
      fixture.componentInstance.catalogProviderRemoved.subscribe(v => removed.push(v));

      button('Quitar').click();
      await settle(fixture);
      expect(removed).toEqual([]);
      Array.from(host.querySelectorAll<HTMLButtonElement>('generic-confirm-modal button'))
        .find(candidate => (candidate.textContent ?? '').trim() === 'Quitar del catálogo')!
        .click();
      await settle(fixture);

      expect(removed).toEqual(['p-org']);
    });

    describe('teacher with the course policy off or removals', () => {
      const teacher = (overrides: Partial<StudentKeysPanelView> = {}): StudentKeysPanelView =>
        panelView({
          role: 'teacher',
          providers: [provider({ id: 'acme-1', label: 'Acme' })],
          selectedProvider: 'acme-1',
          ...overrides,
        });

      it('M3a: the provider switch waits for a first model and is hidden with no provider', () => {
        const empty = provider({
          id: 'acme-1',
          label: 'Acme',
          enabled: false,
          modelsTotal: 0,
          modelsEnabled: 0,
        });
        render(
          teacher({
            main: 'off',
            notice: 'off',
            providers: [empty],
            models: [],
            catalog: catalog(),
          }),
        );

        const card = host.querySelector('#student-keys-models-title')!;
        const toggle = card.querySelector<HTMLInputElement>('generic-switch input[role="switch"]')!;
        expect(toggle.disabled).toBe(true);
        expect(card.textContent).toContain('Agregá un modelo a este proveedor para habilitarlo.');
        expect(
          Array.from(card.querySelectorAll<HTMLButtonElement>('button')).some(b =>
            b.textContent?.includes('Agregar modelo'),
          ),
        ).toBe(true);

        update(
          teacher({
            main: 'off',
            notice: 'off',
            providers: [],
            selectedProvider: null,
            models: [],
            catalog: catalog(),
          }),
        );
        expect(
          host.querySelector('#student-keys-models-title generic-switch input[role="switch"]'),
        ).toBeNull();
      });

      it('M3: with the course off and no models, the teacher adds the first model of a catalog provider', () => {
        const models: StudentKeysModelDraft[] = [];
        render(
          teacher({
            main: 'off',
            notice: 'off',
            providers: [
              provider({
                id: 'acme-1',
                label: 'Acme',
                enabled: false,
                modelsTotal: 0,
                modelsEnabled: 0,
              }),
            ],
            models: [],
            catalog: catalog(),
          }),
        );
        fixture.componentInstance.catalogModelAdded.subscribe(d => models.push(d));

        const toolbar = host.querySelector('#student-keys-models-title')!;
        Array.from(toolbar.querySelectorAll<HTMLButtonElement>('button'))
          .find(b => b.textContent?.includes('Agregar modelo'))!
          .click();
        fixture.detectChanges();
        typeIn(drawerInputs()[0], 'm-1');
        kit(GenericCheckbox).checked.set(true);
        fixture.detectChanges();
        Array.from(host.querySelectorAll<HTMLButtonElement>('generic-drawer button'))
          .filter(b => b.textContent?.includes('Agregar modelo'))
          .pop()!
          .click();

        expect(models).toEqual([{ provider: 'acme-1', modelId: 'm-1', acceptRetention: true }]);
      });

      it('M3b: with the course off and no models, the teacher can still add a provider', () => {
        const drafts: StudentKeysProviderDraft[] = [];
        render(
          teacher({ main: 'off', notice: 'off', providers: [], models: [], catalog: catalog() }),
        );
        fixture.componentInstance.catalogProviderAdded.subscribe(d => drafts.push(d));

        expect(host.querySelector('.catalog')).not.toBeNull();
        open('Agregar proveedor');
        kit(GenericRadioGroup).value.set('groq');
        fixture.detectChanges();
        Array.from(host.querySelectorAll<HTMLButtonElement>('generic-drawer button'))
          .filter(b => b.textContent?.includes('Agregar proveedor'))
          .pop()!
          .click();

        expect(drafts).toEqual([{ knownId: 'groq' }]);
      });

      it('M3: the catalog stays visible with the course off, and nothing shows when it is locked', () => {
        render(teacher({ main: 'off', notice: 'off', models: [], catalog: catalog() }));
        expect(host.querySelector('.catalog')?.textContent).toContain('Agregar proveedor');

        for (const main of ['lockedByAgent', 'lockedByOrg'] as const) {
          update(teacher({ main, notice: 'agentOff', models: [], catalog: catalog() }));
          expect(host.querySelector('.catalog')).toBeNull();
        }
      });

      it('M4: shows Quitar in the details of an own model even with canAdd off, and not for an organization one', async () => {
        const removed: string[] = [];
        const view = (removable: boolean): StudentKeysPanelView =>
          teacher({
            catalog: catalog({ canAdd: false }),
            models: [model({ deploymentId: 'd-own', modelId: 'mine', removable })],
          });
        render(view(true));
        document.body.appendChild(host);
        fixture.componentInstance.catalogRemove.subscribe(v => removed.push(v));

        button('Detalles').click();
        await settle(fixture);
        const footer = (): HTMLElement | null => host.querySelector('generic-drawer .detail-foot');
        expect(footer()?.textContent).toContain('Quitar');
        footer()!.querySelector('button')!.click();
        await settle(fixture);
        Array.from(host.querySelectorAll<HTMLButtonElement>('generic-confirm-modal button'))
          .find(candidate => !(candidate.textContent ?? '').includes('Cancelar'))!
          .click();
        await settle(fixture);
        expect(removed).toEqual(['d-own']);

        update(view(false));
        button('Detalles').click();
        await settle(fixture);
        expect(footer()).toBeNull();
        host.remove();
      });

      it('m1: a failed removal shows its error once, in the panel, with no drawer open', () => {
        render(teacher({ catalog: catalog(), error: 'No se pudo quitar el proveedor' }));

        expect(host.querySelector('generic-drawer')).toBeNull();
        expect(host.textContent?.split('No se pudo quitar el proveedor').length).toBe(2);
      });
    });

    describe('E2E findings', () => {
      const submitIn = (label: string): void =>
        Array.from(host.querySelectorAll<HTMLButtonElement>('generic-drawer button'))
          .filter(b => b.textContent?.includes(label))
          .pop()!
          .click();

      it('F1: a model id may have / between segments, but not // nor edges', () => {
        const drafts: StudentKeysModelDraft[] = [];
        render(catalogAdmin());
        fixture.componentInstance.catalogModelAdded.subscribe(d => drafts.push(d));
        open('Agregar modelo');
        expect(host.textContent).toContain('Letras, números y . _ : - / (hasta 160)');

        for (const bad of ['a//b', 'a/', '/a', '.a']) {
          typeIn(drawerInputs()[0], bad);
          submitIn('Agregar modelo');
          fixture.detectChanges();
          expect(drafts).toEqual([]);
          expect(host.textContent).toContain('El id no es válido');
        }
        typeIn(drawerInputs()[0], 'accounts/fireworks/models/x');
        submitIn('Agregar modelo');
        expect(drafts.map(d => d.modelId)).toEqual(['accounts/fireworks/models/x']);
      });

      it('F3: a stale server error disappears when the user edits or retries', () => {
        render(panelView({ catalog: catalog() }));
        open('Agregar proveedor');
        kit(GenericRadioGroup).value.set('__other__');
        fixture.detectChanges();
        update(panelView({ catalog: catalog(), addError: 'Host en uso' }));
        expect(host.textContent).toContain('Host en uso');

        const [label, url] = drawerInputs();
        typeIn(label, 'Acme');
        expect(host.textContent).not.toContain('Host en uso');

        update(panelView({ catalog: catalog(), addError: null }));
        update(panelView({ catalog: catalog(), addError: 'Host en uso' }));
        expect(host.textContent).toContain('Host en uso');
        typeIn(url, 'http://x');
        submitIn('Agregar proveedor');
        fixture.detectChanges();
        expect(host.textContent).not.toContain('Host en uso');
        expect(host.textContent).toContain('debe empezar con https://');
      });

      it('F4: a catalog provider has its own text and an "Agregar modelo" with it preselected', () => {
        const drafts: StudentKeysModelDraft[] = [];
        render(catalogAdmin());
        fixture.componentInstance.catalogModelAdded.subscribe(d => drafts.push(d));
        const models = host.querySelector('#student-keys-models-title')!;

        expect(models.textContent).toContain('Modelos de Acme en el catálogo de la organización.');
        const add = Array.from(models.querySelectorAll('button')).find(b =>
          b.textContent?.includes('Agregar modelo'),
        )!;
        add.click();
        fixture.detectChanges();
        expect(host.querySelector('generic-drawer')!.textContent).toContain('Acme');
        typeIn(drawerInputs()[0], 'm-1');
        submitIn('Agregar modelo');
        expect(drafts[0].provider).toBe('acme-1');
      });

      it('F5: the catalog header does not repeat the providers listed below', () => {
        render(catalogAdmin());

        expect(host.querySelectorAll('.catalog li').length).toBe(0);
      });

      it('S1: each provider says its scope only when the panel knows it', () => {
        const scopes = (): string[] =>
          Array.from(host.querySelectorAll('.provider-cards li')).map(card =>
            (card.querySelector('.title-with-scope generic-badge')?.textContent ?? '-').trim(),
          );
        render(
          catalogAdmin({
            providers: [
              provider({ id: 'acme-1', label: 'Acme' }),
              provider({ id: 'beta-1', label: 'Beta' }),
              provider({ id: 'chatgpt-codex', label: 'ChatGPT Codex', auth: 'chatgptAccount' }),
              provider({ id: 'unknown-1', label: 'Otro' }),
            ],
          }),
        );

        expect(scopes()).toEqual(['Organización', 'Curso', 'Organización', '-']);
      });

      it('S1b: a provider in both scopes shows both tags and removes its removable course row', async () => {
        const removed: string[] = [];
        const both = catalog({
          providers: [
            {
              id: 'p-org',
              provider: 'groq',
              label: 'Groq',
              baseUrl: 'https://api.groq.com/openai/v1',
              models: 1,
              scope: 'ORGANIZATION',
              removable: false,
            },
            {
              id: 'p-course',
              provider: 'groq',
              label: 'Groq',
              baseUrl: 'https://api.groq.com/openai/v1',
              models: 1,
              scope: 'COURSE',
              removable: true,
            },
          ],
        });
        render(
          panelView({
            role: 'teacher',
            fallback: 'STUDENT_THEN_SYSTEM',
            catalog: both,
            providers: [provider({ id: 'groq', label: 'Groq' })],
            selectedProvider: 'groq',
          }),
        );
        fixture.componentInstance.catalogProviderRemoved.subscribe(id => removed.push(id));

        const tags = Array.from(
          host.querySelectorAll('.provider-cards .title-with-scope generic-badge'),
        ).map(badge => badge.textContent?.trim());
        expect(tags).toEqual(['Organización', 'Curso']);

        // The organization row comes first and is not removable: the action still targets the course copy.
        button('Quitar del catálogo').click();
        await settle(fixture);
        Array.from(host.querySelectorAll<HTMLButtonElement>('generic-confirm-modal button'))
          .find(candidate => (candidate.textContent ?? '').trim() === 'Quitar del catálogo')!
          .click();
        await settle(fixture);
        expect(removed).toEqual(['p-course']);
      });

      it('S2: the list view keeps the scope next to the provider name', () => {
        localStorage.setItem('tpi.view.student-keys.providers.admin', 'list');
        render(catalogAdmin());

        const cell = host.querySelector('generic-table .title-with-scope')!;
        expect(cell.textContent).toContain('Acme');
        expect(cell.querySelector('generic-badge')?.textContent.trim()).toBe('Organización');
      });

      it('S3: the admin hint of Codex says its models are added by hand', () => {
        render(
          catalogAdmin({
            providers: [
              provider({ id: 'chatgpt-codex', label: 'ChatGPT Codex', auth: 'chatgptAccount' }),
            ],
            selectedProvider: 'chatgpt-codex',
          }),
        );

        expect(host.querySelector('#student-keys-models-title')!.textContent).toContain(
          'Modelos de ChatGPT Codex del catálogo de la organización. Se agregan a mano',
        );
      });

      it('F6: known providers already in the catalog are not offered again', () => {
        const loaded = catalog().providers.map(p => ({ ...p, knownId: 'groq' }));
        render(panelView({ catalog: catalog({ providers: loaded }) }));
        open('Agregar proveedor');

        expect(
          kit(GenericRadioGroup)
            .options()
            .map(o => o.value),
        ).toEqual(['__other__']);
      });

      it('F7: a catalog model hint does not say it starts disabled', () => {
        render(catalogAdmin());
        open('Agregar modelo');
        expect(host.querySelector('generic-drawer')!.textContent).not.toContain(
          'Arranca deshabilitado',
        );
      });

      it('D5: the header only adds providers; models are added inside a provider, never via /admin/llm/providers', () => {
        render(catalogAdmin());
        const head = host.querySelector('.catalog .section-head')!;
        expect(head.textContent).toContain('Agregar proveedor');
        expect(head.textContent).not.toContain('Agregar modelo');
        expect(host.querySelector('.catalog')!.querySelectorAll('button').length).toBeGreaterThan(
          0,
        );
        expect(host.querySelector('a[href*="/admin/llm/providers"]')).toBeNull();
        expect(host.textContent).not.toContain('Agregar modelos en Proveedores');
        expect(host.textContent?.toLowerCase()).not.toContain('credencial');

        const inProvider = host.querySelector('#student-keys-models-title')!;
        expect(inProvider.textContent).toContain('Agregar modelo');
      });

      it('D5: a teacher adds models to a catalog provider but never to Codex', () => {
        const teacher = (selected: string): StudentKeysPanelView =>
          catalogAdmin({
            role: 'teacher',
            fallback: 'STUDENT_THEN_SYSTEM',
            providers: [
              provider({ id: 'acme-1', label: 'Acme' }),
              provider({ id: 'chatgpt-codex', label: 'ChatGPT Codex', auth: 'chatgptAccount' }),
            ],
            selectedProvider: selected,
          });
        render(teacher('acme-1'));
        expect(buttons('Agregar modelo').length).toBe(1);
        update(teacher('chatgpt-codex'));
        expect(buttons('Agregar modelo').length).toBe(0);
      });

      it('D5: Google Gemini and Anthropic are offered as known providers when the backend sends them', () => {
        render(
          panelView({
            catalog: catalog({
              known: [
                {
                  knownId: 'gemini',
                  label: 'Google Gemini',
                  baseUrl: 'https://generativelanguage.googleapis.com',
                },
                { knownId: 'anthropic', label: 'Anthropic', baseUrl: 'https://api.anthropic.com' },
              ],
            }),
          }),
        );
        open('Agregar proveedor');
        expect(
          kit(GenericRadioGroup)
            .options()
            .map(o => o.value),
        ).toEqual(['gemini', 'anthropic', '__other__']);
      });

      it('F8: the model drawer of a course says "Catálogo del curso"', () => {
        render(catalogAdmin({ role: 'teacher', fallback: 'STUDENT_THEN_SYSTEM' }));
        open('Agregar modelo');

        const drawer = host.querySelector('generic-drawer')!.textContent;
        expect(drawer).toContain('Catálogo del curso');
        expect(drawer).not.toContain('Catálogo de la organización');
      });

      it('F9: the detail closes when the removed model leaves the list', async () => {
        const removed: string[] = [];
        const own = model({ deploymentId: 'd-own', removable: true, modelId: 'own-1' });
        const teacherView = (models: StudentKeysModelView[]): StudentKeysPanelView =>
          panelView({
            role: 'teacher',
            fallback: 'STUDENT_THEN_SYSTEM',
            providers: [provider({ id: 'acme-1', label: 'Acme' })],
            selectedProvider: 'acme-1',
            models,
            catalog: catalog(),
          });
        render(teacherView([own, model({ deploymentId: 'd-2', modelId: 'm-2' })]));
        fixture.componentInstance.catalogRemove.subscribe(v => removed.push(v));
        button('Detalles').click();
        fixture.detectChanges();
        expect(host.querySelector('generic-drawer')).not.toBeNull();

        Array.from(host.querySelectorAll<HTMLButtonElement>('generic-drawer button'))
          .find(b => b.textContent?.includes('Quitar del catálogo'))!
          .click();
        await settle(fixture);
        Array.from(host.querySelectorAll<HTMLButtonElement>('generic-confirm-modal button'))
          .find(b => (b.textContent ?? '').trim() === 'Quitar')!
          .click();
        await settle(fixture);
        expect(removed).toEqual(['d-own']);
        update(teacherView([model({ deploymentId: 'd-2', modelId: 'm-2' })]));
        await settle(fixture);

        expect(host.querySelector('generic-drawer')).toBeNull();
      });
    });

    it('closes the drawer after a save without error and keeps it on a server error', () => {
      render(panelView({ catalog: catalog() }));
      open('Agregar proveedor');
      kit(GenericRadioGroup).value.set('groq');
      fixture.detectChanges();
      const submit = (): void =>
        Array.from(host.querySelectorAll<HTMLButtonElement>('generic-drawer button'))
          .filter(b => b.textContent?.includes('Agregar proveedor'))
          .pop()!
          .click();
      submit();
      update(panelView({ catalog: catalog(), busy: true }));
      update(panelView({ catalog: catalog(), busy: false, addError: 'Host en uso' }));
      expect(host.querySelector('generic-drawer')).not.toBeNull();
      expect(host.textContent).toContain('Host en uso');

      submit();
      update(panelView({ catalog: catalog(), busy: true }));
      update(panelView({ catalog: catalog(), busy: false }));
      expect(host.querySelector('generic-drawer')).toBeNull();
    });
  });
});
