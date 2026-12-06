import { By } from '@angular/platform-browser';
import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { GenericDropdown } from '../dropdown/dropdown';
import { GenericWidget } from './widget';

describe('GenericWidget', () => {
  function render(inputs: Record<string, unknown> = { title: 'Calificaciones' }) {
    const fixture = TestBed.createComponent(GenericWidget);
    for (const [name, value] of Object.entries(inputs)) {
      fixture.componentRef.setInput(name, value);
    }
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;
    const dropdown = fixture.debugElement.query(By.directive(GenericDropdown))
      ?.componentInstance as GenericDropdown | undefined;
    return { fixture, el, dropdown };
  }

  it('should render the title as a heading and no subtitle by default', () => {
    const { el } = render();
    expect(el.querySelector('h3')?.textContent?.trim()).toBe('Calificaciones');
    expect(el.querySelector('.widget-subtitle')).toBeNull();
  });

  it('should render the subtitle when given', () => {
    const { el } = render({ title: 'Encuestas pendientes', subtitle: 'Encuestas por responder' });
    expect(el.querySelector('.widget-subtitle')?.textContent?.trim()).toBe(
      'Encuestas por responder',
    );
  });

  it('should reflect the size on the host', () => {
    const { el, fixture } = render({ title: 'Mochila', size: 'large' });
    expect(el.getAttribute('data-size')).toBe('large');
    fixture.componentRef.setInput('size', 'medium');
    fixture.detectChanges();
    expect(el.getAttribute('data-size')).toBe('medium');
  });

  it('should offer resize and a danger remove entry by default', () => {
    const { dropdown } = render();
    expect(dropdown?.items()).toEqual([
      {
        id: 'resize',
        label: 'Cambiar tamaño',
        children: [
          { id: 'size:mini', label: 'Mini', checked: true },
          { id: 'size:medium', label: 'Medio', checked: false },
          { id: 'size:large', label: 'Grande', checked: false },
        ],
      },
      { id: 'remove', label: 'Quitar widget', danger: true },
    ]);
  });

  it('should tick the current size and offer only the sizes given', () => {
    const { dropdown } = render({ title: 'Calendario', size: 'large', sizes: ['medium', 'large'] });
    const children = dropdown?.items()[0].children;
    expect(children?.map(c => [c.id, c.checked])).toEqual([
      ['size:medium', false],
      ['size:large', true],
    ]);
  });

  it('should drop the resize entry with no sizes to offer', () => {
    const { dropdown } = render({ title: 'Calendario', sizes: [] });
    expect(dropdown?.items().map(i => i.id)).toEqual(['remove']);
  });

  it('should name the menu trigger after the widget', () => {
    const { el } = render({ title: 'Asistencia' });
    expect(el.querySelector('button')?.getAttribute('aria-label')).toBe('Opciones de Asistencia');
  });

  it('should hide the menu when neither action is available', () => {
    const { dropdown } = render({ title: 'Mochila', resizable: false, removable: false });
    expect(dropdown).toBeUndefined();
  });

  it('should only list the actions that are enabled', () => {
    const { dropdown } = render({ title: 'Mochila', resizable: false });
    expect(dropdown?.items().map(item => item.id)).toEqual(['remove']);
  });

  it('should emit sizeChange with the picked size and removed from the menu', () => {
    const { fixture, dropdown } = render();
    const sizes: string[] = [];
    let legacy = 0;
    let removed = 0;
    fixture.componentInstance.sizeChange.subscribe(size => sizes.push(size));
    fixture.componentInstance.resizeRequested.subscribe(() => legacy++);
    fixture.componentInstance.removed.subscribe(() => removed++);

    dropdown?.pick({ id: 'size:large', label: 'Grande', checked: false });
    dropdown?.pick({ id: 'remove', label: 'Quitar widget', danger: true });

    expect(sizes).toEqual(['large']);
    expect(legacy).toBe(1);
    expect(removed).toBe(1);
  });

  it('should use a quiet icon-only vertical-dots trigger', () => {
    const { dropdown } = render();
    expect(dropdown?.variant()).toBe('quiet');
    expect(dropdown?.iconOnly()).toBe(true);
    expect(dropdown?.iconOnlyIcon()).toBe('more-vertical');
  });

  it('should render no header button and no extra menu entry without actionLabel', () => {
    const { el, dropdown } = render({ title: 'Calificaciones', size: 'medium' });
    expect(el.querySelector('generic-button')).toBeNull();
    expect(dropdown?.items().map(item => item.id)).toEqual(['resize', 'remove']);
  });

  it('should put the action first in the menu in mini and render no button', () => {
    const { el, dropdown } = render({
      title: 'Calificaciones',
      size: 'mini',
      actionLabel: 'Ver calificaciones',
    });
    expect(el.querySelector('generic-button')).toBeNull();
    expect(dropdown?.items().map(item => item.label)).toEqual([
      'Ver calificaciones',
      'Cambiar tamaño',
      'Quitar widget',
    ]);
  });

  it('should emit actionClicked from the mini menu entry', () => {
    const { fixture, dropdown } = render({
      title: 'Calificaciones',
      size: 'mini',
      actionLabel: 'Ver calificaciones',
    });
    let clicks = 0;
    fixture.componentInstance.actionClicked.subscribe(() => clicks++);
    dropdown?.pick({ id: 'action', label: 'Ver calificaciones' });
    expect(clicks).toBe(1);
  });

  it.each(['medium', 'large'])(
    'should render the action as a header button before the menu in %s',
    size => {
      const { fixture, el, dropdown } = render({
        title: 'Calificaciones',
        size,
        actionLabel: 'Ver calificaciones',
      });
      const actions = el.querySelector('.widget-actions') as HTMLElement;
      expect(actions.children[0].tagName).toBe('GENERIC-BUTTON');
      expect(actions.children[1].tagName).toBe('GENERIC-DROPDOWN');
      const button = actions.querySelector('generic-button') as HTMLElement;
      expect(button.textContent?.trim()).toBe('Ver calificaciones');
      expect(dropdown?.items().map(item => item.id)).toEqual(['resize', 'remove']);

      let clicks = 0;
      fixture.componentInstance.actionClicked.subscribe(() => clicks++);
      button.click();
      expect(clicks).toBe(1);
    },
  );

  it('should hide the header button with showAction off', () => {
    const { el } = render({
      title: 'Calendario',
      size: 'large',
      actionLabel: 'Ver calendario',
      showAction: false,
    });
    expect(el.querySelector('.widget-actions generic-button')).toBeNull();
  });

  it('should leave the action out of the mini menu with showAction off', () => {
    const { dropdown } = render({
      title: 'Calendario',
      size: 'mini',
      actionLabel: 'Ver calendario',
      showAction: false,
    });
    expect(dropdown?.items().map(item => item.id)).toEqual(['resize', 'remove']);
  });

  it('should render no menu with showMenu off', () => {
    const { dropdown } = render({ title: 'Calendario', showMenu: false });
    expect(dropdown).toBeUndefined();
  });

  it.each(['mini', 'medium', 'large'])(
    'should keep %s non-scrollable by default while keeping size tokens',
    size => {
      const { el } = render({ title: 'Calificaciones', size });
      const body = el.querySelector('.widget-body') as HTMLElement;
      expect(body.getAttribute('role')).toBeNull();
      expect(body.getAttribute('aria-label')).toBeNull();
      expect(body.hasAttribute('tabindex')).toBe(false);
      expect(body.classList.contains('is-scrollable')).toBe(false);
      expect(getComputedStyle(el).getPropertyValue('--widget-body-max-height').trim()).toBe(
        size === 'large' ? '14rem' : '11rem',
      );
    },
  );

  it.each(['mini', 'medium', 'large'])(
    'should keep overflowing %s bodies keyboard reachable when opted in',
    size => {
      const { el } = render({ title: 'Calificaciones', size, scrollable: true });
      const body = el.querySelector('.widget-body') as HTMLElement;
      expect(body.tabIndex).toBe(0);
      expect(body.getAttribute('role')).toBe('region');
      expect(body.getAttribute('aria-label')).toBe('Calificaciones');
      expect(getComputedStyle(body).overflowY).toBe('auto');
    },
  );

  it('should keep the body a named region', () => {
    const { el } = render({ title: 'Calificaciones', scrollable: true });
    const body = el.querySelector('.widget-body') as HTMLElement;
    expect(body.getAttribute('role')).toBe('region');
    expect(body.getAttribute('aria-label')).toBe('Calificaciones');
  });

  it('should expose 2D Bento attributes and emit layoutChange and rowsChange alongside legacy outputs', () => {
    const { el, fixture, dropdown } = render({
      title: 'Calificaciones',
      layout: '2x2',
      layouts: ['1x1', '2x1', '1x2', '2x2', '4x1'],
      icon: 'trophy',
    });
    expect(el.getAttribute('data-layout')).toBe('2x2');
    expect(el.getAttribute('data-size')).toBe('medium');
    expect(el.getAttribute('data-rows')).toBe('2');
    expect(el.querySelector('.widget-icon')).not.toBeNull();

    const emittedLayouts: string[] = [];
    const emittedSizes: string[] = [];
    const emittedRows: number[] = [];
    fixture.componentInstance.layoutChange.subscribe(l => emittedLayouts.push(l));
    fixture.componentInstance.sizeChange.subscribe(s => emittedSizes.push(s));
    fixture.componentInstance.rowsChange.subscribe(r => emittedRows.push(r));

    dropdown?.pick({ id: 'layout:1x2', label: '1×2 · Alto', checked: false });
    expect(emittedLayouts).toEqual(['1x2']);
    expect(emittedSizes).toEqual(['mini']);
    expect(emittedRows).toEqual([2]);
  });

  it('should render a native anchor when actionHref is given on multi-column sizes', () => {
    const { el } = render({
      title: 'Calificaciones',
      layout: '2x1',
      actionLabel: 'Ver calificaciones',
      actionHref: '/grades',
    });
    const link = el.querySelector('.widget-actions a.widget-action-link') as HTMLAnchorElement;
    expect(link).not.toBeNull();
    expect(link.getAttribute('href')).toBe('/grades');
    expect(el.querySelector('.widget-actions generic-button')).toBeNull();
  });

  it('should override the default texts with labels', () => {
    const { dropdown } = render({
      title: 'Grades',
      labels: { resize: 'Resize', remove: 'Remove', menu: (title: string) => `${title} options` },
    });
    expect(dropdown?.items().map(item => item.label)).toEqual(['Resize', 'Remove']);
    expect(dropdown?.label()).toBe('Grades options');
  });
});
