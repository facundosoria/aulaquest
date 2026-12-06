import { ComponentFixture, TestBed } from '@angular/core/testing';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';

import {
  FakeComponentAddStore,
  fakeComponentAddStore,
  provideFakeComponentAddStore,
} from '../../data-access/component-add-testing';
import {
  ComponentAddIntent,
  ComponentAddTechnology,
  ExistingComponentRef,
} from '../../data-access/component-add.models';
import { WebStackOption } from '../../data-access/technology-selection.models';

import { ComponentAddDialogComponent } from './component-add-dialog.component';

const TECHNOLOGIES: readonly ComponentAddTechnology[] = [
  { id: 'java', name: 'Java', functions: ['BACKEND'], available: true, reason: null },
  { id: 'csharp', name: 'C#', functions: ['BACKEND'], available: false, reason: 'En preparación.' },
  { id: 'angular', name: 'Angular', functions: ['FRONTEND'], available: true, reason: null },
];

const BOTH_BACKENDS: readonly ComponentAddTechnology[] = [
  { id: 'java', name: 'Java', functions: ['BACKEND'], available: true, reason: null },
  { id: 'csharp', name: 'C#', functions: ['BACKEND'], available: true, reason: null },
];

/** The two backends the platform offers here, each with the persistence its stack already names. */
const SPRING: WebStackOption = {
  id: 'java-spring-boot-h2',
  technologyId: 'java',
  technology: 'Java',
  framework: 'spring-boot',
  persistence: 'jpa_h2',
  available: true,
  reasonCode: null,
};

const ASPNET: WebStackOption = {
  id: 'csharp-aspnet-core-sqlite',
  technologyId: 'csharp',
  technology: 'C#',
  framework: 'aspnet-core',
  persistence: 'efcore_sqlite',
  available: true,
  reasonCode: null,
};

/** Value of the chip that clears the stack choice. */
const NO_STACK = '__no_stack__';

const httpService = (id: string): ExistingComponentRef => ({ id, rootPath: id, httpService: true });

describe('ComponentAddDialogComponent', () => {
  let fixture: ComponentFixture<ComponentAddDialogComponent>;
  let store: FakeComponentAddStore;
  let intents: ComponentAddIntent[];
  let closed: number;
  const root = (): HTMLElement => fixture.nativeElement as HTMLElement;
  const text = (): string => root().textContent ?? '';
  const inputs = (): HTMLInputElement[] =>
    [...root().querySelectorAll<HTMLInputElement>('input')].filter(
      input => input.type !== 'radio' && input.type !== 'checkbox',
    );
  /** Radios of the technology rows, in reading order. */
  const techRadios = (): HTMLInputElement[] => [
    ...root().querySelectorAll<HTMLInputElement>('input[name="component-add-technology"]'),
  ];
  const techRadio = (id: string): HTMLInputElement => {
    const found = techRadios().find(radio => radio.value === id);
    if (!found) throw new Error(`no technology "${id}"`);
    return found;
  };
  const rowOf = (id: string): HTMLElement | null => techRadio(id).closest('li');
  /** Radios of the stack chips, in reading order: the chip that clears the choice first. */
  const chipRadios = (): HTMLInputElement[] => [
    ...root().querySelectorAll<HTMLInputElement>('app-web-stack-chips input[type="radio"]'),
  ];
  const chipOf = (id: string): HTMLInputElement => {
    const found = chipRadios().find(radio => radio.value === id);
    if (!found) throw new Error(`no stack "${id}"`);
    return found;
  };
  const exampleBox = (): HTMLInputElement => {
    const found = root().querySelector<HTMLInputElement>('generic-checkbox input');
    if (!found) throw new Error('no example endpoints checkbox');
    return found;
  };
  const set = (name: string, value: unknown): void => {
    fixture.componentRef.setInput(name, value);
    fixture.detectChanges();
  };
  const button = (label: string): HTMLButtonElement => {
    const found = [...root().querySelectorAll('button')].find(candidate =>
      candidate.textContent?.includes(label),
    );
    if (!found) throw new Error(`no button "${label}"`);
    return found;
  };
  const type = (input: HTMLInputElement, value: string): void => {
    input.value = value;
    input.dispatchEvent(new Event('input'));
    fixture.detectChanges();
  };

  beforeEach(() => {
    intents = [];
    closed = 0;
    TestBed.configureTestingModule({
      providers: [provideSpanishI18n(), provideFakeComponentAddStore()],
    });
    fixture = TestBed.createComponent(ComponentAddDialogComponent);
    store = fakeComponentAddStore();
    fixture.componentInstance.add.subscribe(intent => intents.push(intent));
    fixture.componentInstance.closed.subscribe(() => closed++);
    fixture.componentRef.setInput('technologies', TECHNOLOGIES);
    fixture.componentRef.setInput('open', true);
    fixture.detectChanges();
  });

  it('lists the technologies of the chosen function as rows and keeps an unavailable one disabled, with its reason', () => {
    expect(techRadios().map(radio => radio.value)).toEqual(['java', 'csharp']);
    expect(techRadio('java').checked).toBe(true);
    expect(techRadio('java').disabled).toBe(false);
    expect(techRadio('csharp').disabled).toBe(true);
    expect(techRadio('csharp').checked).toBe(false);
    expect(root().querySelector('generic-select')).toBeNull();
    expect(root().querySelector('[aria-live="polite"]')?.textContent).toContain(
      'C#: En preparación.',
    );
    expect(text()).toContain('Backend');
    expect(text()).toContain('Frontend');
  });

  it('never picks a technology the backend cannot create', () => {
    techRadio('csharp').click();
    fixture.detectChanges();

    expect(techRadio('java').checked).toBe(true);
    button('Agregar').click();
    expect(intents[0]?.technologyId).toBe('java');
  });

  it('chooses the function with a segmented control', () => {
    expect(root().querySelector('generic-segmented')).not.toBeNull();
    expect(button('Backend').getAttribute('aria-pressed')).toBe('true');
    expect(button('Frontend').getAttribute('aria-pressed')).toBe('false');
  });

  it('suggests an id and a root and emits only the intent', () => {
    expect(inputs().map(input => input.value)).toEqual(['java-backend', 'api', '']);

    button('Agregar').click();

    expect(intents).toEqual([
      { technologyId: 'java', function: 'BACKEND', name: 'java-backend', rootPath: 'api' },
    ]);
  });

  it('switches to the frontend function with its own technologies and defaults', () => {
    button('Frontend').click();
    fixture.detectChanges();

    expect(techRadios().map(radio => radio.value)).toEqual(['angular']);
    expect(inputs().map(input => input.value)).toEqual(['angular-frontend', 'web', '']);
    button('Agregar').click();
    expect(intents[0]).toEqual({
      technologyId: 'angular',
      function: 'FRONTEND',
      name: 'angular-frontend',
      rootPath: 'web',
    });
  });

  it('draws the stack chips only in the row of the chosen backend technology', () => {
    set('technologies', BOTH_BACKENDS);
    store.stackOptions.set([SPRING, ASPNET]);
    fixture.detectChanges();

    expect(rowOf('java')?.querySelector('app-web-stack-chips')).not.toBeNull();
    expect(rowOf('csharp')?.querySelector('app-web-stack-chips')).toBeNull();
    expect(chipRadios().map(radio => radio.value)).toEqual([NO_STACK, SPRING.id]);

    techRadio('csharp').click();
    fixture.detectChanges();

    expect(rowOf('java')?.querySelector('app-web-stack-chips')).toBeNull();
    expect(rowOf('csharp')?.querySelector('app-web-stack-chips')).not.toBeNull();
    expect(chipRadios().map(radio => radio.value)).toEqual([NO_STACK, ASPNET.id]);
  });

  it('offers only the available stacks, and none for a frontend', () => {
    store.stackOptions.set([{ ...SPRING, id: 'java-spring-boot', available: false }, SPRING]);
    fixture.detectChanges();
    expect(chipRadios().map(radio => radio.value)).toEqual([NO_STACK, SPRING.id]);

    button('Frontend').click();
    fixture.detectChanges();

    expect(root().querySelector('app-web-stack-chips')).toBeNull();
  });

  it('sends the stack chosen for the chosen technology and the example endpoints flag', () => {
    set('technologies', BOTH_BACKENDS);
    store.stackOptions.set([SPRING, ASPNET]);
    fixture.detectChanges();
    techRadio('csharp').click();
    fixture.detectChanges();
    chipOf(ASPNET.id).click();
    exampleBox().click();
    fixture.detectChanges();

    button('Agregar').click();

    expect(intents).toEqual([
      {
        technologyId: 'csharp',
        function: 'BACKEND',
        name: 'csharp-backend',
        rootPath: 'api',
        stackId: ASPNET.id,
        includeExamples: true,
      },
    ]);
  });

  it('sends the same intent it sent before when no stack is chosen and no examples are asked', () => {
    store.stackOptions.set([SPRING]);
    fixture.detectChanges();
    chipOf(SPRING.id).click();
    fixture.detectChanges();
    chipOf(NO_STACK).click();
    fixture.detectChanges();

    button('Agregar').click();

    expect(intents).toEqual([
      { technologyId: 'java', function: 'BACKEND', name: 'java-backend', rootPath: 'api' },
    ]);
    expect('stackId' in (intents[0] ?? {})).toBe(false);
    expect('includeExamples' in (intents[0] ?? {})).toBe(false);
  });

  it('drops a stack when another technology is chosen, as creation does', () => {
    set('technologies', BOTH_BACKENDS);
    store.stackOptions.set([SPRING, ASPNET]);
    fixture.detectChanges();
    chipOf(SPRING.id).click();
    fixture.detectChanges();

    techRadio('csharp').click();
    fixture.detectChanges();
    techRadio('java').click();
    fixture.detectChanges();

    expect(chipOf(NO_STACK).checked).toBe(true);
    button('Agregar').click();
    expect('stackId' in (intents[0] ?? {})).toBe(false);
  });

  describe('the HTTP services limit', () => {
    beforeEach(() => {
      store.stackOptions.set([SPRING]);
      set('maxHttpServices', 2);
    });

    it('offers stacks while the composition holds fewer HTTP services than the limit', () => {
      set('existingComponents', [httpService('api')]);

      expect(chipRadios().map(radio => radio.value)).toEqual([NO_STACK, SPRING.id]);
      expect(text()).not.toContain('máximo de servicios HTTP');
    });

    it('draws no chips at the limit and says why, counting only the HTTP services', () => {
      set('existingComponents', [
        httpService('api'),
        httpService('svc'),
        { id: 'web', rootPath: 'web' },
      ]);

      expect(root().querySelector('app-web-stack-chips')).toBeNull();
      expect(text()).toContain('máximo de servicios HTTP (2)');
    });

    it('does not count a component that is not an HTTP service', () => {
      set('existingComponents', [httpService('api'), { id: 'console', rootPath: 'console' }]);

      expect(chipRadios().length).toBeGreaterThan(0);
    });

    it('never sends a chosen stack once the limit is reached', () => {
      set('existingComponents', [httpService('api')]);
      chipOf(SPRING.id).click();
      fixture.detectChanges();

      set('existingComponents', [httpService('api'), httpService('svc')]);
      button('Agregar').click();

      expect(intents.length).toBe(1);
      expect('stackId' in (intents[0] ?? {})).toBe(false);
    });

    it('offers stacks when the backend publishes no limit, and the backend judges', () => {
      set('maxHttpServices', null);
      set('existingComponents', [httpService('a'), httpService('b'), httpService('c')]);

      expect(chipRadios().map(radio => radio.value)).toEqual([NO_STACK, SPRING.id]);
    });
  });

  it('summarizes the components already in the composition against their maximum', () => {
    set('existingComponents', [{ id: 'api', rootPath: 'api' }]);
    set('maxComponents', 3);

    expect(text()).toContain('Componentes en la composición: 1/3.');
  });

  it('enables «Agregar» only with a valid id and root, showing the error while typing', () => {
    expect(button('Agregar').disabled).toBe(false);

    type(inputs()[0], 'Bad Name');
    expect(button('Agregar').disabled).toBe(true);
    expect(text()).toContain('Usá solo minúsculas');
    expect(inputs()[0].getAttribute('aria-invalid')).toBe('true');

    type(inputs()[0], 'good-name');
    expect(button('Agregar').disabled).toBe(false);
    expect(text()).not.toContain('Usá solo minúsculas');
  });

  it('shows an invalid readable name while typing it and says it is what blocks «Agregar»', () => {
    type(inputs()[2], 'a\tb');
    expect(button('Agregar').disabled).toBe(true);
    expect(text()).toContain('El nombre visible no puede contener saltos de línea');
    expect(root().querySelector('[data-testid="component-add-blocked"]')?.textContent?.trim()).toBe(
      'No se puede agregar todavía. Nombre visible (opcional): El nombre visible no puede contener saltos de línea, tabulaciones ni otros caracteres de control.',
    );

    type(inputs()[2], 'Servicio de notas');
    expect(button('Agregar').disabled).toBe(false);
  });

  it('says next to «Agregar» why it is disabled, and nothing while it can add', () => {
    const hint = (): string =>
      root().querySelector('[data-testid="component-add-blocked"]')?.textContent?.trim() ?? '';
    expect(hint()).toBe('');

    type(inputs()[1], '');
    expect(button('Agregar').disabled).toBe(true);
    expect(hint()).toBe('No se puede agregar todavía. Carpeta raíz: Completá este campo.');
    expect(
      root().querySelector('[data-testid="component-add-blocked"]')?.getAttribute('role'),
    ).toBe('status');

    type(inputs()[1], 'api-2');
    expect(hint()).toBe('');
  });

  it('keeps the values and shows the callout when the backend rejects the intent', () => {
    type(inputs()[0], 'reports-api');
    button('Agregar').click();
    set('diagnostics', [{ code: 'SOMETHING_NEW', field: null }]);

    expect(text()).toContain('No se pudo agregar el componente con estos datos');
    expect(inputs()[0].value).toBe('reports-api');
    expect(button('Agregar').disabled).toBe(false);
  });

  it('reads the stack catalog when it opens, and only then', () => {
    store.stackReads = 0;
    const closedDialog = TestBed.createComponent(ComponentAddDialogComponent);
    closedDialog.componentRef.setInput('technologies', TECHNOLOGIES);
    closedDialog.componentRef.setInput('open', false);
    closedDialog.detectChanges();
    expect(store.stackReads).toBe(0);

    closedDialog.componentRef.setInput('open', true);
    closedDialog.detectChanges();
    expect(store.stackReads).toBe(1);
  });

  it('suggests ids and roots that never overwrite an existing component', () => {
    set('existingComponents', [{ id: 'java-backend', rootPath: 'api' }]);

    expect(inputs().map(input => input.value)).toEqual(['java-backend-2', 'api-2', '']);
  });

  it('keeps the typed id and root when the components are reloaded as equal values', () => {
    set('existingComponents', [{ id: 'billing', rootPath: 'services/billing' }]);
    type(inputs()[0], 'reports-api');
    type(inputs()[1], 'services/reports');

    set('existingComponents', [{ id: 'billing', rootPath: 'services/billing' }]);

    expect(inputs().map(input => input.value)).toEqual(['reports-api', 'services/reports', '']);
  });

  it('keeps what the author typed when other components really change, and refreshes untouched defaults', () => {
    set('existingComponents', [{ id: 'billing', rootPath: 'services/billing' }]);
    type(inputs()[0], 'reports-api');

    set('existingComponents', [
      { id: 'billing', rootPath: 'services/billing' },
      { id: 'java-backend', rootPath: 'api' },
    ]);

    expect(inputs()[0].value).toBe('reports-api');
    expect(inputs()[1].value).toBe('api-2');
  });

  it('suggests again after the function changes or the dialog reopens', () => {
    type(inputs()[0], 'reports-api');
    set('open', false);
    set('open', true);

    expect(inputs().map(input => input.value)).toEqual(['java-backend', 'api', '']);
  });

  it('blocks a duplicate id and a root that nests an existing one, and sends nothing', () => {
    set('existingComponents', [{ id: 'java-backend', rootPath: 'api' }]);
    type(inputs()[0], 'java-backend');
    type(inputs()[1], 'api/v2');

    button('Agregar').click();
    fixture.detectChanges();

    expect(intents).toEqual([]);
    expect(button('Agregar').disabled).toBe(true);
    expect(text()).toContain('Ya existe un componente con este identificador');
    expect(text()).toContain('Otro componente ya usa esta carpeta');
  });

  it('rejects malformed ids and absolute or parent paths', () => {
    type(inputs()[0], 'Bad Name');
    type(inputs()[1], '../escape');
    button('Agregar').click();
    fixture.detectChanges();

    expect(intents).toEqual([]);
    expect(button('Agregar').disabled).toBe(true);
    expect(text()).toContain('Usá solo minúsculas');
    expect(text()).toContain('sin “..”');
    expect(inputs()[0].getAttribute('aria-invalid')).toBe('true');
  });

  it('shows the conflicts the owner of the composition reports, next to their field', () => {
    set('diagnostics', [
      { code: 'COMPONENT_ID_CONFLICT', field: 'name' },
      { code: 'SOMETHING_NEW', field: null },
    ]);

    expect(text()).toContain('Ya existe un componente con este identificador');
    expect(text()).toContain('No se pudo agregar el componente con estos datos');
    expect(text()).not.toContain('SOMETHING_NEW');
  });

  it('shows a rejected readable name next to its field instead of the generic text', () => {
    set('diagnostics', [{ code: 'DISPLAY_NAME_INVALID', field: 'displayName' }]);

    expect(text()).toContain(
      'El nombre visible no puede contener saltos de línea, tabulaciones ni otros caracteres de control.',
    );
    expect(text()).not.toContain('No se pudo agregar el componente con estos datos');
  });

  it('tells the owner a field changed so stale diagnostics can be cleared', () => {
    let edits = 0;
    fixture.componentInstance.edited.subscribe(() => edits++);
    type(inputs()[0], 'java-api');
    expect(edits).toBe(1);
  });

  it('cannot add anything while the capability is unavailable, and says why', () => {
    set('unavailableReason', 'La edición de la composición está bloqueada.');

    expect(text()).toContain('La edición de la composición está bloqueada.');
    expect(button('Agregar').disabled).toBe(true);
    expect(inputs().every(input => input.disabled)).toBe(true);
    expect(intents).toEqual([]);
  });

  it('says there is nothing to add when no technology is available', () => {
    set('technologies', [TECHNOLOGIES[1]]);

    expect(text()).toContain('no hay tecnologías disponibles');
    expect(button('Agregar').disabled).toBe(true);
  });

  it('cannot be edited, sent or dismissed while the intent is being resolved', () => {
    set('busy', true);

    expect(button('Agregando').disabled).toBe(true);
    expect(button('Cancelar').disabled).toBe(true);
    expect(root().querySelector('[aria-label="Cerrar"]')).toBeNull();
  });

  it('cancels with the button and with Escape without emitting an intent', () => {
    button('Cancelar').click();
    document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape' }));

    expect(closed).toBe(2);
    expect(intents).toEqual([]);
  });

  it('moves the focus into the dialog on open and gives it back to the trigger on close', async () => {
    const trigger = document.createElement('button');
    document.body.append(trigger);
    set('open', false);
    trigger.focus();

    set('open', true);
    await fixture.whenStable();
    expect(document.activeElement).not.toBe(trigger);
    expect(root().contains(document.activeElement)).toBe(true);

    set('open', false);
    await fixture.whenStable();
    expect(document.activeElement).toBe(trigger);
    trigger.remove();
  });

  describe('display name', () => {
    it('is optional, labelled and hinted, and an empty one is left out of the intent', () => {
      const field = inputs()[2];
      expect(field.closest('generic-input')?.querySelector('label')?.textContent).toContain(
        'Nombre visible',
      );
      expect(field.getAttribute('maxlength')).toBe('60');
      expect(text()).toContain('Hasta 60 caracteres');

      type(field, '   ');
      button('Agregar').click();

      expect(intents.length).toBe(1);
      expect('displayName' in intents[0]).toBe(false);
    });

    it('emits the trimmed name when the author wrote one', () => {
      type(inputs()[2], '  API de alumnos  ');
      button('Agregar').click();

      expect(intents).toEqual([
        {
          technologyId: 'java',
          function: 'BACKEND',
          name: 'java-backend',
          rootPath: 'api',
          displayName: 'API de alumnos',
        },
      ]);
    });

    it('blocks a name over the limit and one with control characters, and sends nothing', () => {
      type(inputs()[2], 'x'.repeat(61));
      button('Agregar').click();
      fixture.detectChanges();
      expect(intents).toEqual([]);
      expect(text()).toContain('como máximo 60 caracteres');
      expect(inputs()[2].getAttribute('aria-invalid')).toBe('true');

      type(inputs()[2], 'API\talumnos');
      button('Agregar').click();
      fixture.detectChanges();
      expect(intents).toEqual([]);
      expect(text()).toContain('caracteres de control');
    });

    it('starts empty again when the dialog reopens', () => {
      type(inputs()[2], 'Servicio de notas');
      set('open', false);
      set('open', true);

      expect(inputs()[2].value).toBe('');
    });
  });
});
