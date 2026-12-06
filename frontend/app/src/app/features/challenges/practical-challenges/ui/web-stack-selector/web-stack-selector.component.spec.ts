import { ComponentFixture, TestBed } from '@angular/core/testing';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { WebStackOption } from '../../data-access/technology-selection.models';
import { NO_STACK_VALUE, WebStackSelectorComponent } from './web-stack-selector.component';

const SPRING: WebStackOption = {
  id: 'java-spring-boot-h2',
  technologyId: 'java',
  technology: 'Java',
  framework: 'spring_boot',
  persistence: 'jpa_h2',
  available: true,
  reasonCode: null,
};

const JAVALIN: WebStackOption = {
  id: 'java-javalin-h2',
  technologyId: 'java',
  technology: 'Java',
  framework: 'javalin',
  persistence: 'jpa_h2',
  available: false,
  reasonCode: 'TEMPLATE_PIN_MISSING',
};

const ASPNET: WebStackOption = {
  id: 'csharp-aspnet-core-sqlite',
  technologyId: 'csharp',
  technology: 'C#',
  framework: 'aspnet_core',
  persistence: 'efcore_sqlite',
  available: true,
  reasonCode: null,
};

describe('WebStackSelectorComponent', () => {
  let fixture: ComponentFixture<WebStackSelectorComponent>;
  let component: WebStackSelectorComponent;

  function root(): HTMLElement {
    return fixture.nativeElement as HTMLElement;
  }

  /** The radios of the group, in reading order: the card that clears the choice comes first. */
  function radios(
    target: ComponentFixture<WebStackSelectorComponent> = fixture,
  ): HTMLInputElement[] {
    return Array.from(
      (target.nativeElement as HTMLElement).querySelectorAll<HTMLInputElement>(
        'input[type="radio"]',
      ),
    );
  }

  /** The card of a radio: the label the person clicks to choose it. */
  function cardOf(radio: HTMLInputElement): HTMLElement {
    const card = radio.closest('label');
    if (!card) throw new Error('the radio is not wrapped by its card');
    return card;
  }

  /** Text the screen reader reads after the card name, from the ids the radio points at. */
  function describedTextOf(radio: HTMLInputElement): string {
    const ids = (radio.getAttribute('aria-describedby') ?? '').split(/\s+/).filter(Boolean);
    return ids
      .map(id => root().querySelector(`#${id}`)?.textContent?.trim() ?? '')
      .filter(Boolean)
      .join(' ');
  }

  function imagesOf(
    target: ComponentFixture<WebStackSelectorComponent> = fixture,
  ): HTMLImageElement[] {
    return Array.from((target.nativeElement as HTMLElement).querySelectorAll('img'));
  }

  /** The block that carries the size of the cards. */
  function section(): HTMLElement {
    const found = root().querySelector<HTMLElement>('section');
    if (!found) throw new Error('no selector block');
    return found;
  }

  /** The one grid the whole group shares. */
  function grid(): HTMLElement {
    const found = root().querySelector<HTMLElement>('fieldset.cards');
    if (!found) throw new Error('no cards grid');
    return found;
  }

  /** Style the browser resolved for an element of the group. */
  function styleOf(element: HTMLElement): CSSStyleDeclaration {
    return getComputedStyle(element);
  }

  /** A media query cannot narrow a track list: only a declared rule lays the cards out. */
  function tracksOf(element: HTMLElement): string {
    return styleOf(element).gridTemplateColumns.replaceAll(' ', '');
  }

  function setSize(size: 'md' | 'sm'): void {
    fixture.componentRef.setInput('size', size);
    fixture.detectChanges();
  }

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [WebStackSelectorComponent],
      providers: [provideSpanishI18n()],
    }).compileComponents();
    fixture = TestBed.createComponent(WebStackSelectorComponent);
    component = fixture.componentInstance;
    fixture.componentRef.setInput('stacks', [SPRING, JAVALIN]);
    fixture.detectChanges();
  });

  it('names each card after its framework, with the language and persistence spelled out', () => {
    const cards = radios().map(cardOf);

    expect(radios().map(radio => radio.value)).toEqual([
      NO_STACK_VALUE,
      'java-spring-boot-h2',
      'java-javalin-h2',
    ]);
    expect(cards[1]?.textContent).toContain('Spring Boot');
    expect(cards[1]?.textContent).toContain('Java · JPA + H2 en memoria');
  });

  it('shows ASP.NET Core for the .NET stack', () => {
    fixture.componentRef.setInput('stacks', [ASPNET]);
    fixture.detectChanges();

    const card = cardOf(radios()[1]);
    expect(card.textContent).toContain('ASP.NET Core');
    expect(card.textContent).toContain('C# · EF Core + SQLite en memoria');
  });

  it('says a stack has no database, for C# as much as for Java', () => {
    fixture.componentRef.setInput('stacks', [
      { ...SPRING, persistence: 'none' },
      { ...ASPNET, persistence: 'none' },
    ]);
    fixture.detectChanges();

    const cards = radios().map(cardOf);
    expect(cards[1]?.textContent).toContain('Java · sin base de datos');
    expect(cards[2]?.textContent).toContain('C# · sin base de datos');
  });

  it('reads a missing persistence as no database too', () => {
    fixture.componentRef.setInput('stacks', [{ ...SPRING, persistence: null }]);
    fixture.detectChanges();

    expect(cardOf(radios()[1]).textContent).toContain('Java · sin base de datos');
  });

  it('falls back to the language name when the stack publishes no framework', () => {
    fixture.componentRef.setInput('stacks', [
      { ...SPRING, framework: 'none', persistence: 'none' },
    ]);
    fixture.detectChanges();

    const card = cardOf(radios()[1]);
    expect(card.textContent).toContain('Java');
    expect(card.textContent).toContain('Java · sin base de datos');
  });

  it('never shows a wire value: an unknown framework falls back to the language', () => {
    fixture.componentRef.setInput('stacks', [
      { ...SPRING, framework: 'quarkus', persistence: 'rocksdb' },
    ]);
    fixture.detectChanges();

    const text = root().textContent ?? '';
    expect(cardOf(radios()[1]).textContent).toContain('Java · base de datos sin especificar');
    expect(text).not.toContain('quarkus');
    expect(text).not.toContain('rocksdb');
  });

  it('never shows the raw framework or persistence of a known stack', () => {
    fixture.componentRef.setInput('stacks', [SPRING, ASPNET]);
    fixture.detectChanges();

    const text = root().textContent ?? '';
    expect(text).toContain('Spring Boot');
    expect(text).toContain('ASP.NET Core');
    for (const raw of ['spring_boot', 'aspnet_core', 'jpa_h2', 'efcore_sqlite', 'none']) {
      expect(text).not.toContain(raw);
    }
  });

  it('draws the brand mark of each framework, so the two stacks are told apart at a glance', () => {
    fixture.componentRef.setInput('stacks', [SPRING, ASPNET]);
    fixture.detectChanges();

    const images = imagesOf();
    expect(images.map(image => image.getAttribute('src'))).toEqual([
      'assets/icons/spring.svg',
      'assets/icons/dotnet.svg',
    ]);
  });

  it('keeps the brand marks decorative for assistive technology', () => {
    fixture.componentRef.setInput('stacks', [SPRING, ASPNET]);
    fixture.detectChanges();

    for (const image of imagesOf()) {
      expect(image.getAttribute('alt')).toBe('');
      expect(image.getAttribute('aria-hidden')).toBe('true');
    }
    // The card title is the accessible name; the mark never adds a second one.
    expect(cardOf(radios()[1]).textContent).toContain('Spring Boot');
  });

  it('reserves the box of the mark, so the card does not move while the file loads', () => {
    fixture.componentRef.setInput('stacks', [SPRING, ASPNET]);
    fixture.detectChanges();

    for (const image of imagesOf()) {
      expect(image.getAttribute('width')).toBe('32');
      expect(image.getAttribute('height')).toBe('32');
    }
  });

  it('falls back to a neutral glyph when no brand mark names the stack', () => {
    fixture.componentRef.setInput('stacks', [
      { ...SPRING, framework: 'javalin' },
      { ...SPRING, id: 'java-plain-h2', framework: null },
    ]);
    fixture.detectChanges();

    expect(imagesOf().length).toBe(0);
    expect(radios().every(radio => !cardOf(radio).querySelector('img'))).toBe(true);
    expect(radios().length).toBe(3);
    // Every card keeps an art slot: without one the rows would not line up.
    expect(root().querySelectorAll('generic-icon').length).toBe(3);
  });

  it('offers a card that clears the choice and selects it while no stack is chosen', () => {
    expect(cardOf(radios()[0]).textContent).toContain('Sin stack específico');
    expect(radios()[0]?.checked).toBe(true);

    fixture.componentRef.setInput('value', 'java-spring-boot-h2');
    fixture.detectChanges();

    expect(radios()[1]?.checked).toBe(true);
    expect(radios()[0]?.checked).toBe(false);
  });

  it('reports no stack when the author picks the card that clears the choice', () => {
    const chosen: (string | null)[] = [];
    component.chosen.subscribe(id => chosen.push(id));
    fixture.componentRef.setInput('value', 'java-spring-boot-h2');
    fixture.detectChanges();

    radios()[0]?.click();
    fixture.detectChanges();

    expect(chosen).toEqual([null]);
  });

  it('disables the stacks the backend marks unavailable and translates the code it gave', () => {
    expect(radios()[0]?.getAttribute('aria-disabled')).toBeNull();
    expect(radios()[1]?.getAttribute('aria-disabled')).toBeNull();
    expect(radios()[2]?.getAttribute('aria-disabled')).toBe('true');
    expect(describedTextOf(radios()[2])).toContain('Al stack le falta la plantilla verificada.');
    expect(root().textContent).toContain('Al stack le falta la plantilla verificada.');
  });

  it('does not select a stack the platform marks unavailable', () => {
    const chosen: (string | null)[] = [];
    component.chosen.subscribe(id => chosen.push(id));

    radios()[2]?.click();
    fixture.detectChanges();

    expect(chosen).toEqual([]);
    expect(radios()[2]?.checked).toBe(false);
  });

  it('explains an unavailable code the screen does not know with a generic reason', () => {
    fixture.componentRef.setInput('stacks', [{ ...JAVALIN, reasonCode: 'SOMETHING_NEW' }]);
    fixture.detectChanges();

    expect(describedTextOf(radios()[1])).toContain('No disponible ahora');
  });

  it('explains an unavailable stack the backend gave no reason for', () => {
    fixture.componentRef.setInput('stacks', [{ ...JAVALIN, reasonCode: null }]);
    fixture.detectChanges();

    expect(describedTextOf(radios()[1])).toContain('No se ofrece para este tipo de desafío');
  });

  it('locks every stack while the form cannot be edited, keeping the reason of the unavailable ones', () => {
    fixture.componentRef.setInput('disabled', true);
    fixture.detectChanges();

    expect(radios().every(radio => radio.getAttribute('aria-disabled') === 'true')).toBe(true);
    expect(describedTextOf(radios()[1])).not.toContain('plantilla verificada');
    expect(describedTextOf(radios()[2])).toContain('Al stack le falta la plantilla verificada.');
  });

  it('reports the chosen stack and keeps the one it was given selected', () => {
    const chosen: (string | null)[] = [];
    component.chosen.subscribe(id => chosen.push(id));

    radios()[1]?.click();
    fixture.componentRef.setInput('value', 'java-spring-boot-h2');
    fixture.detectChanges();

    expect(chosen).toEqual(['java-spring-boot-h2']);
    expect(radios()[1]?.checked).toBe(true);
  });

  it('moves the choice with the arrow keys, skipping the stacks that cannot be picked', () => {
    const chosen: (string | null)[] = [];
    component.chosen.subscribe(id => chosen.push(id));
    fixture.componentRef.setInput('value', 'java-spring-boot-h2');
    fixture.detectChanges();

    radios()[1]?.focus();
    radios()[1]?.dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowDown', bubbles: true }));
    fixture.detectChanges();

    // The unavailable stack in between is skipped instead of trapping the keyboard.
    expect(chosen).toEqual([null]);
    expect(document.activeElement).toBe(radios()[0]);
  });

  it('wraps around with the arrow keys and goes back the other way', () => {
    const chosen: (string | null)[] = [];
    component.chosen.subscribe(id => chosen.push(id));
    fixture.componentRef.setInput('stacks', [SPRING, ASPNET]);
    fixture.componentRef.setInput('value', NO_STACK_VALUE);
    fixture.detectChanges();

    radios()[0]?.focus();
    radios()[0]?.dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowUp', bubbles: true }));
    fixture.detectChanges();
    expect(chosen).toEqual(['csharp-aspnet-core-sqlite']);
    expect(document.activeElement).toBe(radios()[2]);

    radios()[2]?.dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowDown', bubbles: true }));
    fixture.detectChanges();
    expect(chosen).toEqual(['csharp-aspnet-core-sqlite', null]);
    expect(document.activeElement).toBe(radios()[0]);
  });

  it('keeps one tab stop in the group, on the chosen card', () => {
    expect(radios().map(radio => radio.getAttribute('tabindex'))).toEqual(['0', '-1', '-1']);

    fixture.componentRef.setInput('value', 'java-spring-boot-h2');
    fixture.detectChanges();

    expect(radios().map(radio => radio.getAttribute('tabindex'))).toEqual(['-1', '0', '-1']);
  });

  it('names the group for assistive technology', () => {
    const group = root().querySelector('fieldset');
    expect(group).not.toBeNull();
    expect(group?.querySelector('legend')?.textContent?.trim()).toBe('Stack del backend');
    expect(root().querySelector('h3')?.textContent?.trim()).toBe('Stack del backend');
  });

  describe('select layout (new challenge wizard)', () => {
    function control(): HTMLSelectElement {
      const found = root().querySelector<HTMLSelectElement>('select');
      if (!found) throw new Error('no select');
      return found;
    }

    beforeEach(() => {
      fixture.componentRef.setInput('stacks', [SPRING, JAVALIN, ASPNET]);
      fixture.componentRef.setInput('layout', 'select');
      fixture.detectChanges();
    });

    it('draws one kit select instead of the radio cards, with «opcional» and the default hint', () => {
      expect(radios().length).toBe(0);
      expect(root().querySelector('fieldset')).toBeNull();
      expect(root().textContent).toContain('opcional');
      expect(root().textContent).toContain('Si no elegís, la plataforma usa su stack por defecto.');
    });

    it('names each option «framework · language · persistence» and disables the unavailable one', () => {
      const options = [...control().options].map(option => ({
        label: option.textContent?.trim(),
        disabled: option.disabled,
      }));

      expect(options[0]).toEqual({ label: 'Sin stack específico', disabled: false });
      expect(options[1]).toEqual({
        label: 'Spring Boot · Java · JPA + H2 en memoria',
        disabled: false,
      });
      expect(options[2]?.disabled).toBe(true);
      expect(options[2]?.label).toContain('Al stack le falta la plantilla verificada.');
      expect(options[3]?.label).toBe('ASP.NET Core · C# · EF Core + SQLite en memoria');
    });

    it('reports the stack picked in the select, and none for «Sin stack específico»', () => {
      const chosen: (string | null)[] = [];
      component.chosen.subscribe(value => chosen.push(value));

      control().value = ASPNET.id;
      control().dispatchEvent(new Event('change'));
      control().value = NO_STACK_VALUE;
      control().dispatchEvent(new Event('change'));

      expect(chosen).toEqual([ASPNET.id, null]);
    });

    it('draws the brand mark of the chosen stack beside the control, as decoration', () => {
      fixture.componentRef.setInput('value', ASPNET.id);
      fixture.detectChanges();

      const mark = root().querySelector<HTMLImageElement>('.pick-art img');
      expect(mark?.getAttribute('src')).toBe('assets/icons/dotnet.svg');
      expect(mark?.getAttribute('width')).toBe('20');
      expect(mark?.closest('[aria-hidden="true"]')).not.toBeNull();
    });
  });

  describe('compact size', () => {
    it('keeps the wizard card as it is at the default size', () => {
      expect(section().classList.contains('sm')).toBe(false);
      expect(imagesOf()[0]?.getAttribute('width')).toBe('32');
      expect(imagesOf()[0]?.getAttribute('height')).toBe('32');
      expect(cardOf(radios()[1]).textContent).toContain('Java · JPA + H2 en memoria');
    });

    it('draws one compact row per card when the dialog asks for the small size', () => {
      setSize('sm');

      expect(section().classList.contains('sm')).toBe(true);
      for (const image of imagesOf()) {
        expect(image.getAttribute('width')).toBe('24');
        expect(image.getAttribute('height')).toBe('24');
      }
      // The framework names the card and already implies the language, so the row keeps
      // the persistence only.
      const card = cardOf(radios()[1]);
      expect(card.querySelector('.name')?.textContent?.trim()).toBe('Spring Boot');
      expect(card.querySelector('.blurb')?.textContent?.trim()).toBe('JPA + H2 en memoria');
      expect(card.textContent).not.toContain('Java ·');
    });

    it('leaves the second line out when the stack has no database', () => {
      fixture.componentRef.setInput('stacks', [{ ...SPRING, persistence: 'none' }]);
      setSize('sm');

      const card = cardOf(radios()[1]);
      expect(card.textContent).toContain('Spring Boot');
      expect(card.querySelector('.blurb')).toBeNull();
      // With nothing to describe, the radio is not pointed at an empty node.
      expect(radios()[1]?.getAttribute('aria-describedby')).toBeNull();
    });

    it('lays the whole group out in two columns of rows, whatever the width', () => {
      // jsdom applies only the rules that are not behind a media query, so a size that
      // still relied on a viewport breakpoint could not resolve these values.
      setSize('sm');

      expect(styleOf(grid()).gridAutoFlow).toBe('row');
      expect(tracksOf(grid())).toBe('repeat(2,minmax(0,1fr))');
      expect(styleOf(cardOf(radios()[0])).minHeight).toBe('40px');
    });

    it('keeps the labelled group, the single tab stop and the arrow keys in the compact size', () => {
      const chosen: (string | null)[] = [];
      component.chosen.subscribe(id => chosen.push(id));
      setSize('sm');
      fixture.componentRef.setInput('value', 'java-spring-boot-h2');
      fixture.detectChanges();

      expect(grid().querySelector('legend')?.textContent?.trim()).toBe('Stack del backend');
      expect(radios().map(radio => radio.getAttribute('tabindex'))).toEqual(['-1', '0', '-1']);
      expect(describedTextOf(radios()[2])).toContain('Al stack le falta la plantilla verificada.');

      radios()[1]?.focus();
      radios()[1]?.dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowDown', bubbles: true }));
      fixture.detectChanges();

      expect(chosen).toEqual([null]);
      expect(document.activeElement).toBe(radios()[0]);
    });
  });

  it('keeps a stack that contradicts the pick visible, disabled and with its reason', () => {
    const chosen: (string | null)[] = [];
    component.chosen.subscribe(value => chosen.push(value));
    fixture.componentRef.setInput('reasons', { 'java-spring-boot-h2': 'TECHNOLOGY_REQUIRED' });
    fixture.detectChanges();

    const spring = radios()[1];
    expect(spring.getAttribute('aria-disabled')).toBe('true');
    expect(describedTextOf(spring)).toContain('Requiere Java');
    spring.click();
    expect(chosen).toEqual([]);
  });

  it('says why the challenge type refuses a stack', () => {
    fixture.componentRef.setInput('reasons', {
      'java-spring-boot-h2': 'CHALLENGE_TYPE_UNSUPPORTED',
    });
    fixture.detectChanges();

    expect(describedTextOf(radios()[1])).toContain(
      'Refactorización no admite un stack con H2 en memoria',
    );
  });

  it('gives each instance its own heading id and radio group, so two of them do not collide', () => {
    const second = TestBed.createComponent(WebStackSelectorComponent);
    second.componentRef.setInput('stacks', [SPRING]);
    second.detectChanges();

    const heading = (target: ComponentFixture<WebStackSelectorComponent>): string | null =>
      (target.nativeElement as HTMLElement).querySelector('h3')?.getAttribute('id') ?? null;

    expect(heading(fixture)).not.toBeNull();
    expect(heading(fixture)).not.toBe(heading(second));
    expect(radios()[0]?.name).not.toBe(radios(second)[0]?.name);
  });
});
