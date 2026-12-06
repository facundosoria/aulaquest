import { ComponentFixture, TestBed } from '@angular/core/testing';

import { beforeEach, describe, expect, it } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { AGENT_TOOL_GROUP_IDS, AGENT_TOOLS } from '../../data-access/agent-tools.catalog';
import { AgentToolCatalogComponent } from './agent-tool-catalog.component';

const TOTAL = AGENT_TOOLS.length;
const DRAFTS = AGENT_TOOLS.filter(tool => tool.scope === 'agent.draft').length;
const READS = TOTAL - DRAFTS;

describe('AgentToolCatalogComponent', () => {
  let fixture: ComponentFixture<AgentToolCatalogComponent>;
  let host: HTMLElement;

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [AgentToolCatalogComponent],
      providers: [provideSpanishI18n()],
    });
    fixture = TestBed.createComponent(AgentToolCatalogComponent);
    host = fixture.nativeElement as HTMLElement;
    fixture.detectChanges();
  });

  const results = (): string => host.querySelector('.results')?.textContent?.trim() ?? '';
  const cards = (): HTMLElement[] => Array.from(host.querySelectorAll<HTMLElement>('.group-card'));
  const rows = (): HTMLElement[] => Array.from(host.querySelectorAll<HTMLElement>('.tool-list li'));
  const scopeButton = (label: string): HTMLButtonElement | undefined =>
    Array.from(host.querySelectorAll<HTMLButtonElement>('generic-segmented button')).find(button =>
      button.textContent?.includes(label),
    );

  function search(text: string): void {
    const input = host.querySelector<HTMLInputElement>('generic-search-field input');
    if (!input) throw new Error('search field not found');
    input.value = text;
    input.dispatchEvent(new Event('input'));
    fixture.detectChanges();
  }

  it('shows every tool and every group without interaction', () => {
    expect(results()).toBe(`${TOTAL} de ${TOTAL} herramientas`);
    expect(host.querySelector('.results')?.getAttribute('role')).toBe('status');
    expect(cards()).toHaveLength(AGENT_TOOL_GROUP_IDS.length);
    expect(rows()).toHaveLength(TOTAL);
    expect(host.querySelector('generic-disclosure')).toBeNull();
  });

  it('shows each row with the description first and the tool name below', () => {
    const tool = AGENT_TOOLS.find(item => item.name === 'get_rubric');
    expect(tool).toBeDefined();
    search('get_rubric');
    const row = rows()[0];
    expect(row.querySelector('.title')?.textContent?.trim()).toBe(
      'Muestra la rúbrica de evaluación de un desafío práctico.',
    );
    expect(row.querySelector('.meta')?.textContent?.trim()).toBe('get_rubric');
  });

  it('marks write rows apart from read rows', () => {
    expect(host.querySelectorAll('.tool-list li.draft')).toHaveLength(DRAFTS);
    expect(host.querySelectorAll('.tool-list li:not(.draft)')).toHaveLength(READS);
  });

  it('gives each group card an icon, its name, count and scope summary', () => {
    const first = cards()[0];
    const group = AGENT_TOOLS.filter(tool => tool.group === AGENT_TOOL_GROUP_IDS[0]);
    expect(first.querySelector('generic-icon')).not.toBeNull();
    expect(first.querySelector('[role="heading"][aria-level="3"]')?.textContent?.trim()).toBe(
      'Cursos y estructura',
    );
    expect(first.querySelector('.group-count')?.textContent?.trim()).toBe(String(group.length));
    expect(first.querySelector('.group-summary')?.textContent).toContain(`${group.length} Lectura`);
    expect(first.querySelector('.group-summary')?.textContent).not.toContain('Escritura');
    const second = cards()[1].querySelector('.group-summary')?.textContent ?? '';
    expect(second).toContain('4 Escritura');
    expect(second).not.toContain('Lectura');
  });

  it('shows the legend with the scope hint', () => {
    const legend = host.querySelector('.legend');
    expect(legend?.textContent).toContain('Lectura');
    expect(legend?.textContent).toContain('Escritura');
    expect(legend?.querySelectorAll('generic-badge')).toHaveLength(2);
    expect(legend?.textContent?.trim().length).toBeGreaterThan('LecturaEscritura'.length);
  });

  it('counts the tools of each scope on the filter', () => {
    expect(scopeButton('Todas')?.textContent).toContain(String(TOTAL));
    expect(scopeButton('Lectura')?.textContent).toContain(String(READS));
    expect(scopeButton('Escritura')?.textContent).toContain(String(DRAFTS));
  });

  it('filters by scope, drops empty groups and keeps the counts', () => {
    scopeButton('Escritura')?.click();
    fixture.detectChanges();
    expect(results()).toBe(`${DRAFTS} de ${TOTAL} herramientas`);
    expect(rows()).toHaveLength(DRAFTS);
    const names = cards().map(card =>
      card.querySelector('[role="heading"][aria-level="3"]')?.textContent?.trim(),
    );
    expect(names).not.toContain('Cursos y estructura');
    cards().forEach(card => {
      expect(card.querySelector('.group-summary')?.textContent).not.toContain('Lectura');
      expect(card.querySelector('.group-count')?.textContent?.trim()).toBe(
        String(card.querySelectorAll('.tool-list li').length),
      );
    });
  });

  it('filters by text and keeps the matching rows visible', () => {
    search('pregunta');
    scopeButton('Escritura')?.click();
    fixture.detectChanges();
    expect(results()).toBe(`4 de ${TOTAL} herramientas`);
    expect(rows()).toHaveLength(4);
    expect(host.textContent).toContain('create_items');
    search('');
    expect(rows()).toHaveLength(DRAFTS);
  });

  it('marks each tool with its readable scope badge', () => {
    search('get_rubric');
    const row = rows()[0];
    expect(row.textContent).toContain('get_rubric');
    expect(row.querySelector('generic-badge')?.textContent?.trim()).toBe('Lectura');
  });

  it('offers to clear the filters when nothing matches', () => {
    search('zzz');
    expect(results()).toBe(`0 de ${TOTAL} herramientas`);
    expect(host.textContent).toContain('Ninguna herramienta coincide.');
    const clear = Array.from(
      host.querySelectorAll<HTMLButtonElement>('generic-empty-state button'),
    ).find(button => button.textContent?.includes('Limpiar filtros'));
    clear?.click();
    fixture.detectChanges();
    expect(results()).toBe(`${TOTAL} de ${TOTAL} herramientas`);
  });

  it('lists what the agent can never do', () => {
    expect(host.textContent).toContain('Lo que el agente no puede hacer');
    expect(host.querySelectorAll('.cannot li')).toHaveLength(8);
    expect(host.textContent).toContain('solo ve resúmenes agregados');
    expect(host.textContent).toContain('Ve lo mismo que vos');
  });
});
