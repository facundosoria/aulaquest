import { ComponentFixture, TestBed } from '@angular/core/testing';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { WebStackOption } from '../../data-access/technology-selection.models';
import { WebStackChipsComponent } from './web-stack-chips.component';

const SPRING: WebStackOption = {
  id: 'java-spring-boot-h2',
  technologyId: 'java',
  technology: 'Java',
  framework: 'spring_boot',
  persistence: 'jpa_h2',
  available: true,
  reasonCode: null,
};

const SPRING_PLAIN: WebStackOption = {
  id: 'java-spring-boot',
  technologyId: 'java',
  technology: 'Java',
  framework: 'spring_boot',
  persistence: 'none',
  available: true,
  reasonCode: null,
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

describe('WebStackChipsComponent', () => {
  let fixture: ComponentFixture<WebStackChipsComponent>;
  const emitted: (string | null)[] = [];

  function setup(
    stacks: readonly WebStackOption[],
    value: string | null = null,
    disabled = false,
  ): void {
    TestBed.configureTestingModule({ providers: [provideSpanishI18n()] });
    fixture = TestBed.createComponent(WebStackChipsComponent);
    fixture.componentRef.setInput('stacks', stacks);
    fixture.componentRef.setInput('value', value);
    fixture.componentRef.setInput('disabled', disabled);
    fixture.componentRef.setInput('label', 'Stack de Java');
    emitted.length = 0;
    fixture.componentInstance.chosen.subscribe(id => emitted.push(id));
    fixture.detectChanges();
  }

  function root(): HTMLElement {
    return fixture.nativeElement as HTMLElement;
  }

  function radios(): HTMLInputElement[] {
    return Array.from(root().querySelectorAll<HTMLInputElement>('input[type="radio"]'));
  }

  it('renders the clear chip first and one chip per stack it receives', () => {
    setup([SPRING, ASPNET]);
    expect(radios().length).toBe(3);
    expect(radios().map(r => r.value)).toEqual(['__no_stack__', SPRING.id, ASPNET.id]);
  });

  it('names the group with the label it receives', () => {
    setup([SPRING]);
    const group = root().querySelector('[role="radiogroup"], fieldset');
    expect(group).not.toBeNull();
    expect(root().textContent).toContain('Stack de Java');
  });

  it('checks the chip of the value, and the clear chip when there is none', () => {
    setup([SPRING, ASPNET], ASPNET.id);
    expect(radios().map(r => r.checked)).toEqual([false, false, true]);
    fixture.componentRef.setInput('value', null);
    fixture.detectChanges();
    expect(radios().map(r => r.checked)).toEqual([true, false, false]);
  });

  it('emits the stack id when a chip is chosen and null for the clear chip', () => {
    setup([SPRING, ASPNET], SPRING.id);
    radios()[2]?.click();
    radios()[0]?.click();
    expect(emitted).toEqual([ASPNET.id, null]);
  });

  it('emits nothing while disabled', () => {
    setup([SPRING], null, true);
    radios()[1]?.click();
    radios()[1]?.dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowRight', bubbles: true }));
    expect(emitted).toEqual([]);
  });

  it('moves the choice with the arrow keys and wraps around', () => {
    setup([SPRING, ASPNET], ASPNET.id);
    radios()[2]?.dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowRight', bubbles: true }));
    radios()[0]?.dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowLeft', bubbles: true }));
    expect(emitted).toEqual([null, ASPNET.id]);
  });

  it('keeps the tab stop on the checked chip, else on the first one', () => {
    setup([SPRING, ASPNET], ASPNET.id);
    expect(radios().map(r => r.tabIndex)).toEqual([-1, -1, 0]);
    fixture.componentRef.setInput('value', null);
    fixture.detectChanges();
    expect(radios().map(r => r.tabIndex)).toEqual([0, -1, -1]);
  });

  it('shows a database badge only for stacks that carry a database', () => {
    setup([SPRING, SPRING_PLAIN, ASPNET]);
    const badges = Array.from(root().querySelectorAll('.badge')).map(b => b.textContent?.trim());
    expect(badges).toEqual(['H2', 'SQLite']);
  });

  it('names each chip with its framework and persistence', () => {
    setup([SPRING, ASPNET]);
    const names = radios().map(r => r.getAttribute('aria-label'));
    expect(names[1]).toContain('Spring Boot');
    expect(names[1]).toContain('H2');
    expect(names[2]).toContain('ASP.NET Core');
    expect(names[2]).toContain('SQLite');
  });

  it('draws the brand mark of the framework and a terminal glyph for an unknown one', () => {
    const unknown: WebStackOption = { ...SPRING, id: 'x', framework: 'javalin', persistence: null };
    setup([SPRING, ASPNET, unknown]);
    expect(Array.from(root().querySelectorAll('img')).map(i => i.getAttribute('src'))).toEqual([
      'assets/icons/spring.svg',
      'assets/icons/dotnet.svg',
    ]);
    expect(root().querySelectorAll('generic-icon').length).toBe(2);
  });

  it('writes the name of the chosen stack, or the default wording', () => {
    setup([SPRING], SPRING.id);
    const chosen = root().querySelector('.chosen-name')?.textContent ?? '';
    expect(chosen).toContain('Spring Boot');
    fixture.componentRef.setInput('value', null);
    fixture.detectChanges();
    expect(root().querySelector('.chosen-name')?.textContent).toContain('Por defecto');
  });

  it('goes back to the value it holds when the host does not take the pick', async () => {
    setup([SPRING], null);
    const spring = radios().find(radio => radio.value === SPRING.id);
    spring?.click();
    fixture.detectChanges();
    await fixture.whenStable();

    expect(emitted).toEqual([SPRING.id]);
    expect(radios().map(radio => radio.checked)).toEqual([true, false]);
  });
});
