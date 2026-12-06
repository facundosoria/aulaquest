import { registerLocaleData } from '@angular/common';
import localeEsAr from '@angular/common/locales/es-AR';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { beforeEach, describe, expect, it, vi } from 'vitest';

import { SystemSettingsService } from '../../../../core/config/system-settings';
import { provideSystemSettingsTesting } from '../../../../core/config/system-settings/system-settings.testing';
import { provideSpanishI18n, spanishI18n } from '../../../../core/i18n/i18n-testing';
import type {
  MissingRule,
  NodeBlockReason,
  RuleGroup,
} from '../../data-access/roadmap/roadmap.models';
import type { UnitNodeEntry } from '../../data-access/roadmap/unit-content';
import { NODE_BLOCK_REASON_LABEL } from '../labels';
import { type NodeRow, UnitNodeListComponent } from './unit-node-list.component';

describe('UnitNodeListComponent', () => {
  const fixtures = new WeakMap<HTMLElement, ComponentFixture<UnitNodeListComponent>>();
  const reasonText = (reason: NodeBlockReason): string =>
    spanishI18n().t(NODE_BLOCK_REASON_LABEL[reason]);

  const read: UnitNodeEntry = {
    id: 'n-1',
    type: 'theory',
    status: 'completed',
    title: 'Variables y tipos',
    isMandatory: true,
    readByMe: true,
  };
  const pending: UnitNodeEntry = {
    id: 'n-2',
    type: 'theory',
    status: 'enabled',
    title: 'Condicionales',
    isMandatory: false,
    readByMe: false,
  };
  const locked = (
    id: string,
    blockReason?: NodeBlockReason,
    type: UnitNodeEntry['type'] = 'theory',
  ): UnitNodeEntry => ({ id, type, status: 'locked', isMandatory: true, blockReason });

  it('lets the student read an available content node from its detail, but not a challenge or a locked one', () => {
    const el = render([
      read,
      pending,
      locked('l-1', 'prerequisite_pending'),
      { id: 'c-1', type: 'practical-challenge', status: 'enabled', isMandatory: true },
    ]);
    const rows: NodeRow[] = [];
    fixtures.get(el)!.componentInstance.detailsRequested.subscribe(row => rows.push(row));
    fixtures.get(el)!.componentRef.setInput('compact', true);
    fixtures.get(el)!.detectChanges();
    el.querySelectorAll<HTMLButtonElement>('.node-details').forEach(button => button.click());
    const byId = new Map(rows.map(row => [row.id, row]));
    expect(byId.get('n-1')?.readable).toEqual({ reread: true });
    expect(byId.get('n-2')?.readable).toEqual({ reread: false });
    expect(byId.get('l-1')?.readable).toBeUndefined();
    expect(byId.get('c-1')?.readable).toBeUndefined();
  });

  it('reacts to the system clock and zone without changing the unlock instant', () => {
    const el = render([
      { ...locked('exam', 'exam_date_restricted', 'boss'), availableAt: '2026-10-25T01:30:00Z' },
    ]);
    expect(el.textContent).toContain('24/10/2026 a las 22:30');
    const settings = TestBed.inject(SystemSettingsService);
    settings.update('SYS-03', 'yyyy-MM-dd hh:mm a').subscribe();
    fixtures.get(el)!.detectChanges();
    expect(el.textContent).toContain('2026-10-24 a las 10:30');
    expect(el.textContent).not.toContain('22:30');
    settings.update('SYS-02', 'UTC').subscribe();
    fixtures.get(el)!.detectChanges();
    expect(el.textContent).toContain('2026-10-25 a las 01:30');
  });
  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [UnitNodeListComponent],
      providers: [provideSystemSettingsTesting(), provideSpanishI18n(), provideRouter([])],
    }).compileComponents();
  });

  function render(
    nodes: UnitNodeEntry[],
    selectedNodeId?: string,
    unitName?: string,
    nodeNames?: ReadonlyMap<string, string>,
  ): HTMLElement {
    const fixture: ComponentFixture<UnitNodeListComponent> =
      TestBed.createComponent(UnitNodeListComponent);
    fixture.componentRef.setInput('nodes', nodes);
    fixture.componentRef.setInput('courseCohortId', 'course-1');
    fixture.componentRef.setInput('sectionId', 'u1');
    fixture.componentRef.setInput('selectedNodeId', selectedNodeId);
    fixture.componentRef.setInput('unitName', unitName);
    if (nodeNames) fixture.componentRef.setInput('nodeNames', nodeNames);
    fixture.detectChanges();
    const element = fixture.nativeElement as HTMLElement;
    fixtures.set(element, fixture);
    return element;
  }

  function showCompletedNodes(el: HTMLElement): void {
    [...el.querySelectorAll('button')]
      .find(button => button.textContent?.includes('Leídos y completados'))
      ?.click();
    fixtures.get(el)?.detectChanges();
  }

  it('keeps the prerequisite as the action but points the compact arrow at the locked node itself', () => {
    const el = render([pending, locked('target', 'prerequisite_pending')]);
    const fixture = fixtures.get(el)!;
    fixture.componentRef.setInput('compact', true);
    fixture.componentRef.setInput('prerequisiteIds', new Map([['target', [pending.id]]]));
    fixture.detectChanges();
    const row = fixture.componentInstance as unknown as {
      rows(): { id: string; action?: { targetId: string }; locate?: { targetId: string } }[];
    };
    const target = row.rows().find(r => r.id === 'target');
    // the prerequisite stays available for the detail
    expect(target?.action?.targetId).toBe(pending.id);
    expect(target?.locate?.targetId).toBe('target');
    const picked = vi.fn();
    fixture.componentInstance.picked.subscribe(picked);
    vi.spyOn(TestBed.inject(Router), 'navigateByUrl').mockResolvedValue(true);
    el.querySelector<HTMLElement>('[data-node-id="target"] .node-go')!.click();
    expect(picked).toHaveBeenCalledWith('target');
  });

  it('shows all compact rows and separates navigation from details', () => {
    vi.spyOn(TestBed.inject(Router), 'navigateByUrl').mockResolvedValue(true);
    const el = render([read, pending, locked('n-3', 'no_lives')]);
    const fixture = fixtures.get(el)!;
    fixture.componentRef.setInput('compact', true);
    fixture.detectChanges();
    const picked: string[] = [];
    const details: string[] = [];
    fixture.componentInstance.picked.subscribe(id => picked.push(id));
    fixture.componentInstance.detailsRequested.subscribe(row => details.push(row.id));
    expect(el.querySelectorAll('.compact-node').length).toBe(3);
    expect(el.querySelector('generic-card')).toBeNull();
    expect(el.textContent).not.toContain('Obligatorio');
    // a locked node has the arrow too, to see where it is
    expect(el.querySelector('[data-node-id="n-3"] .node-go')).not.toBeNull();
    el.querySelector<HTMLElement>('[data-node-id="n-2"] .node-go')!.click();
    expect(picked).toEqual(['n-2']);
    el.querySelector<HTMLElement>('[data-node-id="n-3"] .node-details')!.click();
    expect(details).toEqual(['n-3']);
    expect(picked).toEqual(['n-2']);
  });

  it('keeps an empty compact list empty and includes every item in a long list', () => {
    const el = render([]);
    const fixture = fixtures.get(el)!;
    fixture.componentRef.setInput('compact', true);
    fixture.detectChanges();
    expect(el.querySelectorAll('.compact-node')).toHaveLength(0);
    fixture.componentRef.setInput(
      'nodes',
      Array.from({ length: 40 }, (_, i) => ({
        ...pending,
        id: 'node-' + i,
        title: 'Nombre largo '.repeat(20) + i,
      })),
    );
    fixture.detectChanges();
    expect(el.querySelectorAll('.compact-node')).toHaveLength(40);
    expect(el.querySelector('.node-details')?.getAttribute('aria-label')).toContain(
      'Nombre largo '.repeat(20),
    );
  });

  it('does not reveal a locked prerequisite title through the requested detail', () => {
    const hidden = { ...locked('secret', 'no_lives'), title: 'PRIVATE MATERIAL TITLE' };
    const target: UnitNodeEntry = {
      ...locked('target', 'prerequisite_pending'),
      missing: { op: 'AND', missingElements: ['secret'], missingGroups: [], missingXp: 0 },
    };
    const el = render([hidden, target]);
    const fixture = fixtures.get(el)!;
    fixture.componentRef.setInput('compact', true);
    fixture.detectChanges();
    let notes: string[] = [];
    fixture.componentInstance.detailsRequested.subscribe(row => {
      notes = row.notes;
    });
    el.querySelector<HTMLElement>('[data-node-id="target"] .node-details')!.click();
    expect(notes.join(' ')).not.toContain('PRIVATE MATERIAL TITLE');
    expect(el.textContent).not.toContain('PRIVATE MATERIAL TITLE');
  });

  it('writes title, type, obligation and status in text for visible content nodes (HU-05)', () => {
    const el = render([read, pending]);
    showCompletedNodes(el);
    const text = el.textContent ?? '';

    expect(text).toContain('Variables y tipos');
    expect(text).toContain('Leído');
    expect(text).toContain('Obligatorio');
    expect(text).toContain('Condicionales');
    expect(text).toContain('Pendiente');
    expect(text).toContain('Opcional');
    expect(text).toContain('Contenido');
  });

  it('marks the next node with words only, inside the kit card and with no frame of its own', () => {
    const fixture = TestBed.createComponent(UnitNodeListComponent);
    fixture.componentRef.setInput('nodes', [pending]);
    fixture.componentRef.setInput('courseCohortId', 'course-1');
    fixture.componentRef.setInput('sectionId', 'u1');
    fixture.componentRef.setInput('nextNodeId', pending.id);
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;

    expect(el.querySelector('.node-next')?.textContent).toContain('Siguiente paso');
    expect(el.querySelector('.node-card-next')).toBeNull();
    expect(el.querySelector('generic-card .node-card')).toBeTruthy();
  });

  it('groups nodes into named semantic lists', () => {
    const el = render([read, pending, locked('n-3', 'no_lives', 'practical-challenge')]);

    expect(el.querySelector('[role="group"]')?.getAttribute('aria-label')).toBe(
      'Nodos de la unidad',
    );
    expect([...el.querySelectorAll('ul')].map(list => list.getAttribute('aria-label'))).toEqual([
      'Para hacer ahora',
      'Bloqueados',
    ]);
    expect(el.querySelectorAll('ul > li').length).toBe(2);
  });

  it('links every enabled or completed node to its place in the unit world', () => {
    const el = render([read, pending, locked('n-3', 'no_lives')]);
    showCompletedNodes(el);
    const links = [...el.querySelectorAll('a')];

    expect(links.map(a => a.getAttribute('href'))).toEqual([
      '/roadmap/play/course-1/u1?node=n-2',
      '/roadmap/play/course-1/u1?node=n-1',
    ]);
  });

  it('keeps the query params already in the URL, like a ?biome= preview', async () => {
    await TestBed.inject(Router).navigateByUrl('/?biome=space');
    const el = render([read]);
    showCompletedNodes(el);
    const links = [...el.querySelectorAll('a')];

    expect(links.map(a => a.getAttribute('href'))).toEqual([
      '/roadmap/play/course-1/u1?biome=space&node=n-1',
    ]);
  });

  it('tells the page every tap of a node, also a repeated one', () => {
    // The router would navigate to an unknown route here: only the event matters
    vi.spyOn(TestBed.inject(Router), 'navigateByUrl').mockResolvedValue(true);
    const fixture = TestBed.createComponent(UnitNodeListComponent);
    fixture.componentRef.setInput('nodes', [read, pending]);
    fixture.componentRef.setInput('courseCohortId', 'course-1');
    fixture.componentRef.setInput('sectionId', 'u1');
    fixture.detectChanges();
    const picked: string[] = [];
    fixture.componentInstance.picked.subscribe(id => picked.push(id));

    const element = fixture.nativeElement as HTMLElement;
    showCompletedNodes(element);
    fixture.detectChanges();
    const first = element.querySelector<HTMLAnchorElement>('a[href$="n-1"]')!;
    const second = element.querySelector<HTMLAnchorElement>('a[href$="n-2"]')!;
    first.click();
    first.click();
    second.click();

    expect(picked).toEqual(['n-1', 'n-1', 'n-2']);
  });

  it('shows non-content nodes with their type and written status', () => {
    const el = render([
      {
        id: 'q-1',
        type: 'theoretical-challenge',
        status: 'enabled',
        title: 'Quiz de la unidad',
        isMandatory: true,
      },
      {
        id: 'p-1',
        type: 'practical-challenge',
        status: 'completed',
        title: 'Ejercicio',
        isMandatory: false,
      },
    ]);
    showCompletedNodes(el);
    const text = el.textContent ?? '';

    expect(text).toContain('Quiz de la unidad');
    expect(text).toContain('Desafío teórico');
    expect(text).toContain('Disponible');
    expect(text).toContain('Ejercicio');
    expect(text).toContain('Aprobado');
    expect(text).not.toContain('Motivo');
  });

  it('only says that a locked content node exists: no title and no link, but its reason (HU-05 CA2)', () => {
    const el = render([locked('n-3', 'prerequisite_pending')]);

    expect(el.textContent).toContain('Contenido 1');
    expect(el.textContent).toContain('Bloqueado');
    expect(el.textContent).toContain(reasonText('prerequisite_pending'));
    expect(el.querySelector('a')).toBeNull();
  });

  it('keeps a recovery waiting for lives out of the blocked group', () => {
    const recovery: UnitNodeEntry = {
      ...locked('recovery', 'lives_available', 'practical-challenge'),
      livesPolicy: 'RECOVERY',
      title: 'Rescate de emergencia',
    };
    const el = render([recovery]);
    const fixture = fixtures.get(el)!;
    fixture.componentRef.setInput('freeLives', 2);
    fixture.detectChanges();
    const rows = (fixture.componentInstance as unknown as { rows(): NodeRow[] }).rows();

    expect(el.textContent).toContain('Rescate de emergencia');
    expect(el.textContent).toContain('Solo sin vidas');
    expect(el.textContent).not.toContain(reasonText('lives_available'));
    expect(rows[0]?.group).toBe('open');
    expect(rows[0]?.typeIcon).toBe('heart');
    expect(rows[0]?.statusIcon).toBe('heart');
    expect(rows[0]?.meta).toContain('Recuperación de vida');
  });

  it('uses the fallback recovery title in the accessible action name', () => {
    const recovery: UnitNodeEntry = {
      ...locked('recovery-without-title', 'lives_available', 'practical-challenge'),
      livesPolicy: 'RECOVERY',
      title: undefined,
    };
    const el = render([recovery]);
    const fixture = fixtures.get(el)!;
    fixture.componentRef.setInput('freeLives', 0);
    fixture.detectChanges();
    const rows = (fixture.componentInstance as unknown as { rows(): NodeRow[] }).rows();

    expect(rows[0]?.action?.ariaLabel).toBe('Ir al desafío: Recuperación de vida');
  });

  it('never shows a completed recovery node as approved and offers it only without lives', () => {
    const recovery: UnitNodeEntry = {
      id: 'recovery-done',
      type: 'practical-challenge',
      status: 'completed',
      title: 'Rescate de emergencia',
      isMandatory: true,
      livesPolicy: 'RECOVERY',
    };
    const el = render([recovery]);
    const fixture = fixtures.get(el)!;
    // Unknown lives (still loading, or a preview without lives) do not claim availability.
    expect(el.textContent).not.toContain('Recuperar vida');
    expect(el.textContent).not.toContain('Solo sin vidas');
    expect(el.textContent).toContain('Recuperación');

    fixture.componentRef.setInput('freeLives', 0);
    fixture.detectChanges();

    expect(el.textContent).not.toContain('Aprobado');
    expect(el.textContent).toContain('Recuperar vida');
    const rows = (fixture.componentInstance as unknown as { rows(): NodeRow[] }).rows();
    expect(rows[0]?.group).toBe('open');
    expect(rows[0]?.statusTone).toBe('gold');
    expect(rows[0]?.statusIcon).toBe('heart');

    fixture.componentRef.setInput('freeLives', 1);
    fixture.detectChanges();
    expect(el.textContent).not.toContain('Aprobado');
    expect(el.textContent).toContain('Solo sin vidas');
  });

  it('keeps a hidden blocker unnamed when its id is known from the fog', () => {
    const fixture = TestBed.createComponent(UnitNodeListComponent);
    fixture.componentRef.setInput('nodes', [
      locked('hidden', 'prerequisite_pending'),
      locked('waiting', 'prerequisite_pending'),
    ]);
    fixture.componentRef.setInput('courseCohortId', 'course-1');
    fixture.componentRef.setInput('sectionId', 'u1');
    fixture.componentRef.setInput(
      'fogged',
      new Map([['waiting', { blockerId: 'hidden', blockerName: 'Título privado' }]]),
    );
    fixture.detectChanges();

    const el = fixture.nativeElement as HTMLElement;
    expect(el.textContent).toContain('Contenido 1');
    expect(el.textContent).toContain('Contenido 2');
    expect(el.textContent).not.toContain('Título privado');
    expect(el.querySelector('a')).toBeNull();
  });

  it('says in which unit the blocker is when it is not this one, in the text and in the button', () => {
    const fixture = TestBed.createComponent(UnitNodeListComponent);
    fixture.componentRef.setInput('nodes', [
      {
        id: 'waiting',
        type: 'theoretical-challenge',
        status: 'available',
        title: 'Quiz',
        isMandatory: true,
      },
    ]);
    fixture.componentRef.setInput('courseCohortId', 'course-1');
    fixture.componentRef.setInput('sectionId', 'u1');
    fixture.componentRef.setInput(
      'fogged',
      new Map([
        ['waiting', { blockerId: 'far', blockerName: 'aaa', blockerUnit: 'Unidad VI - Japon' }],
      ]),
    );
    fixture.detectChanges();

    const text = (fixture.nativeElement as HTMLElement).textContent ?? '';

    expect(text).toContain('completá primero «aaa», en Unidad VI - Japon, para llegar');
    expect(text).toContain('Ir a aaa (Unidad VI - Japon)');
  });

  it('keeps the plain text when the blocker is in this same unit', () => {
    const fixture = TestBed.createComponent(UnitNodeListComponent);
    fixture.componentRef.setInput('nodes', [
      {
        id: 'waiting',
        type: 'theoretical-challenge',
        status: 'available',
        title: 'Quiz',
        isMandatory: true,
      },
    ]);
    fixture.componentRef.setInput('courseCohortId', 'course-1');
    fixture.componentRef.setInput('sectionId', 'u1');
    fixture.componentRef.setInput(
      'fogged',
      new Map([['waiting', { blockerId: 'near', blockerName: 'aaa' }]]),
    );
    fixture.detectChanges();

    const text = (fixture.nativeElement as HTMLElement).textContent ?? '';

    expect(text).toContain('completá primero «aaa» para llegar');
    expect(text).toContain('Ir a aaa');
    expect(text).not.toContain('(');
  });

  const reasons: NodeBlockReason[] = [
    'prerequisite_pending',
    'content_not_read',
    'no_lives',
    'node_unavailable',
    'course_archived',
    'not_enrolled',
    'group_restricted',
  ];
  for (const reason of reasons) {
    it(`shows the text of the ${reason} reason on a locked node`, () => {
      const el = render([locked('n-3', reason, 'theoretical-challenge')]);

      expect(el.textContent).toContain(`Motivo: ${reasonText(reason)}`);
    });
  }

  it('says in words that the unit is not open for the group of the student (HU-44 CA3, T-33.2)', () => {
    const el = render([locked('n-3', 'group_restricted', 'practical-challenge')]);

    expect(el.textContent).toContain('Motivo: Esta unidad no está habilitada para tu comisión');
  });

  it('says which units and how much XP a previous-unit lock waits for (HU-58, T-58.4)', () => {
    const fixture = TestBed.createComponent(UnitNodeListComponent);
    fixture.componentRef.setInput('nodes', [
      locked('n-3', 'unit_prerequisite_pending', 'practical-challenge'),
      locked('n-4', 'no_lives', 'practical-challenge'),
    ]);
    fixture.componentRef.setInput('courseCohortId', 'course-1');
    fixture.componentRef.setInput('sectionId', 'u1');
    fixture.componentRef.setInput(
      'unitLockReason',
      'Para entrar completá la unidad Fundamentos y sumá 200 XP más',
    );
    fixture.detectChanges();
    const text = (fixture.nativeElement as HTMLElement).textContent ?? '';

    expect(text).toContain('Motivo: Para entrar completá la unidad Fundamentos y sumá 200 XP más');
    // Any other lock keeps its own reason.
    expect(text).not.toContain('Te falta completar una unidad anterior');
    expect(text).toContain(`Motivo: ${reasonText('no_lives')}`);
  });

  it('shows the generic reason for an unknown one', () => {
    const el = render([locked('n-3', 'unknown')]);

    expect(el.textContent).toContain('Motivo: No disponible por ahora');
  });

  it('never leaves a locked node without reason when blockReason is absent', () => {
    const el = render([locked('n-3'), { ...locked('n-4'), blockReason: undefined }]);

    expect(el.textContent?.match(/Motivo: No disponible por ahora/g)?.length).toBe(2);
  });

  it('shows no reason on enabled or completed nodes', () => {
    expect(render([read, pending]).textContent).not.toContain('Motivo');
  });

  it('numbers the locked nodes of each type separately', () => {
    const text =
      render([
        locked('a', 'no_lives', 'theoretical-challenge'),
        locked('b', 'no_lives', 'theory'),
        locked('c', 'no_lives', 'theoretical-challenge'),
      ]).textContent ?? '';

    expect(text).toContain('Desafío teórico 1');
    expect(text).toContain('Contenido 1');
    expect(text).toContain('Desafío teórico 2');
  });

  describe('accessibility (HU-14, T-14.3)', () => {
    it('names the list after the unit when its name is known', () => {
      expect(
        render([read], undefined, 'Unidad 1')
          .querySelector('[role="group"]')
          ?.getAttribute('aria-label'),
      ).toBe('Nodos de Unidad 1');
    });

    it('falls back to a generic list name when the unit has none', () => {
      expect(
        render([read], undefined, '  ').querySelector('[role="group"]')?.getAttribute('aria-label'),
      ).toBe('Nodos de la unidad');
    });

    it('writes the status of every node as text, never only as a color or an icon', () => {
      const el = render([read, pending, locked('n-3', 'no_lives')]);
      showCompletedNodes(el);
      const items = [...el.querySelectorAll('ul > li')];

      expect(items).toHaveLength(3);
      for (const item of items) {
        expect(item.textContent).toMatch(
          /Leído|Pendiente|Disponible|Completado|Aprobado|Fallido|Rehacer|Para corregir|Visto|Bloqueado/,
        );
      }
    });

    it('keeps the reason in the same list item as its locked node', () => {
      const el = render([read, locked('n-3', 'no_lives')]);
      showCompletedNodes(el);
      const lockedItem = el.querySelector('ul[aria-label="Bloqueados"] > li');
      const doneItem = el.querySelector('ul[aria-label="Leídos y completados"] > li');

      expect(lockedItem?.textContent).toContain('Contenido 1');
      expect(lockedItem?.textContent).toContain(`Motivo: ${reasonText('no_lives')}`);
      expect(lockedItem?.textContent).toContain('Bloqueado');
      expect(doneItem?.textContent).not.toContain('Motivo');
    });

    it('lets the keyboard reach every link and none of the locked rows', () => {
      const el = render([read, pending, locked('n-3', 'no_lives')]);

      showCompletedNodes(el);
      const links = [...el.querySelectorAll('a')];
      expect(links).toHaveLength(2);
      for (const link of links) {
        expect(link.tabIndex).toBe(0);
        expect(link.hasAttribute('tabindex')).toBe(false);
      }
      expect(
        el
          .querySelector('ul[aria-label="Bloqueados"] > li')
          ?.querySelector('a, button, [tabindex]'),
      ).toBeNull();
    });

    it('marks only the selected node as the current location', () => {
      const el = render([read, pending, locked('n-3', 'no_lives')], 'n-2');

      const current = el.querySelectorAll('[aria-current]');
      expect(current).toHaveLength(1);
      expect(current[0].textContent).toContain('Condicionales');
    });
  });

  it('marks the node whose chest the character is at', () => {
    const el = render([read, pending], 'n-2');

    const current = el.querySelector('a[aria-current="location"]');
    expect(current?.textContent).toContain('Condicionales');
  });

  it('displays the unlock date when locked due to date_restricted (T-49.12)', () => {
    const dateLocked: UnitNodeEntry = {
      id: 'n-exam',
      type: 'boss',
      status: 'locked',
      isMandatory: true,
      blockReason: 'date_restricted',
      availableAt: '24/10/2026',
    };
    const el = render([dateLocked]);
    expect(el.textContent).toContain('Se habilita el 24/10/2026');
  });

  it('displays unlock date and time when locked due to exam_date_restricted (T-49.12)', () => {
    const examLocked: UnitNodeEntry = {
      id: 'n-exam-time',
      type: 'boss',
      status: 'locked',
      isMandatory: true,
      blockReason: 'exam_date_restricted',
      availableAt: '24/10/2026 14:30',
    };
    const el = render([examLocked]);
    expect(el.textContent).toContain('Se habilita el 24/10/2026 a las 14:30');
  });

  it('never prints "Se habilita el" without a date when the window already closed', () => {
    const expired: UnitNodeEntry = {
      ...locked('closed', 'date_restricted'),
      availableUntil: '2020-01-01T00:00:00Z',
    };
    const el = render([expired]);
    expect(el.textContent).toContain('Estuvo disponible hasta');
    expect(el.textContent).not.toContain('Se habilita el');
  });

  it('says when a node opens only once, in the availability notice', () => {
    const opens = new Date(Date.now() + 5 * 24 * 60 * 60 * 1000).toISOString();
    const el = render([
      { ...locked('later', 'date_restricted'), availableFrom: opens, availableAt: opens },
    ]);
    expect(el.textContent).toContain('Se habilitará el');
    expect(el.textContent).not.toContain('Se habilita el');
  });

  it('does not print a past unlock date for a node whose window already closed', () => {
    const el = render([
      {
        ...locked('closed-with-date', 'date_restricted'),
        availableAt: '24/10/2026',
        availableUntil: '2020-01-01T00:00:00Z',
      },
    ]);
    expect(el.textContent).toContain('Estuvo disponible hasta');
    expect(el.textContent).not.toContain('Se habilita el');
  });

  it('falls back to a plain date lock when the backend gives no date at all', () => {
    const el = render([locked('undated', 'date_restricted')]);
    expect(el.textContent).toContain('No está disponible por fecha.');
    expect(el.textContent).not.toContain('Se habilita el');
  });

  it('writes the availability in the compact row itself, under the name and without a tooltip', () => {
    const soon = new Date(Date.now() + 10 * 60 * 60 * 1000).toISOString();
    const el = render([{ ...pending, availableUntil: soon }]);
    fixtures.get(el)!.componentRef.setInput('compact', true);
    fixtures.get(el)!.detectChanges();
    const row = el.querySelector('.compact-node')!;
    expect(row.querySelector('.availability-chip')?.textContent).toContain('Últimas horas');
    expect(row.querySelector('.availability-chip-danger')).not.toBeNull();
    // The chip has a line of its own under the name, so a date is never squeezed by the buttons.
    expect(row.lastElementChild?.className).toContain('availability-chip');
  });

  it('keeps the state of an open exam next to its storm cloud, for screen readers', () => {
    const exam: UnitNodeEntry = {
      id: 'e-1',
      type: 'boss',
      status: 'enabled',
      title: 'Parcial',
      isMandatory: true,
    };
    const el = render([exam]);
    const rows: NodeRow[] = [];
    fixtures.get(el)!.componentInstance.detailsRequested.subscribe(row => rows.push(row));
    fixtures.get(el)!.componentRef.setInput('compact', true);
    fixtures.get(el)!.detectChanges();
    el.querySelector<HTMLButtonElement>('.node-details')!.click();

    const row = el.querySelector('.compact-node')!;
    expect(row.querySelector('.exam-cloud')).not.toBeNull();
    expect(rows[0].statusLabel).toBeTruthy();
    const hidden = Array.from(row.querySelectorAll('.visually-hidden')).map(e => e.textContent);
    expect(hidden).toContain(rows[0].statusLabel);
  });

  describe('what the student lacks for a node rule (HU-59 CA4, T-59.3)', () => {
    const done: UnitNodeEntry = { ...read, id: 'a', title: 'Variables' };
    const open: UnitNodeEntry = { ...pending, id: 'b', title: 'Condicionales' };
    /** A y (B o C), with A done and C a locked node (its name stays hidden). */
    const rule: RuleGroup = {
      op: 'AND',
      operands: [
        { elementId: 'a' },
        { op: 'OR', operands: [{ elementId: 'b' }, { elementId: 'c' }] },
      ],
    };
    const missing: MissingRule = {
      op: 'AND',
      missingXp: 0,
      missingElements: [],
      missingGroups: [{ op: 'OR', missingXp: 0, missingElements: ['b', 'c'], missingGroups: [] }],
    };
    const waiting = (extra: Partial<UnitNodeEntry>): UnitNodeEntry => ({
      ...locked('c', 'prerequisite_pending'),
      ...extra,
    });

    const lines = (el: HTMLElement): string[] =>
      Array.from(el.querySelectorAll('app-missing-rule > span')).map(line =>
        (line.textContent ?? '').replace(/\s+/g, ' ').trim(),
      );

    it('writes the rule with what is done marked and what is left, without naming a hidden node', () => {
      const el = render([done, open, waiting({ rule, missing })]);

      expect(lines(el)).toEqual([
        'Requiere: Variables · cumplido y ( Condicionales (pendiente) o otro nodo (pendiente))',
        'Te falta: Condicionales o otro nodo',
      ]);
    });

    it('says done in a badge and frames what is still required with a dotted line, not a color', () => {
      const el = render([done, open, waiting({ rule, missing })]);

      const badges = Array.from(el.querySelectorAll('app-missing-rule generic-badge'));
      const dotted = Array.from(el.querySelectorAll('app-missing-rule .rule-pending'));
      expect(badges.map(badge => badge.textContent?.replace(/\s+/g, ' ').trim())).toEqual([
        'Variables · cumplido',
      ]);
      expect(dotted.map(chip => chip.textContent?.replace(/\s+/g, ' ').trim())).toEqual([
        'Condicionales (pendiente)',
        'otro nodo (pendiente)',
      ]);
    });

    it('names a required unit in both the full rule and the missing explanation (#2733)', () => {
      const unitRule: RuleGroup = {
        op: 'AND',
        operands: [{ elementId: 'required-unit', elementType: 'SECTION' }],
      };
      const unitMissing: MissingRule = {
        op: 'AND',
        missingXp: 0,
        missingElements: ['required-unit'],
        missingGroups: [],
      };
      const el = render(
        [waiting({ rule: unitRule, missing: unitMissing })],
        undefined,
        undefined,
        new Map([['required-unit', 'Unidad 2: Arquitectura Web y Despliegue']]),
      );
      expect(lines(el)).toEqual([
        'Requiere: Unidad 2: Arquitectura Web y Despliegue (pendiente)',
        'Te falta: Unidad 2: Arquitectura Web y Despliegue',
      ]);
      expect(el.textContent).not.toContain('otro nodo');
      expect(el.textContent).not.toContain('required-unit');
    });

    it('names a prerequisite of another unit, and the titles of this unit win over those names', () => {
      const crossRule: RuleGroup = {
        op: 'AND',
        operands: [{ elementId: 'x' }, { elementId: 'a' }, { elementId: 'y' }],
      };
      const crossMissing: MissingRule = {
        op: 'AND',
        missingXp: 0,
        missingElements: ['y'],
        missingGroups: [],
      };
      const names = new Map([
        ['x', 'Introducción'],
        ['a', 'Otro nombre'],
      ]);

      const el = render(
        [done, waiting({ rule: crossRule, missing: crossMissing })],
        undefined,
        undefined,
        names,
      );

      expect(el.querySelector('app-missing-rule')?.textContent).toContain('Introducción');
      expect(el.querySelector('app-missing-rule')?.textContent).toContain('Variables');
      expect(el.querySelector('app-missing-rule')?.textContent).not.toContain('Otro nombre');
      expect(el.querySelector('app-missing-rule')?.textContent).toContain('otro nodo');
    });

    it('says how much XP is missing, alone or together with the nodes', () => {
      const xpRule: RuleGroup = { op: 'AND', operands: [{ elementId: 'a' }], minXp: 500 };
      const onlyXp: MissingRule = {
        op: 'AND',
        missingXp: 180,
        missingElements: [],
        missingGroups: [],
      };

      const el = render([done, waiting({ rule: xpRule, missing: onlyXp })]);

      expect(lines(el)).toEqual([
        'Requiere: Variables · cumplido , al menos 500 XP',
        'Necesitás 180 XP más',
      ]);
    });

    it('keeps the generic reason alone with an older backend that sends no missing part', () => {
      const el = render([done, waiting({ rule })]);

      expect(el.querySelector('app-missing-rule')).toBeNull();
      expect(el.textContent).toContain(reasonText('prerequisite_pending'));
    });

    it('falls back to the generic reason when the missing part does not match the rule', () => {
      const stale: MissingRule = {
        op: 'OR',
        missingXp: 0,
        missingElements: ['z'],
        missingGroups: [],
      };

      const el = render([done, waiting({ rule, missing: stale })]);

      expect(el.querySelector('app-missing-rule')).toBeNull();
    });

    it('does not explain a node locked for another reason, or a visible one', () => {
      const el = render([
        done,
        { ...locked('c', 'no_lives'), rule, missing },
        { ...open, rule, missing },
      ]);

      expect(el.querySelector('app-missing-rule')).toBeNull();
      expect(el.textContent).toContain(reasonText('no_lives'));
    });
  });
});

// Register the locale used by the real regional formatter.
beforeEach(() => registerLocaleData(localeEsAr, 'es-AR'));
