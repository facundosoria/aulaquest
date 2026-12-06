import { Component, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';

import { GradingPlanRowComponent } from './grading-plan-row.component';

describe('GradingPlanRowComponent', () => {
  let fixture: ComponentFixture<GradingPlanRowComponent>;
  let changes: number[];
  const root = (): HTMLElement => fixture.nativeElement as HTMLElement;
  const weightInput = (): HTMLInputElement => root().querySelector('.weight-input input')!;
  const key = (target: HTMLElement, value: string): KeyboardEvent => {
    const event = new KeyboardEvent('keydown', { key: value, bubbles: true, cancelable: true });
    target.dispatchEvent(event);
    return event;
  };

  beforeEach(() => {
    changes = [];
    TestBed.configureTestingModule({ providers: [provideSpanishI18n()] });
    fixture = TestBed.createComponent(GradingPlanRowComponent);
    fixture.componentRef.setInput('name', 'Corrección');
    fixture.componentRef.setInput('description', 'Pasa las pruebas.');
    fixture.componentRef.setInput('weight', 60);
    fixture.componentInstance.weightChange.subscribe(value => changes.push(value));
    fixture.detectChanges();
  });

  it('shows the exact weight before the bar, both named after the evaluation', () => {
    const weight = root().querySelector('.row-weight')!;
    expect(weight.children[0].tagName.toLowerCase()).toBe('generic-input');
    expect(weight.children[1].tagName.toLowerCase()).toBe('app-rubric-weight-slider');
    expect(weightInput().value).toBe('60');
    expect(root().textContent).toContain('Peso de Corrección');
    expect(root().querySelector('[role="slider"]')?.getAttribute('aria-valuenow')).toBe('60');
  });

  it('accepts only digits and one separator in the weight', () => {
    const input = weightInput();
    expect(key(input, 'a').defaultPrevented).toBe(true);
    expect(key(input, '-').defaultPrevented).toBe(true);
    expect(key(input, '5').defaultPrevented).toBe(false);
    expect(key(input, ',').defaultPrevented).toBe(false);
    input.value = '5,5';
    expect(key(input, '.').defaultPrevented).toBe(true);
    expect(key(input, 'Backspace').defaultPrevented).toBe(false);
  });

  it('reads the weight once the box is left: leading zeros gone, two decimals, within range', () => {
    const input = weightInput();
    input.value = '0033,456';
    input.dispatchEvent(new FocusEvent('focusout', { bubbles: true }));
    expect(changes).toEqual([33.46]);
    expect(input.value).toBe('33,46');

    input.value = '250';
    input.dispatchEvent(new FocusEvent('focusout', { bubbles: true }));
    expect(changes).toEqual([33.46, 100]);
  });

  it('puts the weight back when the box is left empty', () => {
    const input = weightInput();
    input.value = '';
    input.dispatchEvent(new FocusEvent('focusout', { bubbles: true }));
    expect(changes).toEqual([]);
    expect(input.value).toBe('60');
  });

  it('opens and closes its body from the chevron, with the state exposed', () => {
    const toggle = root().querySelector<HTMLButtonElement>('.row-more button')!;
    const body = root().querySelector<HTMLElement>('.row-body')!;
    expect(toggle.getAttribute('aria-expanded')).toBe('false');
    expect(toggle.getAttribute('aria-controls')).toBe(body.id);
    expect(body.hidden).toBe(true);

    toggle.click();
    fixture.detectChanges();

    expect(fixture.componentInstance.expanded()).toBe(true);
    expect(toggle.getAttribute('aria-expanded')).toBe('true');
    expect(body.hidden).toBe(false);
    expect(root().querySelector('.row')!.classList).toContain('is-open');

    toggle.click();
    fixture.detectChanges();

    expect(toggle.getAttribute('aria-expanded')).toBe('false');
    expect(root().querySelector('.row')!.classList).not.toContain('is-open');
  });

  describe('click on the header', () => {
    const head = (): HTMLElement => root().querySelector('.row-head')!;
    const open = (): boolean => fixture.componentInstance.expanded();
    const press = (target: Element): void => {
      target.dispatchEvent(new PointerEvent('pointerdown', { bubbles: true }));
    };

    it('toggles from the name, the description, the dot and the empty header space', () => {
      const targets = ['.name-text', '.row-desc', '.dot', '.row-id', '.row-head'];
      targets.forEach((selector, index) => {
        const target = selector === '.row-head' ? head() : root().querySelector(selector)!;
        target.dispatchEvent(new MouseEvent('click', { bubbles: true }));
        expect(open())
          .withContext(selector)
          .toBe(index % 2 === 0);
      });
    });

    it('does not toggle from the weight box, the bar or the space between them', () => {
      for (const target of [
        weightInput(),
        root().querySelector('[role="slider"]')!,
        root().querySelector('.rail-area')!,
        root().querySelector('.row-weight')!,
      ]) {
        target.dispatchEvent(new MouseEvent('click', { bubbles: true }));
      }
      expect(open()).toBe(false);
    });

    it('does not toggle after a press that began on the bar and was released on the header', () => {
      const track = root().querySelector<HTMLElement>('[role="slider"]')!;
      // jsdom has no pointer capture.
      track.setPointerCapture = (): void => undefined;
      press(track);
      head().dispatchEvent(new MouseEvent('click', { bubbles: true }));
      expect(open()).toBe(false);

      // The next plain click works again.
      press(root().querySelector('.name-text')!);
      head().dispatchEvent(new MouseEvent('click', { bubbles: true }));
      expect(open()).toBe(true);
    });

    it('toggles once, not twice, from the chevron', () => {
      root().querySelector<HTMLButtonElement>('.row-more button')!.click();
      expect(open()).toBe(true);
    });

    it('does not toggle while text of the header is selected', () => {
      const range = document.createRange();
      range.selectNodeContents(root().querySelector('.row-desc')!);
      window.getSelection()!.removeAllRanges();
      window.getSelection()!.addRange(range);
      root()
        .querySelector('.row-desc')!
        .dispatchEvent(new MouseEvent('click', { bubbles: true }));
      expect(open()).toBe(false);

      window.getSelection()!.removeAllRanges();
      root()
        .querySelector('.row-desc')!
        .dispatchEvent(new MouseEvent('click', { bubbles: true }));
      expect(open()).toBe(true);
    });

    it('keeps the chevron as the keyboard control and the header out of the tab order', () => {
      expect(head().getAttribute('tabindex')).toBeNull();
      expect(head().getAttribute('role')).toBeNull();
    });
  });

  it('does not toggle from a button or link a host puts in the chips', () => {
    @Component({
      imports: [GradingPlanRowComponent],
      template: `
        <app-grading-plan-row name="A" [weight]="10" [(expanded)]="open">
          <span rowChips><button class="chip-button" type="button">chip</button></span>
        </app-grading-plan-row>
      `,
    })
    class HostComponent {
      readonly open = signal(false);
    }
    const host = TestBed.createComponent(HostComponent);
    host.detectChanges();
    const element = host.nativeElement as HTMLElement;
    element.querySelector<HTMLButtonElement>('.chip-button')!.click();
    expect(host.componentInstance.open()).toBe(false);
    element.querySelector<HTMLElement>('.name-text')!.click();
    expect(host.componentInstance.open()).toBe(true);
  });

  it('shows the stored weight again when the plan clamps or ignores the number typed', () => {
    // A lone item with auto-balance stays at 100: the parent keeps the weight as it was.
    fixture.componentRef.setInput('weight', 100);
    fixture.detectChanges();
    const input = weightInput();
    input.value = '50';
    input.dispatchEvent(new Event('input', { bubbles: true }));
    fixture.detectChanges();
    input.dispatchEvent(new FocusEvent('focusout', { bubbles: true }));
    fixture.detectChanges();

    expect(changes).toEqual([50]);
    expect(weightInput().value).toBe('100');
  });

  it('writes the weight with the decimal separator of the screen language', () => {
    fixture.componentRef.setInput('weight', 46.81);
    fixture.detectChanges();
    expect(weightInput().value).toBe('46,81');
  });
});
