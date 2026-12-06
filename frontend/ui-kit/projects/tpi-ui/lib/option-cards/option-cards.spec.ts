import { OverlayContainer } from '@angular/cdk/overlay';
import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { GenericOptionCards } from './option-cards';
import { GenericOptionCard } from './option-cards.models';

const OPTIONS: GenericOptionCard[] = [
  { value: 'practice', title: 'Práctico', description: 'Ejercicios guiados', tag: 'Rápido' },
  { value: 'theory', title: 'Teórico', item: 'shield', itemTier: 2 },
  { value: 'llm', title: 'Con LLM', disabled: true, disabledReason: 'No disponible' },
];

describe('GenericOptionCards', () => {
  function setup(inputs: Record<string, unknown> = {}) {
    const fixture = TestBed.createComponent(GenericOptionCards);
    fixture.componentRef.setInput('name', 'challenge-type');
    fixture.componentRef.setInput('label', 'Tipo de desafío');
    fixture.componentRef.setInput('options', OPTIONS);
    for (const [key, value] of Object.entries(inputs)) fixture.componentRef.setInput(key, value);
    fixture.detectChanges();
    const radios: HTMLInputElement[] = Array.from(
      fixture.nativeElement.querySelectorAll('input[type=radio]'),
    );
    return { fixture, radios };
  }

  it('should name the group for assistive technology', () => {
    expect(setup().fixture.nativeElement.querySelector('legend').textContent).toContain(
      'Tipo de desafío',
    );
  });

  it('should render one radio per option sharing the same name', () => {
    const { radios } = setup();
    expect(radios.length).toBe(3);
    expect(radios.every(r => r.name === 'challenge-type')).toBe(true);
  });

  it('should check only the selected option', () => {
    const { radios } = setup({ value: 'theory' });
    expect(radios.map(r => r.checked)).toEqual([false, true, false]);
  });

  it('should update the value model when an option is chosen', () => {
    const { fixture, radios } = setup();
    radios[0].click();
    expect(fixture.componentInstance.value()).toBe('practice');
  });

  it('should keep disabled options in the group with aria-disabled instead of native disabled', () => {
    const { radios } = setup();
    expect(radios[2].disabled).toBe(false);
    expect(radios[2].getAttribute('aria-disabled')).toBe('true');
    expect(radios[0].hasAttribute('aria-disabled')).toBe(false);
  });

  it('should link the disabled reason with aria-describedby using unique ids', () => {
    const a = setup();
    const b = setup();
    const reasonA = a.fixture.nativeElement.querySelector('.tpi-tpl-reason') as HTMLElement;
    const reasonB = b.fixture.nativeElement.querySelector('.tpi-tpl-reason') as HTMLElement;
    expect(reasonA.textContent).toContain('No disponible');
    expect(a.radios[2].getAttribute('aria-describedby')).toContain(reasonA.id);
    expect(reasonA.id).not.toBe(reasonB.id);
  });

  it('should ignore clicks on a disabled option', () => {
    const { fixture, radios } = setup({ value: 'practice' });
    radios[2].click();
    fixture.detectChanges();
    expect(fixture.componentInstance.value()).toBe('practice');
    expect(radios[2].checked).toBe(false);
  });

  describe('keyboard', () => {
    function press(radio: HTMLInputElement, key: string) {
      radio.dispatchEvent(new KeyboardEvent('keydown', { key, bubbles: true, cancelable: true }));
    }

    it('should skip disabled options and wrap with the arrow keys', () => {
      const { fixture, radios } = setup({ value: 'theory' });
      press(radios[1], 'ArrowDown');
      expect(fixture.componentInstance.value()).toBe('practice');
      press(radios[0], 'ArrowUp');
      expect(fixture.componentInstance.value()).toBe('theory');
      press(radios[1], 'ArrowRight');
      expect(fixture.componentInstance.value()).toBe('practice');
      press(radios[0], 'ArrowLeft');
      expect(fixture.componentInstance.value()).toBe('theory');
    });

    it('should ignore arrow keys pressed with a modifier', () => {
      const { fixture, radios } = setup({ value: 'theory' });
      for (const modifier of ['altKey', 'ctrlKey', 'metaKey', 'shiftKey']) {
        const event = new KeyboardEvent('keydown', {
          key: 'ArrowDown',
          bubbles: true,
          cancelable: true,
          [modifier]: true,
        });
        radios[1].dispatchEvent(event);
        expect(event.defaultPrevented).toBe(false);
        expect(fixture.componentInstance.value()).toBe('theory');
      }
    });

    it('should use the checked enabled option as the only tab stop', () => {
      const { radios } = setup({ value: 'theory' });
      expect(radios.map(r => r.tabIndex)).toEqual([-1, 0, -1]);
    });

    it('should fall back to the first enabled option when none is selected', () => {
      expect(setup().radios.map(r => r.tabIndex)).toEqual([0, -1, -1]);
    });

    it('should fall back to the first enabled option when the selected one is disabled', () => {
      expect(setup({ value: 'llm' }).radios.map(r => r.tabIndex)).toEqual([0, -1, -1]);
    });

    it('should do nothing when every option is disabled', () => {
      const all = OPTIONS.map(o => ({ ...o, disabled: true }));
      const { fixture, radios } = setup({ options: all });
      press(radios[0], 'ArrowDown');
      expect(fixture.componentInstance.value()).toBeUndefined();
      expect(radios.every(r => r.tabIndex === -1)).toBe(true);
    });
  });

  it('should render the title, the description and the tag of an option', () => {
    const card: HTMLElement = setup().fixture.nativeElement.querySelectorAll('.tpi-tpl-card')[0];
    expect(card.querySelector('.tpi-tpl-name')?.textContent).toContain('Práctico');
    expect(card.querySelector('.tpi-tpl-blurb')?.textContent).toContain('Ejercicios guiados');
    expect(card.textContent).toContain('Rápido');
  });

  it('should prefer the pixel-art item over an icon as card art', () => {
    const card: HTMLElement = setup().fixture.nativeElement.querySelectorAll('.tpi-tpl-card')[1];
    expect(card.querySelector('generic-item-icon')).toBeTruthy();
  });

  describe('density', () => {
    it('should keep the comfortable layout by default', () => {
      const { fixture } = setup();
      expect(fixture.nativeElement.querySelector('.tpi-tpl-grid.compact')).toBeNull();
    });

    it('should switch to the compact layout without changing the radio semantics', () => {
      const { fixture, radios } = setup({ density: 'compact', value: 'practice' });
      expect(fixture.nativeElement.querySelector('.tpi-tpl-grid.compact')).not.toBeNull();
      expect(fixture.nativeElement.querySelector('fieldset legend').textContent).toContain(
        'Tipo de desafío',
      );
      expect(radios.length).toBe(3);
      expect(radios.map(r => r.tabIndex)).toEqual([0, -1, -1]);
      expect(radios[0].getAttribute('aria-describedby')).toBeTruthy();
      radios[1].click();
      expect(fixture.componentInstance.value()).toBe('theory');
    });

    it('should shrink the card art in compact density', () => {
      const comfortable = setup().fixture.nativeElement.querySelector('generic-item-icon');
      const compact = setup({ density: 'compact' }).fixture.nativeElement.querySelector(
        'generic-item-icon',
      );
      const size = (el: HTMLElement) => el.querySelector('[style], svg, canvas, img')?.outerHTML;
      expect(size(compact)).not.toBe(size(comfortable));
    });
  });

  describe('info popover', () => {
    const settle = async (fixture: { detectChanges(): void; whenStable(): Promise<unknown> }) => {
      fixture.detectChanges();
      await fixture.whenStable();
      fixture.detectChanges();
    };
    const infoButtons = (root: HTMLElement) =>
      Array.from(root.querySelectorAll<HTMLButtonElement>('.tpi-popover-trigger'));

    it('should keep descriptions inline and render no info buttons by default', () => {
      const { fixture } = setup();
      expect(infoButtons(fixture.nativeElement)).toEqual([]);
      expect(fixture.nativeElement.querySelector('.tpi-tpl-blurb')).not.toBeNull();
    });

    it('should render a named info button only for options with a description', () => {
      const { fixture } = setup({ infoLabel: 'Más información' });
      const buttons = infoButtons(fixture.nativeElement);
      expect(buttons.map(b => b.getAttribute('aria-label'))).toEqual(['Más información: Práctico']);
      expect(buttons[0].type).toBe('button');
    });

    it('should keep the info button outside the radio label and the description for screen readers', () => {
      const { fixture, radios } = setup({ infoLabel: 'Más información' });
      const [button] = infoButtons(fixture.nativeElement);
      expect(button.closest('label')).toBeNull();
      const description = fixture.nativeElement.querySelector(
        `#${radios[0].getAttribute('aria-describedby')}`,
      ) as HTMLElement;
      expect(description.textContent).toContain('Ejercicios guiados');
      expect(description.classList).toContain('tpi-sr-only');
    });

    it('should keep the info button in the compact density', () => {
      const { fixture } = setup({ infoLabel: 'Más información', density: 'compact' });
      const card = fixture.nativeElement.querySelector('.tpi-tpl-card.has-info') as HTMLElement;
      expect(fixture.nativeElement.querySelector('.tpi-tpl-grid.compact')).not.toBeNull();
      expect(card).not.toBeNull();
      expect(infoButtons(fixture.nativeElement).length).toBe(1);
    });

    it('should not select the option when the info button is activated', async () => {
      const { fixture, radios } = setup({ infoLabel: 'Más información', value: 'theory' });
      infoButtons(fixture.nativeElement)[0].click();
      await settle(fixture);
      expect(fixture.componentInstance.value()).toBe('theory');
      expect(radios[0].checked).toBe(false);
    });

    it('should open the description in a popover and return focus to the trigger on Escape', async () => {
      const { fixture } = setup({ infoLabel: 'Más información' });
      document.body.appendChild(fixture.nativeElement);
      const overlay = TestBed.inject(OverlayContainer).getContainerElement();
      const button = infoButtons(fixture.nativeElement)[0];
      button.focus();
      button.click();
      await settle(fixture);

      const panel = overlay.querySelector('[role=dialog]') as HTMLElement;
      expect(panel.textContent).toContain('Ejercicios guiados');
      expect(panel.getAttribute('aria-label')).toBe('Práctico');
      expect(button.getAttribute('aria-expanded')).toBe('true');

      panel.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
      await settle(fixture);
      expect(overlay.querySelector('[role=dialog]')).toBeNull();
      expect(document.activeElement).toBe(button);
      fixture.nativeElement.remove();
    });
  });

  it('should only mark the group as tone-selected when opted in', () => {
    expect(setup().fixture.nativeElement.querySelector('.group.tone-selected')).toBeNull();
    const { fixture } = setup({ tone: 'selected' });
    expect(fixture.nativeElement.querySelector('.group.tone-selected')).toBeTruthy();
  });

  describe('custom art and columns', () => {
    @Component({
      imports: [GenericOptionCards],
      template: `
        <ng-template #stars><svg class="custom-art" viewBox="0 0 24 24"></svg></ng-template>
        <generic-option-cards
          name="level"
          label="Nivel"
          density="compact"
          [columns]="3"
          [options]="[
            { value: 'a', title: 'A', art: stars, icon: 'scroll' },
            { value: 'b', title: 'B' },
          ]"
        />
      `,
    })
    class ArtHost {}

    it('should render the art template inside an aria-hidden .ic instead of the icon', () => {
      const fixture = TestBed.createComponent(ArtHost);
      fixture.detectChanges();
      const ic = fixture.nativeElement.querySelector('.ic') as HTMLElement;
      expect(ic.getAttribute('aria-hidden')).toBe('true');
      expect(ic.querySelector('svg.custom-art')).toBeTruthy();
      expect(ic.querySelector('generic-icon')).toBeNull();
      expect(fixture.nativeElement.querySelectorAll('.ic').length).toBe(1);
    });

    it('should apply columns to the grid, even with density="compact"', () => {
      const compactOnly = setup({ density: 'compact' }).fixture.nativeElement.querySelector(
        '.tpi-tpl-grid',
      ) as HTMLElement;
      expect(getComputedStyle(compactOnly).gridTemplateColumns).toBe('minmax(0, 1fr)');

      const fixture = TestBed.createComponent(ArtHost);
      fixture.detectChanges();
      const grid = fixture.nativeElement.querySelector('.tpi-tpl-grid') as HTMLElement;
      expect(grid.classList.contains('compact')).toBe(true);
      expect(grid.classList.contains('has-columns')).toBe(true);
      expect(grid.style.getPropertyValue('--cols')).toBe('3');
      const template = getComputedStyle(grid).gridTemplateColumns;
      expect(template).toContain('auto-fit');
      expect(template).not.toBe('minmax(0, 1fr)');
    });

    it('should ignore non-numeric or non-positive columns silently', () => {
      const { fixture } = setup({ columns: Number.NaN });
      const grid = fixture.nativeElement.querySelector('.tpi-tpl-grid') as HTMLElement;
      expect(grid.classList.contains('has-columns')).toBe(false);
      fixture.componentRef.setInput('columns', 0);
      fixture.detectChanges();
      expect(grid.classList.contains('has-columns')).toBe(false);
    });

    it('should not touch the grid layout without columns', () => {
      const { fixture } = setup();
      const grid = fixture.nativeElement.querySelector('.tpi-tpl-grid') as HTMLElement;
      expect(grid.classList.contains('has-columns')).toBe(false);
      expect(grid.style.getPropertyValue('--cols')).toBe('');
    });
  });
});
