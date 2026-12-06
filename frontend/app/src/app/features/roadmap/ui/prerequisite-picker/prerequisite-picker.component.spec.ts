import { ComponentFixture, TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import type { PrerequisiteSection } from '../../domain/prerequisite-options';
import { PrerequisitePickerComponent } from './prerequisite-picker.component';

const SECTIONS: PrerequisiteSection[] = [
  {
    element: { id: 'u1', kind: 'section', name: 'Unidad 1', path: '', blocked: false },
    nodes: [
      { id: 'a', kind: 'node', name: 'Nodo A', path: '', blocked: false },
      { id: 'b', kind: 'node', name: 'Nodo B', path: '', blocked: false },
    ],
    sections: [
      {
        element: { id: 'z1', kind: 'section', name: 'Zona 1', path: 'Unidad 1', blocked: false },
        nodes: [{ id: 'c', kind: 'node', name: 'Nodo C', path: '', blocked: false }],
        sections: [],
      },
    ],
  },
  {
    element: { id: 'u2', kind: 'section', name: 'Unidad 2', path: '', blocked: false },
    nodes: [{ id: 'd', kind: 'node', name: 'Nodo D', path: '', blocked: false }],
    sections: [],
  },
];

describe('PrerequisitePickerComponent', () => {
  let fixture: ComponentFixture<PrerequisitePickerComponent> | undefined;

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideSpanishI18n()] });
  });

  // The keyboard test reads `document.activeElement`, which only works on an attached element.
  afterEach(() => {
    const element = fixture?.nativeElement as HTMLElement | undefined;
    element?.remove();
    fixture = undefined;
  });

  function create(
    sections: PrerequisiteSection[],
    selected: string[] = [],
    selecting = true,
  ): void {
    fixture = TestBed.createComponent(PrerequisitePickerComponent);
    fixture.componentRef.setInput('sections', sections);
    fixture.componentRef.setInput('selected', selected);
    fixture.componentRef.setInput('selecting', selecting);
    fixture.componentRef.setInput('label', 'Elementos que pueden ser prerrequisito');
    fixture.detectChanges();
    document.body.appendChild(fixture.nativeElement);
  }

  function open(selected: string[] = [], sections: PrerequisiteSection[] = SECTIONS): void {
    create(sections, selected);
  }

  function host(): HTMLElement {
    return fixture!.nativeElement as HTMLElement;
  }

  /** The line of a name: a container on a section, the control itself on a node. */
  function rowOf(name: string): HTMLElement {
    const found = Array.from(host().querySelectorAll<HTMLElement>('.row')).find(row =>
      row.textContent?.includes(name),
    );
    if (!found) throw new Error(`No row for ${name}`);
    return found;
  }

  /** The control that picks or folds a row with a click, inside its line. */
  function controlOf(name: string, attribute: string): HTMLElement {
    const row = rowOf(name);
    const found = row.matches(attribute) ? row : row.querySelector<HTMLElement>(attribute);
    if (!found) throw new Error(`No ${attribute} for ${name}`);
    return found;
  }

  function pickOf(name: string): HTMLElement {
    return controlOf(name, '[data-prerequisite-row]');
  }

  function foldOf(name: string): HTMLElement {
    return controlOf(name, '[data-prerequisite-fold]');
  }

  function rows(): HTMLElement[] {
    return Array.from(host().querySelectorAll<HTMLElement>('.row'));
  }

  /** A pointer click: the browser sends `detail >= 1`, a keyboard activation sends `detail` 0. */
  function pointerClick(element: HTMLElement, modifiers: MouseEventInit = {}): void {
    element.dispatchEvent(
      new MouseEvent('click', { bubbles: true, cancelable: true, detail: 1, ...modifiers }),
    );
  }

  it('reads the whole course in course order, sections and subsections included', () => {
    create(SECTIONS, [], false);

    expect(rows().map(row => row.textContent?.trim())).toEqual([
      expect.stringContaining('Unidad 1'),
      expect.stringContaining('Nodo A'),
      expect.stringContaining('Nodo B'),
      expect.stringContaining('Zona 1'),
      expect.stringContaining('Nodo C'),
      expect.stringContaining('Unidad 2'),
      expect.stringContaining('Nodo D'),
    ]);
    expect(rowOf('Zona 1').textContent).toContain('Subsección');
    expect(rowOf('Unidad 2').textContent).toContain('Unidad');
  });

  it('folds a section with a click while reading, without picking anything', () => {
    create(SECTIONS, ['a'], false);
    const toggled: string[] = [];
    fixture!.componentInstance.toggled.subscribe(id => toggled.push(id));

    // Reading, nothing is a pick: the list offers no row to choose.
    expect(host().querySelectorAll('[data-prerequisite-row]').length).toBe(0);
    expect(foldOf('Unidad 1').getAttribute('aria-expanded')).toBe('true');

    pointerClick(foldOf('Unidad 1'));
    fixture!.detectChanges();

    expect(foldOf('Unidad 1').getAttribute('aria-expanded')).toBe('false');
    expect(rowOf('Unidad 1')).toBeTruthy();
    expect(rows().some(row => row.textContent?.includes('Nodo C'))).toBe(false);
    expect(toggled).toEqual([]);
  });

  it('keeps the fold of a section when the mode changes', () => {
    create(SECTIONS, [], false);

    pointerClick(foldOf('Unidad 1'));
    fixture!.componentRef.setInput('selecting', true);
    fixture!.detectChanges();

    expect(foldOf('Unidad 1').getAttribute('aria-expanded')).toBe('false');

    pointerClick(foldOf('Unidad 1'));
    fixture!.componentRef.setInput('selecting', false);
    fixture!.detectChanges();

    expect(foldOf('Unidad 1').getAttribute('aria-expanded')).toBe('true');
    expect(rows().some(row => row.textContent?.includes('Nodo C'))).toBe(true);
  });

  it('folds a section on its own arrow while selecting, without picking it', () => {
    open();
    const toggled: string[] = [];
    fixture!.componentInstance.toggled.subscribe(id => toggled.push(id));

    const fold = foldOf('Unidad 1');
    expect(fold.getAttribute('aria-expanded')).toBe('true');
    expect(fold.getAttribute('aria-label')).toBe('Ocultar el contenido de «Unidad 1»');
    expect(rows().length).toBe(7);

    pointerClick(fold);
    fixture!.detectChanges();

    expect(foldOf('Unidad 1').getAttribute('aria-expanded')).toBe('false');
    expect(rows().map(row => row.textContent?.trim())).toEqual([
      expect.stringContaining('Unidad 1'),
      expect.stringContaining('Unidad 2'),
      expect.stringContaining('Nodo D'),
    ]);
    expect(toggled).toEqual([]);

    // The arrow never picks, not even with Ctrl: it is a control of its own.
    pointerClick(foldOf('Unidad 2'), { ctrlKey: true });
    expect(toggled).toEqual([]);
  });

  it('picks a section on a click on its line and keeps it folded or unfolded', () => {
    open();
    const toggled: string[] = [];
    fixture!.componentInstance.toggled.subscribe(id => toggled.push(id));

    pointerClick(pickOf('Unidad 1'));

    expect(toggled).toEqual(['u1']);
    expect(foldOf('Unidad 1').getAttribute('aria-expanded')).toBe('true');
  });

  it('picks a node with a plain click and a section with Ctrl + click', () => {
    open();
    const toggled: string[] = [];
    fixture!.componentInstance.toggled.subscribe(id => toggled.push(id));

    pointerClick(pickOf('Nodo B'));
    pointerClick(pickOf('Zona 1'), { ctrlKey: true });

    expect(toggled).toEqual(['b', 'z1']);
  });

  it('picks a section when it is activated with the keyboard, since it is its own control', () => {
    open();
    const toggled: string[] = [];
    fixture!.componentInstance.toggled.subscribe(id => toggled.push(id));

    // A button activated with Enter or Space sends a click with `detail` 0.
    pickOf('Unidad 2').click();

    expect(toggled).toEqual(['u2']);
  });

  it('folds a section with Left and unfolds it with Right', () => {
    open();
    const unit = pickOf('Unidad 1');
    unit.focus();

    unit.dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowLeft', bubbles: true }));
    fixture!.detectChanges();
    expect(foldOf('Unidad 1').getAttribute('aria-expanded')).toBe('false');

    pickOf('Unidad 1').focus();
    pickOf('Unidad 1').dispatchEvent(
      new KeyboardEvent('keydown', { key: 'ArrowRight', bubbles: true }),
    );
    fixture!.detectChanges();
    expect(foldOf('Unidad 1').getAttribute('aria-expanded')).toBe('true');
  });

  it('shows the place in the rule, the tick and how much of a section is picked', () => {
    open(['b', 'a', 'c']);

    const second = pickOf('Nodo A');
    expect(second.getAttribute('aria-pressed')).toBe('true');
    expect(second.classList.contains('picked')).toBe(true);
    expect(second.textContent).toContain('2');
    expect(second.getAttribute('aria-label')).toContain('prerrequisito 2');

    expect(rowOf('Unidad 1').textContent).toContain('3 en la regla');
    expect(pickOf('Unidad 2').getAttribute('aria-pressed')).toBe('false');
  });

  it('counts what a closed section hides and drops the count once it is open', () => {
    open();

    pointerClick(foldOf('Unidad 1'));
    fixture!.detectChanges();

    expect(rowOf('Unidad 1').textContent).toContain('3 elementos');

    pointerClick(foldOf('Unidad 1'));
    fixture!.detectChanges();

    expect(rowOf('Unidad 1').textContent).not.toContain('3 elementos');
  });

  it('says a closed section with one element hides "1 elemento", not "1 elementos"', () => {
    open();

    pointerClick(foldOf('Unidad 2'));
    fixture!.detectChanges();

    expect(rowOf('Unidad 2').textContent).toContain('1 elemento');
    expect(rowOf('Unidad 2').textContent).not.toContain('1 elementos');
  });

  it('keeps a section the teacher opened when the host rebuilds the tree', () => {
    create(SECTIONS);
    fixture!.componentRef.setInput('startCollapsed', true);
    fixture!.detectChanges();
    pointerClick(foldOf('Unidad 1'));
    fixture!.detectChanges();
    expect(foldOf('Unidad 1').getAttribute('aria-expanded')).toBe('true');

    // A store update hands a new array with the same content: the fold must not reset.
    fixture!.componentRef.setInput('sections', structuredClone(SECTIONS));
    fixture!.detectChanges();

    expect(foldOf('Unidad 1').getAttribute('aria-expanded')).toBe('true');
    expect(rows().some(row => row.textContent?.includes('Nodo A'))).toBe(true);
    expect(foldOf('Unidad 2').getAttribute('aria-expanded')).toBe('false');
  });

  it('keeps a section open while a search narrows the tree and widens it again', () => {
    create(SECTIONS);
    fixture!.componentRef.setInput('startCollapsed', true);
    fixture!.detectChanges();
    pointerClick(foldOf('Unidad 1'));
    fixture!.detectChanges();

    // The finder filters on every keystroke: only Unidad 1 with Nodo B is left.
    const narrowed: PrerequisiteSection[] = [
      { ...SECTIONS[0], nodes: [SECTIONS[0].nodes[1]], sections: [] },
    ];
    fixture!.componentRef.setInput('sections', narrowed);
    fixture!.detectChanges();
    expect(foldOf('Unidad 1').getAttribute('aria-expanded')).toBe('true');
    expect(rows().some(row => row.textContent?.includes('Nodo B'))).toBe(true);

    fixture!.componentRef.setInput('sections', SECTIONS);
    fixture!.detectChanges();
    expect(foldOf('Unidad 1').getAttribute('aria-expanded')).toBe('true');
  });

  it('drops the pick on Esc', () => {
    open(['a']);
    let cleared = 0;
    fixture!.componentInstance.cleared.subscribe(() => (cleared += 1));

    host()
      .querySelector('.tree')
      ?.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));

    expect(cleared).toBe(1);
  });

  it('does not drop a pick on Esc while reading, when there is none', () => {
    create(SECTIONS, [], false);
    let cleared = 0;
    fixture!.componentInstance.cleared.subscribe(() => (cleared += 1));

    host()
      .querySelector('.tree')
      ?.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));

    expect(cleared).toBe(0);
  });

  it('walks the rows and the folds with the arrow keys', () => {
    open(['a']);

    const enabled = Array.from(
      host().querySelectorAll<HTMLElement>(
        '[data-prerequisite-row]:not([disabled]), [data-prerequisite-fold]',
      ),
    );
    expect(enabled.length).toBeGreaterThan(1);
    enabled[0].focus();

    enabled[0].dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowDown', bubbles: true }));
    expect(document.activeElement).toBe(enabled[1]);

    enabled[1].dispatchEvent(new KeyboardEvent('keydown', { key: 'End', bubbles: true }));
    expect(document.activeElement).toBe(enabled[enabled.length - 1]);
  });

  it('shows a blocked element with the reason and never picks it', () => {
    create([
      {
        element: { id: 'u1', kind: 'section', name: 'Unidad 1', path: '', blocked: false },
        nodes: [{ id: 'x', kind: 'node', name: 'Nodo X', path: '', blocked: true }],
        sections: [],
      },
    ]);
    const toggled: string[] = [];
    fixture!.componentInstance.toggled.subscribe(id => toggled.push(id));

    const blocked = pickOf('Nodo X');
    expect((blocked as HTMLButtonElement).disabled).toBe(true);
    expect(blocked.textContent).toContain('cerraría un ciclo');

    blocked.click();

    expect(toggled).toEqual([]);
  });

  it('still folds a blocked section, which cannot be picked', () => {
    create(
      [
        {
          element: { id: 'u1', kind: 'section', name: 'Unidad 1', path: '', blocked: true },
          nodes: [{ id: 'a', kind: 'node', name: 'Nodo A', path: '', blocked: false }],
          sections: [],
        },
      ],
      [],
      true,
    );
    const toggled: string[] = [];
    fixture!.componentInstance.toggled.subscribe(id => toggled.push(id));

    expect((pickOf('Unidad 1') as HTMLButtonElement).disabled).toBe(true);

    pointerClick(foldOf('Unidad 1'));
    fixture!.detectChanges();

    expect(foldOf('Unidad 1').getAttribute('aria-expanded')).toBe('false');
    expect(toggled).toEqual([]);
  });

  it('stacks the name and tag pill, the parent location, and the blocked reason inside .row-text', () => {
    create([
      {
        element: {
          id: 'u1',
          kind: 'section',
          name: 'Unidad 1',
          path: '',
          blocked: true,
          reason: 'Es esta misma sección.',
          self: true,
        },
        nodes: [],
        sections: [
          {
            element: {
              id: 'z1',
              kind: 'section',
              name: '1.1 Documentos BSON',
              path: 'Unidad 1: Introducción a NoSQL',
              blocked: true,
              reason: 'No se puede elegir: contiene a esta sección o está dentro de ella.',
            },
            nodes: [],
            sections: [],
          },
        ],
      },
      {
        element: {
          id: 'u2',
          kind: 'section',
          name: 'Unidad 2',
          path: '',
          blocked: false,
        },
        nodes: [],
        sections: [
          {
            element: {
              id: 'z2',
              kind: 'section',
              name: '2.1 Consultas',
              path: 'Unidad 2',
              blocked: true,
              reason: 'No se puede elegir: contiene a esta sección o está dentro de ella.',
            },
            nodes: [],
            sections: [],
          },
        ],
      },
    ]);

    const selfRow = rowOf('Unidad 1');
    expect(selfRow.classList.contains('blocked')).toBe(true);
    expect(selfRow.getAttribute('data-depth')).toBe('0');
    expect(selfRow.querySelector('.row-reason')?.textContent).toContain('Es esta misma sección.');

    const subRow = rowOf('2.1 Consultas');
    expect(subRow.classList.contains('blocked')).toBe(true);
    expect(subRow.classList.contains('nested')).toBe(true);
    expect(subRow.getAttribute('data-depth')).toBe('1');
    expect(subRow.style.getPropertyValue('--row-depth')).toBe('1');
    const text = subRow.querySelector('.row-text');
    expect(text).not.toBeNull();
    expect(text?.querySelector('.row-head .row-name')?.textContent?.trim()).toBe('2.1 Consultas');
    expect(text?.querySelector('.row-head generic-badge.row-tag')?.textContent?.trim()).toBe(
      'Subsección',
    );
    expect(text?.querySelector('.row-path')?.textContent?.trim()).toBe('Unidad 2');
    expect(text?.querySelector('.row-reason')?.textContent?.trim()).toBe(
      'No se puede elegir: contiene a esta sección o está dentro de ella.',
    );
  });

  describe('cards layout (Figma 2.7b–d)', () => {
    function cards(selected: string[] = [], sections: PrerequisiteSection[] = SECTIONS): void {
      fixture = TestBed.createComponent(PrerequisitePickerComponent);
      fixture.componentRef.setInput('sections', sections);
      fixture.componentRef.setInput('selected', selected);
      fixture.componentRef.setInput('selecting', true);
      fixture.componentRef.setInput('layout', 'cards');
      fixture.detectChanges();
      document.body.appendChild(fixture.nativeElement);
    }

    it('draws a check box and what each element is, with no place numbers', () => {
      cards(['u2']);

      expect(rowOf('Unidad 1').textContent).toContain('Sección · 3 elementos');
      expect(rowOf('Unidad 2').textContent).toContain('Sección · 1 elemento');
      expect(rowOf('Nodo A').textContent).toContain('Nodo');
      expect(rowOf('Zona 1').textContent).toContain('Subsección · 1 elemento');
      expect(rowOf('Unidad 2').querySelector('.check.on')).not.toBeNull();
      expect(rowOf('Unidad 1').querySelector('.check.on')).toBeNull();
      expect(host().querySelector('.order')).toBeNull();
      expect(host().textContent).toContain('La flecha abre o cierra una sección.');
    });

    it('puts the arrow after the row, and it still only folds', () => {
      cards();
      const toggled: string[] = [];
      fixture!.componentInstance.toggled.subscribe(id => toggled.push(id));
      const row = rowOf('Unidad 2');

      expect(row.lastElementChild?.hasAttribute('data-prerequisite-fold')).toBe(true);

      pointerClick(foldOf('Unidad 2'));
      fixture!.detectChanges();

      expect(foldOf('Unidad 2').getAttribute('aria-expanded')).toBe('false');
      expect(toggled).toEqual([]);
    });

    it('says why a blocked element cannot be chosen, in place of what it is', () => {
      cards(
        [],
        [
          {
            element: { id: 'u1', kind: 'section', name: 'Unidad 1', path: '', blocked: true },
            nodes: [],
            sections: [],
          },
        ],
      );

      expect(rowOf('Unidad 1').textContent).toContain('cerraría un ciclo de prerrequisitos');
      expect((pickOf('Unidad 1') as HTMLButtonElement).disabled).toBe(true);
    });
  });
});
