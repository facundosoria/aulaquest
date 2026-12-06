import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { it } from 'vitest';

import { caseConverterInterceptor } from '../../../../core/interceptors/case-converter.interceptor';
import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import {
  fakeLanguageCatalog,
  provideFakeLanguageCatalog,
} from '../../practical-challenges/data-access/language-catalog-testing';
import { provideFakeAuthoringParameters } from '../../data-access/authoring-parameters.testing';
import { TechnologyOption } from '../../practical-challenges/data-access/technology-selection.models';
import { TechnologySelectionStore } from '../../practical-challenges/data-access/technology-selection.store';
import { ChallengeDefinitionCardComponent } from './challenge-definition-card.component';

const elementOf = (fixture: ComponentFixture<ChallengeDefinitionCardComponent>): HTMLElement =>
  fixture.nativeElement as HTMLElement;

describe('ChallengeDefinitionCardComponent', () => {
  let fixture: ComponentFixture<ChallengeDefinitionCardComponent>;
  let component: ChallengeDefinitionCardComponent;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [ChallengeDefinitionCardComponent],
      providers: [
        provideSpanishI18n(),
        provideFakeLanguageCatalog(),
        provideFakeAuthoringParameters(),
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
        TechnologySelectionStore,
      ],
    }).compileComponents();
    fixture = TestBed.createComponent(ChallengeDefinitionCardComponent);
    component = fixture.componentInstance;
    fixture.detectChanges();
  });

  it('has no opening or deadline controls', () => {
    const root = elementOf(fixture);

    expect(root.querySelector('generic-date-field')).toBeNull();
    expect(root.querySelector('generic-time-field')).toBeNull();
    expect(root.querySelector('#opensMode')).toBeNull();
    expect(root.querySelector('#dueMode')).toBeNull();
  });

  it('keeps the full challenge title available when the heading is visually shortened', () => {
    component.title.set('A very long challenge title that does not fit in the card header');
    fixture.detectChanges();

    const heading = elementOf(fixture).querySelector<HTMLHeadingElement>('#hChallenge');
    expect(heading?.textContent?.trim()).toBe(component.title());
    expect(heading?.closest('generic-tooltip')).not.toBeNull();
    expect(heading?.hasAttribute('title')).toBe(false);
  });

  it('keeps the difficulty beside the type when the node wizard asks the practical fields later (issue #2284)', () => {
    fixture.componentRef.setInput('hidePracticalFields', true);
    fixture.detectChanges();

    const side = elementOf(fixture).querySelector('.def-side');
    expect(side?.querySelector('.type-seg')).not.toBeNull();
    expect(side?.textContent).toContain('Dificultad');
    expect(side?.querySelector('#modality')).toBeNull();

    fixture.debugElement
      .query(By.css('.def-side generic-carousel'))
      .triggerEventHandler('valueChange', 'ADVANCED');
    expect(component.difficulty()).toBe('ADVANCED');
  });

  it('hides practical fields for theoretical challenges', () => {
    component.type.set('THEORETICAL');
    fixture.detectChanges();

    expect(elementOf(fixture).querySelector('.practical-only')).toBeNull();
  });

  it('asks for the modality of an SQL challenge too, which can be a query or an inline type', () => {
    component.programmingLanguage.set('JAVA');
    fixture.detectChanges();
    expect(elementOf(fixture).querySelector('#modality')).not.toBeNull();

    component.programmingLanguage.set('SQL');
    fixture.detectChanges();
    expect(elementOf(fixture).querySelector('#modality')).not.toBeNull();
    expect(elementOf(fixture).querySelector('app-technology-selector')).not.toBeNull();
  });

  it('disables both type options when the type is locked', () => {
    fixture.componentRef.setInput('isTypeLocked', true);
    fixture.detectChanges();

    expect(component.typeOptions().every(option => option.disabled)).toBe(true);
  });

  describe('technology selection', () => {
    const option = (id: string, overrides: Partial<TechnologyOption> = {}): TechnologyOption => ({
      id,
      name: id,
      language: null,
      kind: 'backend',
      available: true,
      reason: null,
      combinations: [],
      ...overrides,
    });
    const boxes = (): HTMLButtonElement[] =>
      Array.from(
        elementOf(fixture).querySelectorAll<HTMLButtonElement>(
          'app-technology-selector button.technology-card',
        ),
      );

    it('replaces the separate language and frontend selects with one group of checkboxes', () => {
      fakeLanguageCatalog().options.set([option('java'), option('angular', { kind: 'frontend' })]);
      fixture.detectChanges();

      const root = elementOf(fixture);
      expect(root.querySelector('#language')).toBeNull();
      expect(root.querySelector('#frontendKind')).toBeNull();
      expect(root.querySelector('app-technology-selector fieldset legend')).not.toBeNull();
      const selector = root.querySelector('app-technology-selector');
      const summary = selector?.querySelector('app-technology-composition-summary');
      const group = selector?.querySelector('.group');
      expect(summary).not.toBeNull();
      if (!summary || !group) throw new Error('Technology summary or group is missing');
      expect(
        summary.compareDocumentPosition(group) & Node.DOCUMENT_POSITION_FOLLOWING,
      ).toBeTruthy();
      expect(boxes().length).toBe(2);
    });

    it('hands every tick to the selection, which asks the backend about the whole pick', () => {
      const store = TestBed.inject(TechnologySelectionStore);
      fakeLanguageCatalog().options.set([option('java'), option('angular', { kind: 'frontend' })]);
      fixture.detectChanges();

      boxes()[1]?.click();
      boxes()[0]?.click();
      fixture.detectChanges();

      expect(store.selection()).toEqual(['java', 'angular']);
      expect(boxes().every(box => box.getAttribute('aria-pressed') === 'true')).toBe(true);
    });

    it('keeps difficulty, modality and the full-width technologies together on one practical card', () => {
      fakeLanguageCatalog().options.set([option('java'), option('sql', { kind: 'neutral' })]);
      fixture.detectChanges();

      const root = elementOf(fixture);
      const difficulty = root.querySelector('generic-carousel');
      const technologies = root.querySelector('.field.practical-only.full');
      expect(difficulty).not.toBeNull();
      expect(root.querySelector('#modality')).not.toBeNull();
      expect(technologies?.querySelector('app-technology-selector')).not.toBeNull();
      // Difficulty is a half-width cell above the full-width technologies, never pushed below them.
      expect(difficulty?.closest('.field')?.classList.contains('full')).toBe(false);
      expect(
        difficulty!.compareDocumentPosition(technologies!) & Node.DOCUMENT_POSITION_FOLLOWING,
      ).toBeTruthy();
    });

    it('stacks type, difficulty and modality in one side column, apart from the full-width technologies', () => {
      fakeLanguageCatalog().options.set([option('java')]);
      fixture.detectChanges();

      const root = elementOf(fixture);
      const side = root.querySelector('.def-side');
      expect(side?.querySelector('.type-seg')).not.toBeNull();
      expect(side?.querySelector('generic-carousel')).not.toBeNull();
      expect(side?.querySelector('#modality')).not.toBeNull();
      // The technologies stay a sibling cell of the grid, never squeezed into the side column.
      expect(side?.querySelector('app-technology-selector')).toBeNull();
      const technologies = root.querySelector('.field.practical-only.full');
      expect(technologies?.parentElement).toBe(side?.parentElement);
      expect(
        side!.compareDocumentPosition(technologies!) & Node.DOCUMENT_POSITION_FOLLOWING,
      ).toBeTruthy();
    });

    it('lists SQL in its own named group inside the same card, found without leaving it', () => {
      fakeLanguageCatalog().options.set([option('java'), option('sql', { kind: 'neutral' })]);
      fixture.detectChanges();

      const group = elementOf(fixture).querySelectorAll('app-technology-selector .group')[1];
      expect(group?.querySelector('button.technology-card')).not.toBeNull();
    });

    it('picks SQL on its own right away when nothing is ticked', () => {
      const store = TestBed.inject(TechnologySelectionStore);
      fakeLanguageCatalog().options.set([option('java'), option('sql-query', { kind: 'neutral' })]);
      fixture.detectChanges();
      boxes()[1]?.click();
      fixture.detectChanges();
      expect(store.selection()).toEqual(['sql-query']);
      expect(elementOf(fixture).querySelector('generic-callout[role="alert"]')).toBeNull();
    });

    it('uses SQL as H2 beside Java without changing the other selection', () => {
      const store = TestBed.inject(TechnologySelectionStore);
      fakeLanguageCatalog().options.set([
        option('java', { language: 'JAVA' }),
        option('angular', { kind: 'frontend' }),
        option('sql-query', { kind: 'neutral' }),
        option('h2', { kind: 'persistence' }),
      ]);
      store.toggle('java', true);
      store.toggle('angular', true);
      fixture.detectChanges();
      boxes()[2]?.click();
      fixture.detectChanges();
      expect(store.selection()).toEqual(['java', 'angular', 'h2']);
      expect(boxes()[2]?.querySelector('.card-role')?.textContent?.trim()).toBe('Persistencia');
      expect(elementOf(fixture).querySelector('generic-callout[role="alert"]')).toBeNull();
    });

    it('blocks SQL beside a non-Java technology without changing the selection', () => {
      const store = TestBed.inject(TechnologySelectionStore);
      fakeLanguageCatalog().options.set([
        option('csharp', { language: 'CSHARP' }),
        option('sql-query', { kind: 'neutral' }),
        option('h2', { kind: 'persistence' }),
      ]);
      store.toggle('csharp', true);
      fixture.detectChanges();
      boxes()[1]?.click();
      fixture.detectChanges();
      expect(boxes()[1]?.getAttribute('aria-disabled')).toBe('true');
      boxes()[1]?.focus();
      fixture.detectChanges();
      expect(elementOf(fixture).querySelector('.feedback')?.textContent).toContain(
        'marcá Java primero',
      );
      expect(store.selection()).toEqual(['csharp']);
    });

    it('uses SQL as the H2 database of a Java project and drops it when Java is unticked', () => {
      const store = TestBed.inject(TechnologySelectionStore);
      fakeLanguageCatalog().options.set([
        option('java', { language: 'JAVA' }),
        option('sql-query', { kind: 'neutral' }),
        option('h2', { kind: 'persistence' }),
      ]);
      store.toggle('java', true);
      fixture.detectChanges();
      expect(boxes().length).toBe(2);
      boxes()[1]?.click();
      fixture.detectChanges();
      expect(store.selection()).toEqual(['java', 'h2']);
      expect(boxes()[1]?.getAttribute('aria-pressed')).toBe('true');
      boxes()[0]?.click();
      fixture.detectChanges();
      expect(store.selection()).toEqual([]);
      expect(elementOf(fixture).textContent).toContain(
        'Se desmarcó la base H2 porque requiere Java',
      );
    });

    it('shows the catalog reason when H2 is unavailable beside Java', () => {
      const store = TestBed.inject(TechnologySelectionStore);
      fakeLanguageCatalog().options.set([
        option('java', { language: 'JAVA' }),
        option('sql-query', { kind: 'neutral' }),
        option('h2', { kind: 'persistence', available: false, reason: 'Falta la plantilla base' }),
      ]);
      store.toggle('java', true);
      fixture.detectChanges();
      boxes()[1]?.focus();
      fixture.detectChanges();
      expect(boxes()[1]?.getAttribute('aria-disabled')).toBe('true');
      expect(elementOf(fixture).querySelector('.feedback')?.textContent).toContain(
        'Falta la plantilla base',
      );
      boxes()[1]?.click();
      expect(store.selection()).toEqual(['java']);
    });

    it('shows an unavailable technology disabled with the reason the catalog published', () => {
      fakeLanguageCatalog().options.set([
        option('java'),
        option('csharp', { name: 'C#', available: false, reason: 'No toolchain' }),
      ]);
      fixture.detectChanges();

      expect(boxes()[1]?.getAttribute('aria-disabled')).toBe('true');
      boxes()[1]?.focus();
      fixture.detectChanges();
      expect(elementOf(fixture).querySelector('.feedback')?.textContent).toContain('No toolchain');
    });

    describe('under a type that shows one file', () => {
      const LANGUAGES = [
        option('java', { name: 'Java', language: 'JAVA' }),
        option('angular', {
          name: 'Angular',
          language: 'TYPESCRIPT',
          framework: 'angular',
          kind: 'frontend',
        }),
      ];
      it('picks one language with pressed cards, blocks a framework and says the challenge is solved in the browser', () => {
        const store = TestBed.inject(TechnologySelectionStore);
        fakeLanguageCatalog().options.set(LANGUAGES);
        store.challengeType.set('BUG_HUNTING');
        fixture.detectChanges();

        expect(boxes().length).toBe(2);
        expect(boxes()[1]?.getAttribute('aria-disabled')).toBe('true');
        expect(
          elementOf(fixture)
            .querySelectorAll('app-technology-selector li')[1]
            ?.querySelector('.card-role')
            ?.textContent?.trim(),
        ).toBe('No disponible');
        const summary = fixture.debugElement.query(
          debug => debug.name === 'app-technology-composition-summary',
        ).componentInstance as { inline: () => boolean };
        expect(summary.inline()).toBe(true);
      });

      it('says which technologies it removed when the type takes a single language', () => {
        const store = TestBed.inject(TechnologySelectionStore);
        fakeLanguageCatalog().options.set(LANGUAGES);
        store.challengeType.set('ALGORITHMS_WITH_AUTOMATIC_TESTS');
        store.toggle('java', true);
        store.toggle('angular', true);
        fixture.detectChanges();
        expect(elementOf(fixture).querySelector('generic-callout')).toBeNull();

        store.challengeType.set('CODE_COMPLETION');
        fixture.detectChanges();
        TestBed.tick();
        fixture.detectChanges();

        expect(store.selection()).toEqual(['java']);
        expect(elementOf(fixture).querySelector('generic-callout')?.textContent).toContain(
          'Se quitó Angular',
        );
      });
    });

    it('does not fall back to a language of its own when the catalog is empty', () => {
      fakeLanguageCatalog().options.set([]);
      fixture.detectChanges();

      expect(boxes().length).toBe(0);
      expect(elementOf(fixture).textContent).toContain('Elegí al menos una tecnología');
    });
  });

  describe('web stacks', () => {
    const STACKS_URL = '/api/practical-challenge/technology-catalog/composition-capabilities';

    /** A catalog entry, so the card can name the technology of each stack. */
    const backend = (id: string, name: string): TechnologyOption => ({
      id,
      name,
      language: null,
      kind: 'backend',
      available: true,
      reason: null,
      combinations: [],
    });

    /** Serves the capability model the platform publishes and lets the card render it. */
    async function serveStacks(webStacks: readonly object[] | undefined): Promise<void> {
      fixture.detectChanges();
      const http = TestBed.inject(HttpTestingController);
      http.expectOne(STACKS_URL).flush({
        max_components: 3,
        capabilities: [],
        ...(webStacks ? { web_stacks: webStacks } : {}),
      });
      fixture.detectChanges();
      await Promise.resolve();
      fixture.detectChanges();
    }

    const SPRING = {
      stack_id: 'java-spring-boot-h2',
      technology_id: 'java',
      framework: 'spring_boot',
      persistence: 'jpa_h2',
      mode: 'server',
      available: true,
    };
    const JAVALIN = {
      stack_id: 'java-javalin-h2',
      technology_id: 'java',
      framework: 'javalin',
      persistence: 'jpa_h2',
      mode: 'server',
      available: false,
      unavailable_reason: 'TEMPLATE_PIN_MISSING',
    };

    it('offers the backend stacks the platform publishes, below the technology selection', async () => {
      fakeLanguageCatalog().options.set([backend('java', 'Java')]);
      await serveStacks([SPRING, JAVALIN]);

      const root = elementOf(fixture);
      const selector = root.querySelector('app-web-stack-selector');
      expect(selector).not.toBeNull();
      expect(selector?.textContent).toContain('Spring Boot');
      expect(selector?.textContent).toContain('Java · JPA + H2 en memoria');
      expect(selector?.textContent).toContain('Al stack le falta la plantilla verificada.');
      expect(
        root.querySelector('app-technology-selector')!.compareDocumentPosition(selector!) &
          Node.DOCUMENT_POSITION_FOLLOWING,
      ).toBeTruthy();
    });

    it('shows no stack selector when the platform offers none', async () => {
      await serveStacks(undefined);

      expect(elementOf(fixture).querySelector('app-web-stack-selector')).toBeNull();
    });

    it('shows no stack selector for a theoretical challenge', () => {
      component.type.set('THEORETICAL');
      fixture.detectChanges();
      fixture.detectChanges();

      expect(elementOf(fixture).querySelector('app-web-stack-selector')).toBeNull();
    });

    it('shows no stack selector for a challenge solved in one file, which has no backend', async () => {
      await serveStacks([SPRING]);
      expect(elementOf(fixture).querySelector('app-web-stack-selector')).not.toBeNull();

      TestBed.inject(TechnologySelectionStore).challengeType.set('BUG_HUNTING');
      fixture.detectChanges();
      await Promise.resolve();
      fixture.detectChanges();

      expect(elementOf(fixture).querySelector('app-web-stack-selector')).toBeNull();
    });

    it('tells a failed stack read from a platform that offers none, and lets the professor ask again', async () => {
      const http = TestBed.inject(HttpTestingController);
      fixture.detectChanges();
      http.expectOne(STACKS_URL).flush('boom', { status: 500, statusText: 'Server error' });
      fixture.detectChanges();
      await Promise.resolve();
      fixture.detectChanges();

      const notice = elementOf(fixture).querySelector('app-web-stack-catalog-notice');
      expect(notice?.textContent).toContain('No se pudieron cargar los stacks del backend');
      expect(elementOf(fixture).querySelector('app-web-stack-selector')).toBeNull();

      notice?.querySelector<HTMLButtonElement>('generic-button button')?.click();
      fixture.detectChanges();
      await Promise.resolve();
      fixture.detectChanges();

      // The retry asks once: a failure is not a reason for the card to ask again on its own.
      http.expectOne(STACKS_URL);
    });

    it('reads no stack catalog while the card is read only', () => {
      const http = TestBed.inject(HttpTestingController);
      // The card created by the setup already asked once; a read-only one must not add a second.
      http.match(STACKS_URL);

      const readOnly = TestBed.createComponent(ChallengeDefinitionCardComponent);
      readOnly.componentRef.setInput('readOnly', true);
      readOnly.detectChanges();

      http.expectNone(STACKS_URL);
    });

    it('keeps the stack the author picks while its technology is in the selection', async () => {
      const store = TestBed.inject(TechnologySelectionStore);
      await serveStacks([SPRING, JAVALIN]);
      store.replace(['java']);
      fixture.detectChanges();

      const radio = fixture.debugElement
        .queryAll(By.css('app-web-stack-selector input[type="radio"]'))
        .find(input => (input.nativeElement as HTMLInputElement).value === 'java-spring-boot-h2');
      (radio!.nativeElement as HTMLInputElement).click();
      fixture.detectChanges();

      expect(store.chosenStackId()).toBe('java-spring-boot-h2');
    });
  });

  it('renders title and description errors with invalid field feedback', () => {
    fixture.componentRef.setInput('titleError', 'Completá el título.');
    fixture.componentRef.setInput('descriptionError', 'La descripción es demasiado larga.');
    fixture.detectChanges();

    const root = elementOf(fixture);
    expect(root.querySelector('#challenge-editor-errors')?.getAttribute('role')).toBe('alert');
    expect(root.textContent).toContain('Completá el título.');
    expect(root.textContent).toContain('La descripción es demasiado larga.');
  });

  it('picks the difficulty with the carousel, from its arrows and from the keyboard', () => {
    const root = elementOf(fixture);
    const carousel = root.querySelector<HTMLElement>('generic-carousel [role="listbox"]')!;
    const selected = (): string | undefined =>
      carousel.querySelector('[aria-selected="true"]')?.textContent?.trim();
    expect(carousel.getAttribute('aria-label')).toBe('Dificultad');
    expect(selected()).toBe('Medio');

    root.querySelector<HTMLButtonElement>('generic-carousel .arrow.next')!.click();
    fixture.detectChanges();
    expect(component.difficulty()).toBe('ADVANCED');
    expect(selected()).toBe('Difícil');

    carousel.dispatchEvent(new KeyboardEvent('keydown', { key: 'Home', bubbles: true }));
    fixture.detectChanges();
    expect(component.difficulty()).toBe('BASIC');
  });

  it('shows the difficulty as plain text, with no carousel, while the card is read only', () => {
    fixture.componentRef.setInput('readOnly', true);
    fixture.detectChanges();

    const root = elementOf(fixture);
    expect(root.querySelector('generic-carousel')).toBeNull();
    expect(root.querySelector('.difficulty-read')?.textContent?.trim()).toBeTruthy();
    expect(component.difficulty()).toBe('MEDIUM');
  });

  it('renders type and difficulty errors in accessible danger callouts', () => {
    fixture.componentRef.setInput('typeError', 'Elegí un tipo válido.');
    fixture.componentRef.setInput('difficultyError', 'Elegí una dificultad válida.');
    fixture.detectChanges();

    const alerts = elementOf(fixture).querySelectorAll('.err[role="alert"]');
    expect(alerts.length).toBe(2);
    expect(alerts[0].textContent).toContain('Elegí un tipo válido.');
    expect(alerts[1].textContent).toContain('Elegí una dificultad válida.');
  });

  describe('language catalog state', () => {
    it('offers no language and a retry when the catalog failed', () => {
      const catalog = fakeLanguageCatalog();
      catalog.languages.set([]);
      catalog.options.set([]);
      catalog.state.set('error');
      fixture.detectChanges();

      expect(
        elementOf(fixture).querySelector('app-language-catalog-notice generic-callout'),
      ).not.toBeNull();
      elementOf(fixture)
        .querySelector<HTMLButtonElement>('app-language-catalog-notice generic-button button')
        ?.click();
      expect(catalog.reloads()).toBe(1);
    });
  });
});
