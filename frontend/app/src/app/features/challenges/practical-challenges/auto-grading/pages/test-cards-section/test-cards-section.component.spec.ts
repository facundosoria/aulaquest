import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';

import { I18nPort } from '../../../../../../core/i18n/i18n.port';
import { provideFakeI18n, spanishSubset } from '../../../../../../core/i18n/i18n-testing';
import { GradingProfilesWire } from '../../data-access/auto-grading.models';
import { AutoGradingStore } from '../../data-access/auto-grading.store';
import { provideLangTaggedI18n } from '../../testing/lang-tagged-i18n';
import { TestCardsSectionComponent } from './test-cards-section.component';

const PROFILES: GradingProfilesWire = {
  profiles: [
    {
      id: 'java21-junit',
      display_name: 'Java 21 + JUnit 5',
      desktop_toolchain_image: null,
      card_types: [
        { id: 'methods', label: 'Métodos específicos', selectors: [] },
        { id: 'class', label: 'Clase completa', selectors: [] },
      ],
      limits: {
        default_timeout_sec: 120,
        max_timeout_sec: 120,
        timeout_options_sec: [30, 60, 120],
        default_memory_mb: 1024,
        max_memory_mb: 1024,
        memory_options_mb: [256, 512, 1024],
      },
    },
  ],
};

describe('TestCardsSectionComponent', () => {
  let fixture: ComponentFixture<TestCardsSectionComponent>;
  let host: HTMLElement;
  let store: InstanceType<typeof AutoGradingStore>;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [TestCardsSectionComponent],
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        provideFakeI18n(spanishSubset('autoGrading', 'grading', 'core.helpHint')),
      ],
    });
    store = TestBed.inject(AutoGradingStore);
    http = TestBed.inject(HttpTestingController);
    fixture = TestBed.createComponent(TestCardsSectionComponent);
    host = fixture.nativeElement as HTMLElement;
  });

  afterEach(() => {
    store.reset();
  });

  async function loadProfiles(): Promise<void> {
    store.loadProfiles();
    // The profiles resource is lazy: reading its status and running the effects sends the request.
    store.profilesStatus();
    TestBed.tick();
    http.expectOne(request => request.url.endsWith('/grading/profiles')).flush(PROFILES);
    await new Promise(resolve => setTimeout(resolve));
    TestBed.tick();
    fixture.detectChanges();
  }

  it('disables "Agregar prueba" as a primary button with its reason while no profile is selected', () => {
    fixture.detectChanges();

    const addBtn = host.querySelector<HTMLButtonElement>('[data-testid="add-card"] button');
    expect(addBtn?.disabled).toBe(true);
    const genericBtn = host.querySelector('[data-testid="add-card"]');
    expect(
      genericBtn?.getAttribute('variant') ?? genericBtn?.getAttribute('ng-reflect-variant'),
    ).toBe('primary');
    expect(host.textContent).toContain('Elegí un perfil de ejecución para agregar pruebas.');
  });

  it('renders a direct primary button with a single card type and adds the card without a dropdown', async () => {
    store.loadProfiles();
    store.profilesStatus();
    TestBed.tick();
    http
      .expectOne(request => request.url.endsWith('/grading/profiles'))
      .flush({
        profiles: [
          {
            id: 'single-type-profile',
            display_name: 'Single Profile',
            desktop_toolchain_image: null,
            card_types: [{ id: 'methods', label: 'Métodos específicos', selectors: [] }],
            limits: {
              default_timeout_sec: 60,
              max_timeout_sec: 60,
              timeout_options_sec: [60],
              default_memory_mb: 512,
              max_memory_mb: 512,
              memory_options_mb: [512],
            },
          },
        ],
      });
    await new Promise(resolve => setTimeout(resolve));
    TestBed.tick();
    fixture.detectChanges();

    expect(host.querySelector('generic-dropdown:not([data-testid="more-ways"])')).toBeNull();
    const addBtn = host.querySelector<HTMLButtonElement>('[data-testid="add-card"] button');
    expect(addBtn).not.toBeNull();
    expect(addBtn?.disabled).toBe(false);
    // Figma 7.1: the single "Agregar prueba" button leads with a "+" icon.
    expect(addBtn?.querySelector('generic-icon')).not.toBeNull();

    addBtn?.click();
    fixture.detectChanges();

    expect(store.cards().length).toBe(1);
    expect(store.cards()[0].typeId).toBe('methods');
  });

  it('puts the tests help beside the section heading, not inside it', () => {
    fixture.detectChanges();

    const trigger = host.querySelector<HTMLButtonElement>(
      '.test-cards-section .title-row app-help-hint button',
    );
    expect(trigger?.getAttribute('aria-label')).toBe('Ayuda: Pruebas');
    expect(trigger?.closest('h1, h2, h3, h4, h5, h6, generic-title')).toBeNull();
  });

  it('puts the heading and its subtitle on the left of the add and split actions', () => {
    fixture.detectChanges();

    const head = host.querySelector('.test-totals-head');
    expect(head?.querySelector('.test-totals-title .title-row generic-title')).not.toBeNull();
    expect(
      head?.querySelector('.test-totals-title [data-testid="totals-subtitle"]'),
    ).not.toBeNull();
    expect(head?.querySelector('.test-totals-split [data-testid="split-evenly"]')).not.toBeNull();
    expect(head?.querySelector('.test-totals-split [data-testid="add-card"]')).not.toBeNull();
  });

  it('labels each section instance with its own title id', () => {
    const other = TestBed.createComponent(TestCardsSectionComponent);
    other.detectChanges();
    fixture.detectChanges();

    const ids = [fixture, other].map(instance => {
      const element = instance.nativeElement as HTMLElement;
      const labelledBy = element.querySelector('section')?.getAttribute('aria-labelledby') ?? '';
      expect(element.querySelector(`generic-title[id="${labelledBy}"]`)).not.toBeNull();
      return labelledBy;
    });
    expect(ids[0]).not.toBe(ids[1]);
  });

  it('lists the profile card types and adds a card named after the count', async () => {
    await loadProfiles();

    host.querySelector<HTMLButtonElement>('generic-dropdown button')?.click();
    fixture.detectChanges();
    const items = Array.from(document.querySelectorAll<HTMLButtonElement>('[role="menuitem"]'));
    expect(items.map(item => item.textContent?.trim())).toEqual([
      'Métodos específicos',
      'Clase completa',
    ]);
    items[1].click();
    fixture.detectChanges();

    expect(store.cards().map(card => card.typeId)).toEqual(['class']);
    expect(store.cards().map(card => card.name)).toEqual(['Prueba 1']);
    expect(host.querySelectorAll('app-test-card').length).toBe(1);
  });

  it('has no move controls and no announcement of a move', async () => {
    await loadProfiles();
    store.addCard('methods', 'Primera');
    store.addCard('methods', 'Segunda');
    fixture.detectChanges();

    expect(host.querySelector('[data-act="up"], [data-act="down"]')).toBeNull();
    expect(host.textContent).not.toContain('movida a la posición');
  });

  it('splits evenly so every test weighs the same: 33.33333 x 3', async () => {
    await loadProfiles();
    store.addCard('methods', 'Uno');
    store.addCard('methods', 'Dos');
    store.addCard('methods', 'Tres');
    fixture.detectChanges();

    host.querySelector<HTMLButtonElement>('[data-testid="split-evenly"] button')?.click();

    fixture.detectChanges();

    expect(store.cards().map(card => card.points)).toEqual([33.33333, 33.33333, 33.33333]);
    const weights = Array.from(
      host.querySelectorAll<HTMLInputElement>('.field-weight-input input'),
      input => input.value,
    );
    expect(weights).toEqual(['33.33333', '33.33333', '33.33333']);
    expect(host.querySelector('[data-testid="weights-sum-error"]')).toBeNull();
    expect(host.querySelector('[data-testid="points-percentage"]')).toBeNull();
  });

  it('shows the sum error with how much is over, and clears it once the weights add up to 100', async () => {
    await loadProfiles();
    store.addCard('methods', 'Uno');
    store.addCard('methods', 'Dos');
    const [first, second] = store.cards().map(card => card.uid);
    store.updateCard(first, { points: 51 });
    store.updateCard(second, { points: 50 });
    fixture.detectChanges();

    expect(host.querySelector('[data-testid="weights-sum-error"]')?.textContent?.trim()).toBe(
      'Los pesos suman 101 %: sobra 1 %. Corregilos o usá «Repartir en partes iguales».',
    );

    store.updateCard(second, { points: 49 });
    fixture.detectChanges();
    expect(host.querySelector('[data-testid="weights-sum-error"]')).toBeNull();
  });

  it('blocks adding a test at the cap of 100 and says why', async () => {
    await loadProfiles();
    for (let index = 0; index < 100; index++) {
      store.addCard('methods', `Prueba ${index}`);
    }
    fixture.detectChanges();

    expect(store.cards().length).toBe(100);
    expect(fixture.componentInstance.addDisabledReason()).not.toBe('');
    store.addCard('methods', 'Una más');
    expect(store.cards().length).toBe(100);
  });

  it('offers the private test classes of the template files in the cards', async () => {
    fixture.componentRef.setInput('testFiles', [
      {
        path: 'tests/src/test/java/ar/edu/utn/dijkstra/BasicDijkstraTest.java',
        content: 'class BasicDijkstraTest { @Test void testGrafoVacio() {} }',
      },
      { path: 'src/test/java/ar/edu/utn/visible/PublicTest.java', content: 'class PublicTest {}' },
    ]);
    await loadProfiles();
    store.addCard('class', 'Uno');
    fixture.detectChanges();

    host
      .querySelector<HTMLElement>('app-class-methods-selector [data-testid="class-combobox"] input')
      ?.click();
    fixture.detectChanges();
    const options = Array.from(
      host.querySelectorAll('app-class-methods-selector .tpi-combobox-option'),
    ).map(option => option.textContent?.trim());
    expect(options).toContain('ar.edu.utn.dijkstra.BasicDijkstraTest');
    expect(options).not.toContain('ar.edu.utn.visible.PublicTest');
    http.verify();
  });

  it('validates each component card with the dialect of its own test file', async () => {
    fixture.componentRef.setInput('language', {
      javaTestSelectors: true,
      gradingProfile: 'java21-junit',
    });
    fixture.componentRef.setInput('testFiles', [
      {
        path: 'tests/components/api/src/test/java/ar/edu/utn/OrdersTest.java',
        content: 'class OrdersTest { @Test void placesOrder() {} }',
      },
      {
        path: 'tests/components/web/src/sum.spec.ts',
        content: "it('adds, but slowly', () => {});",
      },
    ]);
    await loadProfiles();
    store.markAllTouched();
    store.addCard('methods', 'Node');
    store.updateCard(store.cards()[0].uid, {
      className: 'src/sum.spec.ts',
      methods: ['adds, but slowly'],
    });
    store.addCard('methods', 'Java');
    store.updateCard(store.cards()[1].uid, {
      className: 'ar.edu.utn.OrdersTest',
      methods: ['placesOrder'],
    });
    fixture.detectChanges();

    const cards = Array.from(host.querySelectorAll<HTMLElement>('app-test-card'));
    expect(cards).toHaveLength(2);
    expect(cards[0].textContent).toContain('adds, but slowly');
    expect(cards[0].textContent).not.toContain('no es un nombre de método válido');
    expect(cards[1].textContent).not.toContain('no es un nombre de método válido');
  });

  it('shows the manual-class notice once for all the cards, not once per card', async () => {
    await loadProfiles();
    store.addCard('class', 'Uno');
    store.addCard('class', 'Dos');
    fixture.detectChanges();

    expect(host.querySelectorAll('[data-testid="manual-notice"]').length).toBe(1);
    expect(host.querySelectorAll('app-test-card generic-callout[tone="warning"]').length).toBe(0);
  });

  it('switches the cards to typed names when the template has no private test class', async () => {
    await loadProfiles();
    store.addCard('class', 'Uno');
    fixture.detectChanges();

    expect(host.querySelector('app-class-methods-selector select')).toBeNull();
    expect(host.textContent).toContain(
      'La plantilla no tiene clases de test privadas (tests/src/test/java); escribí los nombres a mano.',
    );
  });

  it('shows the unsupported warning and locks editing when the suites cannot be cards', async () => {
    await loadProfiles();

    store.applyGradingYaml(
      [
        'schemaVersion: 1',
        'profile: java21-junit',
        'suites:',
        '  - scoring: proportional',
        '    select:',
        '      classes:',
        '        - a.B',
        '        - a.C',
        '',
      ].join('\n'),
    );
    fixture.detectChanges();

    const callout = host.querySelector('generic-callout[tone="warning"]');
    expect(callout?.textContent).toContain(
      'Este grading.yml tiene pruebas que el formulario no puede editar',
    );
    expect(callout?.textContent).toContain(
      'Editalo desde el archivo tests/grading.yml; el formulario no lo va a sobrescribir.',
    );
    expect(host.querySelector<HTMLButtonElement>('[data-testid="add-card"] button')?.disabled).toBe(
      true,
    );
    expect(host.querySelector('generic-dropdown')).toBeNull();
    expect(host.querySelector('app-test-totals')).toBeNull();
    expect(host.textContent).not.toContain('Todavía no hay pruebas');
  });

  describe('Sandbox validation (HU-8.3-T9)', () => {
    const SANDBOX_422 = {
      code: 'SANDBOX_INVALID_GRADING_CONFIG',
      detail: 'server detail that must never be shown',
      params: { errorCount: 5 },
      errors: [
        { field: 'schemaVersion', code: 'VALIDATION_INVALID_VALUE', params: { rule: 'REQUIRED' } },
        {
          field: 'suites[1].select.classes',
          code: 'VALIDATION_INVALID_VALUE',
          params: { rule: 'OVERLAP', otherSuiteIndex: 0 },
        },
        {
          field: 'suites',
          code: 'VALIDATION_INVALID_VALUE',
          params: { rule: 'POINTS_SUM', expected: 100, actual: 90 },
        },
      ],
    };

    async function validateWith422(): Promise<void> {
      await loadProfiles();
      store.addCard('class', 'Uno');
      store.addCard('class', 'Dos');
      // Both select the same class, so the overlap has no local error hiding it.
      for (const card of store.cards()) {
        store.updateCard(card.uid, { className: 'ar.edu.utn.SharedTest', points: 50 });
      }
      store.resetValidation('yaml-1');
      fixture.detectChanges();

      store.markAllTouched();
      store.validateGradingYaml();
      http
        .expectOne(request => request.url.endsWith('/grading/config/validate'))
        .flush(SANDBOX_422, { status: 422, statusText: 'Unprocessable Entity' });
      fixture.detectChanges();
    }

    const cards = (): HTMLElement[] => Array.from(host.querySelectorAll('app-test-card'));

    it('shows the overlap on the right card and filters redundant POINTS_SUM under totals-server-errors', async () => {
      await validateWith422();

      // A POINTS_SUM the local weights did not catch stays visible (defense in depth, see
      // `displayedServerErrors`): what this region must not carry is the overlap, which the card
      // shows on the test that repeats another one.
      expect(host.querySelector('[data-testid="totals-server-errors"]')?.textContent).not.toContain(
        'Se solapa',
      );
      expect(cards()[0].textContent).not.toContain('Se solapa');
      expect(cards()[1].textContent).toContain('Se solapa con la prueba 1');
      expect(host.querySelector('[data-testid="totals-overlaps"]')?.textContent).toContain(
        'tests repetidos entre pruebas: 1',
      );
    });

    it('lists the general errors above the tests and says how many more there are', async () => {
      await validateWith422();

      const general = host.querySelector('[data-testid="general-server-errors"]');
      expect(general?.textContent).toContain('schemaVersion');
      expect(general?.textContent).toContain('Este campo es obligatorio.');
      expect(general?.textContent).toContain('Hay 2 errores más que el Sandbox no detalló.');
      expect(host.textContent).not.toContain('server detail');
    });

    it('shows a visibility error under the control and stores the new choice, clearing it', async () => {
      await loadProfiles();
      store.addCard('class', 'Uno');
      store.updateCard(store.cards()[0].uid, { className: 'ar.edu.utn.FooTest', points: 100 });
      store.resetValidation('yaml-1');
      fixture.detectChanges();
      store.markAllTouched();
      store.validateGradingYaml();
      http
        .expectOne(request => request.url.endsWith('/grading/config/validate'))
        .flush(
          {
            code: 'SANDBOX_INVALID_GRADING_CONFIG',
            params: { errorCount: 1 },
            errors: [
              {
                field: 'suites[0].visibility',
                code: 'VALIDATION_INVALID_VALUE',
                params: { rule: 'UNKNOWN_VISIBILITY', allowed: ['tests', 'status', 'score'] },
              },
            ],
          },
          { status: 422, statusText: 'Unprocessable Entity' },
        );
      fixture.detectChanges();

      const selector = (): Element | null => cards()[0].querySelector('app-visibility-selector');
      expect(selector()?.querySelector('.tpi-err')?.textContent).toContain(
        'Visibilidad no válida. Opciones: tests, status, score.',
      );

      selector()?.querySelector<HTMLInputElement>('input[type="radio"][value="score"]')?.click();
      fixture.detectChanges();

      expect(store.cards()[0].visibility).toBe('score');
      expect(selector()?.querySelector('.tpi-err')).toBeNull();
    });

    it('clears the overlap of a card when its class is edited', async () => {
      await validateWith422();
      const classInput = cards()[1].querySelector<HTMLInputElement>(
        'app-class-methods-selector generic-input input',
      );
      if (!classInput) {
        throw new Error('class input not rendered');
      }

      classInput.value = 'ar.edu.utn.OtherTest';
      classInput.dispatchEvent(new Event('input'));
      fixture.detectChanges();

      expect(cards()[1].textContent).not.toContain('Se solapa');
      expect(store.cards()[1].className).toBe('ar.edu.utn.OtherTest');
      expect(host.querySelector('[data-testid="general-server-errors"]')?.textContent).toContain(
        'schemaVersion',
      );
    });
  });
});

describe('TestCardsSectionComponent when the language changes', () => {
  it('rewrites why a card cannot be added in the new language', async () => {
    TestBed.configureTestingModule({
      imports: [TestCardsSectionComponent],
      providers: [provideHttpClient(), provideHttpClientTesting(), provideLangTaggedI18n()],
    });
    const fixture = TestBed.createComponent(TestCardsSectionComponent);
    fixture.detectChanges();

    await TestBed.inject(I18nPort).setLang('en');
    fixture.detectChanges();

    expect(fixture.componentInstance.addDisabledReason()).toBe(
      '[en] Elegí un perfil de ejecución para agregar pruebas.',
    );
  });
});

describe('TestCardsSectionComponent nouns', () => {
  function create(
    language: { javaTestSelectors: boolean; gradingProfile: string | null },
    testFiles: { path: string; content: string }[],
  ): TestCardsSectionComponent {
    TestBed.configureTestingModule({
      imports: [TestCardsSectionComponent],
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        provideFakeI18n(spanishSubset('autoGrading', 'grading', 'core.helpHint')),
      ],
    });
    const fixture = TestBed.createComponent(TestCardsSectionComponent);
    fixture.componentRef.setInput('language', language);
    fixture.componentRef.setInput('testFiles', testFiles);
    fixture.detectChanges();
    return fixture.componentInstance;
  }

  it('names Vitest test files and tests as files and tests, even with a test tree', () => {
    const section = create({ javaTestSelectors: false, gradingProfile: 'node22-vitest' }, [
      { path: 'tests/hidden/index.spec.js', content: "it('adds', () => {});" },
    ]);

    expect(section.classNoun()).toBe('archivo');
    expect(section.methodNoun()).toBe('test');
  });

  it('keeps naming Java test classes and methods as classes and methods', () => {
    const section = create({ javaTestSelectors: true, gradingProfile: 'java21-junit' }, [
      {
        path: 'tests/src/test/java/ar/edu/utn/OrdersTest.java',
        content: 'class OrdersTest { @Test void placesOrder() {} }',
      },
    ]);

    expect(section.classNoun()).toBe('clase');
    expect(section.methodNoun()).toBe('método');
  });
});

describe('TestCardsSectionComponent card type names', () => {
  function profiles(cardTypes: { id: string; label: string }[]): GradingProfilesWire {
    return {
      profiles: [
        {
          id: 'p',
          display_name: 'P',
          desktop_toolchain_image: null,
          card_types: cardTypes.map(item => ({ ...item, selectors: [] })),
          limits: {
            default_timeout_sec: 120,
            max_timeout_sec: 120,
            timeout_options_sec: [120],
            default_memory_mb: 1024,
            max_memory_mb: 1024,
            memory_options_mb: [1024],
          },
        },
      ],
    };
  }

  async function create(
    language: { javaTestSelectors: boolean; gradingProfile: string | null },
    cardTypes: { id: string; label: string }[],
    testFiles: { path: string; content: string }[] = [
      {
        path: 'tests/src/test/java/ar/edu/utn/OrdersTest.java',
        content: 'class OrdersTest { @Test void placesOrder() {} }',
      },
    ],
  ): Promise<TestCardsSectionComponent> {
    TestBed.configureTestingModule({
      imports: [TestCardsSectionComponent],
      providers: [provideHttpClient(), provideHttpClientTesting(), provideLangTaggedI18n()],
    });
    const fixture = TestBed.createComponent(TestCardsSectionComponent);
    const http = TestBed.inject(HttpTestingController);
    const store = TestBed.inject(AutoGradingStore);
    fixture.componentRef.setInput('language', language);
    fixture.componentRef.setInput('testFiles', testFiles);
    store.loadProfiles();
    store.profilesStatus();
    TestBed.tick();
    http.expectOne(request => request.url.endsWith('/grading/profiles')).flush(profiles(cardTypes));
    await new Promise(resolve => setTimeout(resolve));
    TestBed.tick();
    fixture.detectChanges();
    return fixture.componentInstance;
  }

  const BACKEND = [
    { id: 'methods', label: 'Methods (backend)' },
    { id: 'class', label: 'Class (backend)' },
  ];
  const JAVA = { javaTestSelectors: true, gradingProfile: 'java21-junit' };
  const VITEST = { javaTestSelectors: false, gradingProfile: 'node22-vitest' };

  afterEach(() => {
    TestBed.inject(AutoGradingStore).reset();
  });

  it('names the card types with class wording for a Java profile', async () => {
    const section = await create(JAVA, BACKEND);

    expect(section.typeLabels().get('class')).toBe('Clase completa');
    expect(section.typeLabels().get('methods')).toBe('Métodos específicos');
    expect(section.addItems().map(item => item.label)).toEqual([
      'Métodos específicos',
      'Clase completa',
    ]);
  });

  it('keeps class wording for a Java profile whose test classes are typed by hand', async () => {
    const section = await create(JAVA, BACKEND, []);

    expect(section.typeLabels().get('class')).toBe('Clase completa');
    expect(section.typeLabels().get('methods')).toBe('Métodos específicos');
  });

  it('names the card types with file wording for a Vitest profile', async () => {
    const section = await create(VITEST, BACKEND);

    expect(section.typeLabels().get('class')).toBe('Archivo completo');
    expect(section.typeLabels().get('methods')).toBe('Tests específicos');
  });

  it('keeps the backend label of an unknown card type', async () => {
    const section = await create(JAVA, [{ id: 'custom', label: 'Custom (backend)' }]);

    expect(section.typeLabels().get('custom')).toBe('Custom (backend)');
    expect(section.addItems().map(item => item.label)).toEqual(['Custom (backend)']);
  });

  it('rewrites the card type names when the language changes', async () => {
    const section = await create(JAVA, BACKEND);
    expect(section.typeLabels().get('class')).toBe('Clase completa');

    await TestBed.inject(I18nPort).setLang('en');

    expect(section.typeLabels().get('class')).toBe('[en] Clase completa');
    expect(section.addItems()[0].label).toBe('[en] Métodos específicos');
  });
});
