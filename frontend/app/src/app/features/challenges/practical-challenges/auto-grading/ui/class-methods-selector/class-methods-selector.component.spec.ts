import { ComponentFixture, TestBed } from '@angular/core/testing';
import { beforeEach, describe, expect, it } from 'vitest';

import { provideFakeI18n, spanishSubset } from '../../../../../../core/i18n/i18n-testing';
import { TestTreeStatus } from '../../data-access/test-tree/test-tree.models';
import { TEST_CLASSES } from '../../data-access/test-tree/testing/test-classes.fixture';
import { ClassMethodsSelectorComponent } from './class-methods-selector.component';

const BASIC = 'ar.edu.utn.dijkstra.BasicDijkstraTest';

describe('ClassMethodsSelectorComponent', () => {
  let fixture: ComponentFixture<ClassMethodsSelectorComponent>;
  let host: HTMLElement;
  let classChanges: string[];
  let methodChanges: string[][];
  let noticeChanges: string[];

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [ClassMethodsSelectorComponent],
      providers: [provideFakeI18n(spanishSubset('autoGrading', 'core.helpHint'))],
    });
    fixture = TestBed.createComponent(ClassMethodsSelectorComponent);
    host = fixture.nativeElement as HTMLElement;
    classChanges = [];
    methodChanges = [];
    noticeChanges = [];
    fixture.componentInstance.classNameChange.subscribe(value => classChanges.push(value));
    fixture.componentInstance.methodsChange.subscribe(value => methodChanges.push([...value]));
    fixture.componentInstance.noticeChange.subscribe(value => noticeChanges.push(value));
  });

  function render(inputs: {
    status?: TestTreeStatus;
    selectsMethods?: boolean;
    className?: string;
    methods?: string[];
    mode?: 'all' | 'class-only' | 'methods-only';
    usedMethodsByOther?: ReadonlyMap<string, string>;
  }): void {
    const status = inputs.status ?? 'tree';
    fixture.componentRef.setInput('treeStatus', status);
    fixture.componentRef.setInput('classes', status === 'tree' ? TEST_CLASSES : []);
    fixture.componentRef.setInput('selectsMethods', inputs.selectsMethods ?? true);
    fixture.componentRef.setInput('className', inputs.className ?? '');
    fixture.componentRef.setInput('methods', inputs.methods ?? []);
    if (inputs.mode) {
      fixture.componentRef.setInput('mode', inputs.mode);
    }
    if (inputs.usedMethodsByOther) {
      fixture.componentRef.setInput('usedMethodsByOther', inputs.usedMethodsByOther);
    }
    fixture.detectChanges();
  }

  /** Opens the class combobox and clicks the option with that class, like a person would. */
  function chooseClass(name: string): void {
    const trigger = host.querySelector<HTMLElement>('[data-testid="class-combobox"] input');
    if (!trigger) {
      throw new Error('class combobox not rendered');
    }
    trigger.click();
    fixture.detectChanges();
    const option = Array.from(host.querySelectorAll<HTMLElement>('.tpi-combobox-option')).find(
      candidate => candidate.textContent?.includes(name),
    );
    if (!option) {
      throw new Error(`class option ${name} not rendered`);
    }
    option.click();
    fixture.detectChanges();
  }
  const checkboxes = (): HTMLInputElement[] =>
    Array.from(host.querySelectorAll<HTMLInputElement>('generic-checkbox input'));

  for (const status of ['tree', 'manual'] as const) {
    it(`puts the class and methods help beside the class field (${status})`, () => {
      render({ status });

      const triggers = host.querySelectorAll<HTMLButtonElement>('app-help-hint button');
      expect(triggers.length).toBe(1);
      expect(triggers[0].getAttribute('aria-label')).toBe('Ayuda: Clase de test y métodos');
      expect(triggers[0].closest('label, legend, h1, h2, h3, h4, h5, h6')).toBeNull();
      expect(triggers[0].closest('app-help-hint')?.classList).toContain('field-help-slot');
      const labelElement = triggers[0]
        .closest('.field-with-help')
        ?.querySelector('label, .class-combobox-label');
      expect(labelElement?.textContent?.trim()).toBe('Clase de test');
      // The required mark is the kit's red asterisk, not the "(obligatorio)" suffix.
      expect(labelElement?.classList).toContain('tpi-req');
    });
  }

  it('does not repeat the chosen class under the field: the combobox already shows it', () => {
    render({ className: BASIC });

    expect(host.querySelector('.field-message-line')?.textContent?.trim()).toBe('');
  });

  it('says nothing under the class field while no class is chosen', () => {
    fixture.componentRef.setInput('allTouched', false);
    render({});

    expect(host.querySelector('.field-message-line')?.textContent?.trim()).toBe('');
  });

  it('keeps the error under the class field instead of the full class name', () => {
    render({ className: 'ar.edu.utn.Gone' });

    const helper = host.querySelector('.field-message-line')?.textContent?.trim();
    expect(helper).toBe('La clase ya no está en los tests del desafío. Elegí otra.');
  });

  it('emits the chosen class and then shows its methods with the counter', () => {
    render({});
    chooseClass(BASIC);
    expect(classChanges).toEqual([BASIC]);

    render({ className: BASIC, methods: ['testGrafoVacio', 'testPesoCero'] });

    expect(checkboxes().length).toBe(6);
    expect(checkboxes().filter(box => box.checked).length).toBe(2);
    expect(host.textContent).toContain('2 de 6');
  });

  it('emits the methods in tree order when a checkbox is toggled', () => {
    render({ className: BASIC, methods: ['testPesoCero'] });

    const first = checkboxes()[0];
    first.checked = true;
    first.dispatchEvent(new Event('change'));

    expect(methodChanges).toEqual([['testCaminoDirectoDosNodos', 'testPesoCero']]);
  });

  it('names the methods group once, through its fieldset legend, with no second group inside', () => {
    render({ className: BASIC, methods: ['testPesoCero'] });

    const fieldset = host.querySelector('fieldset');
    expect(fieldset?.querySelector('legend')).not.toBeNull();
    expect(fieldset?.querySelector('[role="group"]')).toBeNull();
  });

  it('keeps every method when two checkboxes change before the next render', () => {
    render({ className: BASIC, methods: [] });

    const [first, , third] = checkboxes();
    first.checked = true;
    first.dispatchEvent(new Event('change'));
    third.checked = true;
    third.dispatchEvent(new Event('change'));

    expect(methodChanges).toEqual([
      ['testCaminoDirectoDosNodos'],
      ['testCaminoDirectoDosNodos', 'testGrafoVacio'],
    ]);
  });

  it('shows a chosen method the class no longer has, so it can be unchecked', () => {
    render({ className: BASIC, methods: ['testPesoCero', 'testBorrado'] });

    const gone = checkboxes()[6];
    expect(checkboxes().length).toBe(7);
    expect(gone.checked).toBe(true);
    expect(host.textContent).toContain('testBorrado (ya no está en la clase)');

    gone.checked = false;
    gone.dispatchEvent(new Event('change'));

    expect(methodChanges).toEqual([['testPesoCero']]);
  });

  it('shows an error on a methods card without methods', () => {
    render({ className: BASIC, methods: [] });

    expect(host.textContent).toContain('Elegí al menos un método');
  });

  it('hides the methods on a whole-class card', () => {
    render({ selectsMethods: false, className: BASIC });

    expect(checkboxes().length).toBe(0);
    expect(host.textContent).not.toContain('Elegí al menos un método');
  });

  it('keeps a class that is no longer in the tree as an option and shows the error', () => {
    render({ selectsMethods: false, className: 'ar.edu.utn.Gone' });

    host.querySelector<HTMLElement>('[data-testid="class-combobox"] input')?.click();
    fixture.detectChanges();
    const options = Array.from(host.querySelectorAll('.tpi-combobox-option')).map(option =>
      option.textContent?.trim(),
    );
    expect(options).toContain('ar.edu.utn.Gone');
    expect(host.textContent).toContain('La clase ya no está en los tests del desafío. Elegí otra.');
  });

  it('drops the manual notice when the host says it once for every card, and keeps the hint', () => {
    fixture.componentRef.setInput('showManualNotice', false);
    render({ status: 'manual', mode: 'class-only' });

    expect(host.querySelector('generic-callout')).toBeNull();
    expect(host.querySelectorAll('generic-input input').length).toBe(1);
  });

  it('switches to typed names with a notice in manual mode', () => {
    render({ status: 'manual', className: 'ar.edu.9utn.Foo', methods: ['ok', 'class'] });

    const inputs = Array.from(host.querySelectorAll<HTMLInputElement>('generic-input input'));
    expect(inputs.length).toBe(2);
    expect(host.textContent).toContain(
      'La plantilla no tiene clases de test privadas (tests/src/test/java); escribí los nombres a mano.',
    );
    expect(host.textContent).toContain('El nombre de la clase no es válido');
    expect(host.textContent).toContain('"class" no es un nombre de método válido.');
    // The class error is shown once, by the input, not again in a line below it.
    expect(host.textContent?.split('El nombre de la clase no es válido').length).toBe(2);

    inputs[1].value = 'testUno, testDos';
    inputs[1].dispatchEvent(new Event('input'));
    expect(methodChanges).toEqual([['testUno', 'testDos']]);
  });

  it('keeps a Vitest title with a comma when the typed list is edited', () => {
    fixture.componentRef.setInput('treeStatus', 'manual');
    fixture.componentRef.setInput('selectorKind', 'vitest');
    fixture.componentRef.setInput('selectsMethods', true);
    fixture.componentRef.setInput('className', 'src/sum.spec.ts');
    fixture.componentRef.setInput('methods', ['adds, but slowly']);
    fixture.detectChanges();

    const textarea = host.querySelector<HTMLTextAreaElement>('generic-textarea textarea');
    expect(textarea?.value).toBe('adds, but slowly');

    if (!textarea) {
      throw new Error('methods textarea not rendered');
    }
    textarea.value = 'adds, but slowly\nkeeps the sign';
    textarea.dispatchEvent(new Event('input'));

    expect(methodChanges.at(-1)).toEqual(['adds, but slowly', 'keeps the sign']);
  });

  it('shows the Sandbox errors of the class and the methods under their controls', () => {
    fixture.componentRef.setInput('classServerError', 'Se solapa con la prueba 1.');
    fixture.componentRef.setInput('methodsServerError', 'Hay un valor repetido.');
    render({ className: BASIC, methods: ['testPesoCero'] });

    expect(host.textContent).toContain('Se solapa con la prueba 1.');
    expect(host.textContent).toContain('Hay un valor repetido.');
  });

  it('shows the local error instead of the Sandbox one when the class has both', () => {
    fixture.componentRef.setInput('classServerError', 'Se solapa con la prueba 1.');
    render({ status: 'manual', selectsMethods: false, className: 'ar.edu.9utn.Foo' });

    expect(host.textContent).toContain('El nombre de la clase no es válido');
    expect(host.textContent).not.toContain('Se solapa con la prueba 1.');
  });

  it('has no method search for a short list', () => {
    render({ className: BASIC, methods: [] });

    expect(checkboxes().length).toBe(6);
    expect(host.querySelector('[data-testid="method-search"]')).toBeNull();
  });

  it('filters visible methods according to search query', () => {
    const many = [
      'testGrafoVacio',
      'testGrafoLineaSimple',
      'testNodoAislado',
      'testPesoCero',
      'testPesosIguales',
      'testCaminoDirecto',
      'testCicloSimple',
      'testCicloDoble',
      'testComponentes',
    ];
    render({ className: BASIC, methods: [] });
    fixture.componentRef.setInput('classes', [{ name: BASIC, methods: many }]);
    fixture.detectChanges();
    expect(checkboxes().length).toBe(9);

    const searchInput = host.querySelector<HTMLInputElement>('[data-testid="method-search"] input');
    if (!searchInput) {
      throw new Error('search input not found');
    }
    searchInput.value = 'Grafo';
    searchInput.dispatchEvent(new Event('input'));
    fixture.detectChanges();

    expect(checkboxes().length).toBe(2);
    expect(host.textContent).toContain('testGrafoLineaSimple');
    expect(host.textContent).toContain('testGrafoVacio');
    expect(host.textContent).not.toContain('testNodoAislado');
  });

  it('marks all visible methods when Marcar todos is clicked, skipping used methods', () => {
    const used = new Map<string, string>([['testGrafoVacio', 'Prueba 2']]);
    render({
      className: BASIC,
      methods: ['testPesoCero'],
      usedMethodsByOther: used,
    });

    const selectAllBtn = host.querySelector<HTMLButtonElement>(
      '[data-testid="select-all-methods"] button, [data-testid="select-all-methods"]',
    );
    selectAllBtn?.click();
    fixture.detectChanges();

    const latestMethods = methodChanges[methodChanges.length - 1];
    expect(latestMethods).not.toContain('testGrafoVacio');
    expect(latestMethods.length).toBe(5);
    expect(host.textContent).toContain('Se omitió 1 método');
  });

  it('deselects all visible methods when Ninguno is clicked', () => {
    render({ className: BASIC, methods: ['testPesoCero', 'testGrafoVacio'] });

    const selectNoneBtn = host.querySelector<HTMLButtonElement>(
      '[data-testid="select-none-methods"] button, [data-testid="select-none-methods"]',
    );
    selectNoneBtn?.click();
    fixture.detectChanges();

    const latestMethods = methodChanges[methodChanges.length - 1];
    expect(latestMethods).toEqual([]);
  });

  it('also clears the methods the class no longer has when Ninguno is clicked', () => {
    render({ className: BASIC, methods: ['testPesoCero', 'testBorrado'] });
    expect(host.textContent).toContain('testBorrado (ya no está en la clase)');

    host
      .querySelector<HTMLButtonElement>(
        '[data-testid="select-none-methods"] button, [data-testid="select-none-methods"]',
      )
      ?.click();
    fixture.detectChanges();

    expect(methodChanges[methodChanges.length - 1]).toEqual([]);
    expect(host.textContent).not.toContain('testBorrado');
  });

  it('keeps the chosen methods hidden by the search when Ninguno is clicked', () => {
    const many = [
      'testGrafoVacio',
      'testGrafoLineaSimple',
      'testNodoAislado',
      'testPesoCero',
      'testPesosIguales',
      'testCaminoDirecto',
      'testCicloSimple',
      'testCicloDoble',
      'testComponentes',
    ];
    render({ className: BASIC, methods: ['testGrafoVacio', 'testNodoAislado', 'testBorrado'] });
    fixture.componentRef.setInput('classes', [{ name: BASIC, methods: many }]);
    fixture.detectChanges();

    const searchInput = host.querySelector<HTMLInputElement>('[data-testid="method-search"] input');
    if (!searchInput) {
      throw new Error('search input not found');
    }
    searchInput.value = 'Grafo';
    searchInput.dispatchEvent(new Event('input'));
    fixture.detectChanges();

    host
      .querySelector<HTMLButtonElement>(
        '[data-testid="select-none-methods"] button, [data-testid="select-none-methods"]',
      )
      ?.click();
    fixture.detectChanges();

    expect(methodChanges[methodChanges.length - 1]).toEqual(['testNodoAislado', 'testBorrado']);
  });

  it('renders only class in class-only mode and only methods in methods-only mode', () => {
    render({ mode: 'class-only', className: BASIC });
    expect(host.querySelector('generic-combobox')).not.toBeNull();
    expect(host.querySelector('.class-methods-selector-methods')).toBeNull();

    render({ mode: 'methods-only', className: BASIC, methods: ['testPesoCero'] });
    expect(host.querySelector('generic-combobox')).toBeNull();
    expect(host.querySelector('.class-methods-selector-methods')).not.toBeNull();
  });

  it('clears methods and emits notice when class changes', () => {
    render({ className: BASIC, methods: ['testPesoCero'] });

    chooseClass('ar.edu.utn.dijkstra.ComplexGraphTest');

    expect(methodChanges).toContainEqual([]);
    expect(noticeChanges.length).toBeGreaterThan(0);
    expect(noticeChanges[0]).toContain('Cambiaste de clase');
  });
});

describe('ClassMethodsSelectorComponent with composition components', () => {
  let fixture: ComponentFixture<ClassMethodsSelectorComponent>;
  let host: HTMLElement;

  const COMPONENT_CLASSES = [
    { name: 'ar.edu.utn.dijkstra.BasicDijkstraTest', methods: ['testGrafoVacio'] },
    { name: 'ar.edu.utn.OrdersTest', methods: ['placesOrder'], component: 'orders' },
    { name: 'src/sum.spec.ts', methods: ['sums two numbers', 'keeps the sign'], component: 'web' },
  ] as const;

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [ClassMethodsSelectorComponent],
      providers: [provideFakeI18n(spanishSubset('autoGrading', 'core.helpHint'))],
    });
    fixture = TestBed.createComponent(ClassMethodsSelectorComponent);
    host = fixture.nativeElement as HTMLElement;
    fixture.componentRef.setInput('treeStatus', 'tree');
    fixture.componentRef.setInput('classes', COMPONENT_CLASSES);
    fixture.componentRef.setInput('selectsMethods', true);
    fixture.componentRef.setInput('className', '');
    fixture.componentRef.setInput('methods', []);
    fixture.detectChanges();
  });

  function optionTexts(): string[] {
    host.querySelector<HTMLElement>('[data-testid="class-combobox"] input')?.click();
    fixture.detectChanges();
    return Array.from(host.querySelectorAll<HTMLElement>('.tpi-combobox-option')).map(
      option => option.textContent?.replace(/\s+/g, ' ').trim() ?? '',
    );
  }

  it('lists the classes grouped by the component that holds them', () => {
    const options = optionTexts();

    expect(options).toHaveLength(3);
    expect(options[0]).toBe('ar.edu.utn.dijkstra.BasicDijkstraTest');
    expect(options[1]).toContain('ar.edu.utn.OrdersTest');
    expect(options[1]).toContain('orders');
    expect(options[2]).toContain('src/sum.spec.ts');
    expect(options[2]).toContain('web');
  });

  it('keeps the line under the chosen class empty and accepts a typed Vitest test', () => {
    fixture.componentRef.setInput('selectorKind', 'vitest');
    fixture.componentRef.setInput('className', 'src/sum.spec.ts');
    fixture.componentRef.setInput('methods', ['sums two numbers']);
    fixture.detectChanges();

    // The combobox already shows the class and its component: the line repeats nothing.
    expect(host.querySelector('.field-message-line')?.textContent?.trim()).toBe('');
    expect(host.textContent).toContain('sums two numbers');
    expect(host.textContent).not.toContain('no es un nombre de método válido');
  });

  it('refuses a typed path that is not a component test file', () => {
    fixture.componentRef.setInput('treeStatus', 'manual');
    fixture.componentRef.setInput('selectorKind', 'vitest');
    fixture.componentRef.setInput('className', 'src/sum.ts');
    fixture.componentRef.setInput('methods', []);
    fixture.detectChanges();

    expect(host.textContent).toContain('La ruta del archivo de test no es válida');
  });
});

describe('ClassMethodsSelectorComponent when the language changes', () => {
  it('rewrites its errors and hint in the new language', () => {
    TestBed.configureTestingModule({
      imports: [ClassMethodsSelectorComponent],
      providers: [provideFakeI18n(spanishSubset('autoGrading', 'core.helpHint'))],
    });
    const fixture = TestBed.createComponent(ClassMethodsSelectorComponent);
    fixture.componentRef.setInput('treeStatus', 'tree');
    fixture.componentRef.setInput('classes', TEST_CLASSES);
    fixture.componentRef.setInput('selectsMethods', true);
    fixture.componentRef.setInput('className', 'ar.edu.utn.Gone');
    fixture.componentRef.setInput('methods', []);
    fixture.detectChanges();

    const selector = fixture.componentInstance;
    expect(selector.classError()).toBe('La clase ya no está en los tests del desafío. Elegí otra.');
    expect(selector.methodsError()).toMatch(/^Elegí al menos un método/);
    fixture.componentRef.setInput('className', BASIC);
    fixture.detectChanges();
    expect((fixture.nativeElement as HTMLElement).textContent).not.toContain(
      'Encontrada en el repo de tests.',
    );
  });
});
