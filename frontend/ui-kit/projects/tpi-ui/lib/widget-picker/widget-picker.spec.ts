import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import {
  GenericWidgetPicker,
  GenericWidgetPickerOption,
  GenericWidgetPickerSelection,
} from './widget-picker';

const OPTIONS: GenericWidgetPickerOption[] = [
  { id: 'challenges', title: 'Desafíos pendientes', description: 'Próximos cierres por curso' },
  { id: 'calendar', title: 'Calendario', sizes: ['medium', 'large'] },
  { id: 'backpack', title: 'Mochila' },
];

@Component({
  imports: [GenericWidgetPicker],
  template: `
    <generic-widget-picker
      [options]="options"
      [preview]="withPreview ? preview : null"
      [labels]="labels"
      (add)="added.push($event)"
    />
    <ng-template #preview let-option let-size="size">
      <span class="sample">{{ option.id }}:{{ size }}</span>
    </ng-template>
  `,
})
class Host {
  options: readonly GenericWidgetPickerOption[] = OPTIONS;
  withPreview = true;
  labels = {};
  added: GenericWidgetPickerSelection[] = [];
}

describe('GenericWidgetPicker', () => {
  function render(setup: (host: Host) => void = () => undefined) {
    const fixture = TestBed.createComponent(Host);
    setup(fixture.componentInstance);
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;
    const heads = () => Array.from(el.querySelectorAll('.head')) as HTMLButtonElement[];
    const open = (index: number) => {
      heads()[index].click();
      fixture.detectChanges();
    };
    return { fixture, el, heads, open };
  }

  it('should list every option closed, with its description', () => {
    const { el, heads } = render();
    expect(heads().map(head => head.querySelector('.title')?.textContent?.trim())).toEqual([
      'Desafíos pendientes',
      'Calendario',
      'Mochila',
    ]);
    expect(el.querySelector('.description')?.textContent?.trim()).toBe(
      'Próximos cierres por curso',
    );
    expect(el.querySelector('.panel')).toBeNull();
    expect(heads().every(head => head.getAttribute('aria-expanded') === 'false')).toBe(true);
    expect(heads().every(head => head.hasAttribute('aria-controls'))).toBe(false);
  });

  it('should open one row at a time and wire aria-controls to its panel', () => {
    const { el, heads, open } = render();
    open(0);
    const panel = el.querySelector('.panel') as HTMLElement;
    expect(heads()[0].getAttribute('aria-expanded')).toBe('true');
    expect(heads()[0].getAttribute('aria-controls')).toBe(panel.id);

    open(2);
    expect(el.querySelectorAll('.panel').length).toBe(1);
    expect(heads()[0].getAttribute('aria-expanded')).toBe('false');
    expect(heads()[2].getAttribute('aria-expanded')).toBe('true');

    open(2);
    expect(el.querySelector('.panel')).toBeNull();
  });

  it('should offer the three sizes by default, starting on mini', () => {
    const { el, open } = render();
    open(0);
    const buttons = Array.from(el.querySelectorAll('.tpi-seg button'));
    expect(buttons.map(button => button.textContent?.trim())).toEqual(['Mini', 'Medio', 'Grande']);
    expect(buttons[0].getAttribute('aria-pressed')).toBe('true');
    expect(el.querySelector('.tpi-seg')?.getAttribute('aria-label')).toBe(
      'Tamaño de Desafíos pendientes',
    );
  });

  it('should only offer the sizes the option admits', () => {
    const { el, open } = render();
    open(1);
    const buttons = Array.from(el.querySelectorAll('.tpi-seg button'));
    expect(buttons.map(button => button.textContent?.trim())).toEqual(['Medio', 'Grande']);
    expect(buttons[0].getAttribute('aria-pressed')).toBe('true');
  });

  it('should fall back to every supported size when none of the supplied sizes are valid', () => {
    const { fixture, el, open } = render(host => {
      host.options = [{ id: 'bad option', title: 'Invalid', sizes: ['small' as never] }];
    });
    open(0);
    expect(
      Array.from(el.querySelectorAll('.tpi-seg button')).map(button => button.textContent?.trim()),
    ).toEqual(['Mini', 'Medio', 'Grande']);
    (el.querySelector('.panel generic-button button') as HTMLButtonElement).click();
    expect(fixture.componentInstance.added).toEqual([{ id: 'bad option', size: 'mini' }]);
  });

  it('should encode option ids into whitespace-free panel ids', () => {
    const { el, heads, open } = render(host => {
      host.options = [{ id: 'space id', title: 'Spaced' }];
    });
    open(0);
    const panel = el.querySelector('.panel') as HTMLElement;
    expect(panel.id).not.toMatch(/\s/);
    expect(heads()[0].getAttribute('aria-controls')).toBe(panel.id);
  });

  it('should show the preview for the size picked and keep it out of reach', () => {
    const { fixture, el, open } = render();
    open(0);
    const preview = () => el.querySelector('.preview') as HTMLElement;
    expect(preview().textContent?.trim()).toBe('challenges:mini');
    expect(preview().getAttribute('aria-hidden')).toBe('true');
    expect(preview().hasAttribute('inert')).toBe(true);

    (el.querySelectorAll('.tpi-seg button')[2] as HTMLButtonElement).click();
    fixture.detectChanges();
    expect(preview().textContent?.trim()).toBe('challenges:large');
    expect(preview().getAttribute('data-size')).toBe('large');
  });

  it('should show no preview without a template', () => {
    const { el, open } = render(host => (host.withPreview = false));
    open(0);
    expect(el.querySelector('.preview')).toBeNull();
  });

  it('should emit the option and size picked when adding', () => {
    const { fixture, el, open } = render();
    open(0);
    (el.querySelectorAll('.tpi-seg button')[1] as HTMLButtonElement).click();
    fixture.detectChanges();
    const add = el.querySelector('.panel generic-button button') as HTMLButtonElement;
    expect(add.getAttribute('aria-label')).toBe('Agregar Desafíos pendientes, tamaño Medio');
    add.click();
    expect(fixture.componentInstance.added).toEqual([{ id: 'challenges', size: 'medium' }]);
  });

  it('should remember the size of each row separately', () => {
    const { fixture, el, open } = render();
    open(0);
    (el.querySelectorAll('.tpi-seg button')[2] as HTMLButtonElement).click();
    fixture.detectChanges();
    open(2);
    expect(el.querySelector('.tpi-seg button[aria-pressed="true"]')?.textContent?.trim()).toBe(
      'Mini',
    );
    open(0);
    expect(el.querySelector('.tpi-seg button[aria-pressed="true"]')?.textContent?.trim()).toBe(
      'Grande',
    );
  });

  it('should show the empty message when nothing is left to add', () => {
    const { el } = render(host => (host.options = []));
    expect(el.querySelector('.list')).toBeNull();
    expect(el.querySelector('generic-empty-state')?.textContent).toContain(
      'Ya agregaste todos los widgets.',
    );
  });

  it('should override the texts with labels', () => {
    const { el, open } = render(host => (host.labels = { add: 'Add' }));
    open(0);
    expect(el.querySelector('.panel generic-button')?.textContent?.trim()).toBe('Add');
  });

  it('supports Bento footprints (2x1, 1x1, 2x2) and hides the size toggle when only 1 size is allowed', () => {
    const { fixture, el, open } = render(h => {
      h.options = [
        { id: 'calendar', title: 'Calendario', sizes: ['2x2', '1x1'] },
        { id: 'backpack', title: 'Mochila', sizes: ['1x1'] },
      ];
    });

    open(0);
    const radios = el.querySelectorAll<HTMLButtonElement>('.tpi-seg button');
    expect(Array.from(radios).map(r => r.textContent?.trim())).toEqual(['2×2', '1×1']);
    radios[1].click();
    fixture.detectChanges();
    el.querySelector<HTMLButtonElement>('.panel generic-button button')!.click();
    expect(fixture.componentInstance.added).toEqual([{ id: 'calendar', size: '1x1' }]);

    open(1);
    expect(el.querySelector('.panel generic-segmented')).toBeNull();
    el.querySelector<HTMLButtonElement>('.panel generic-button button')!.click();
    expect(fixture.componentInstance.added[1]).toEqual({ id: 'backpack', size: '1x1' });
  });
});
