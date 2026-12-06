import { TestBed } from '@angular/core/testing';
import { describe, it, expect, beforeEach } from 'vitest';
import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { NodeMenuDetailComponent } from './node-menu-detail.component';
import type { NodeRow } from './unit-node-list.component';

const lockedRow: NodeRow = {
  id: 'locked',
  group: 'locked',
  locked: true,
  title: 'Contenido 1',
  meta: '',
  reason: '',
  typeIcon: 'book',
  statusLabel: 'Bloqueado',
  statusTone: 'gold',
  statusIcon: 'lock',
  selected: false,
  next: false,
  notes: ['Completá primero html.'],
  fog: '',
  action: { targetId: 'html', label: 'Ir a html', ariaLabel: 'Ir a html', button: true },
};

describe('NodeMenuDetailComponent', () => {
  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [NodeMenuDetailComponent],
      providers: [provideSpanishI18n()],
    }).compileComponents();
  });

  it('stays closed until a node is requested', () => {
    const fixture = TestBed.createComponent(NodeMenuDetailComponent);
    fixture.detectChanges();
    expect((fixture.nativeElement as HTMLElement).querySelector('[role="dialog"]')).toBeNull();
  });

  it('shows a generic locked title and routes the prerequisite independently of the node', () => {
    const fixture = TestBed.createComponent(NodeMenuDetailComponent);
    fixture.componentRef.setInput('row', lockedRow);
    const targets: string[] = [];
    fixture.componentInstance.navigate.subscribe(id => targets.push(id));
    fixture.detectChanges();
    const host = fixture.nativeElement as HTMLElement;
    expect(host.textContent).toContain('Contenido 1');
    expect(host.textContent).toContain('Bloqueado');
    expect(host.textContent).toContain('Completá primero html.');
    [...host.querySelectorAll('button')]
      .find(button => button.textContent?.includes('Ir al requisito'))!
      .click();
    expect(targets).toEqual(['html']);
  });

  it('shows the obligation and reading state of an available node', () => {
    const fixture = TestBed.createComponent(NodeMenuDetailComponent);
    fixture.componentRef.setInput('row', {
      ...lockedRow,
      id: 'html',
      title: 'html',
      locked: false,
      group: 'open',
      meta: 'Contenido · Obligatorio',
      statusLabel: 'Pendiente de lectura',
      statusTone: 'neutral',
      notes: [],
      action: { targetId: 'html', label: 'Ir al nodo', ariaLabel: 'Ir a html', button: false },
    });
    fixture.detectChanges();
    expect((fixture.nativeElement as HTMLElement).textContent).toContain('Contenido · Obligatorio');
    expect((fixture.nativeElement as HTMLElement).textContent).toContain('Pendiente de lectura');
    expect((fixture.nativeElement as HTMLElement).textContent).not.toContain('Ir al requisito');
  });

  it('dismisses through the close action and never offers an unavailable prerequisite', () => {
    const fixture = TestBed.createComponent(NodeMenuDetailComponent);
    fixture.componentRef.setInput('row', { ...lockedRow, action: undefined });
    let dismissed = 0;
    fixture.componentInstance.dismissed.subscribe(() => dismissed++);
    fixture.detectChanges();
    const host = fixture.nativeElement as HTMLElement;
    expect(host.textContent).not.toContain('Ir al requisito');
    [...host.querySelectorAll('button')]
      .find(button => button.textContent?.trim() === 'Cerrar')!
      .click();
    expect(dismissed).toBe(1);
  });

  it('offers «Leer» on a readable node and says «Releer» once it was read', () => {
    const open: NodeRow = {
      ...lockedRow,
      id: 'link',
      title: 'Soy un link',
      locked: false,
      group: 'open',
      notes: [],
      action: { targetId: 'link', label: 'Ir al nodo', ariaLabel: 'Ir a link', button: false },
      readable: { reread: false },
    };
    const fixture = TestBed.createComponent(NodeMenuDetailComponent);
    fixture.componentRef.setInput('row', open);
    const asked: string[] = [];
    fixture.componentInstance.read.subscribe(id => asked.push(id));
    fixture.detectChanges();
    const host = fixture.nativeElement as HTMLElement;
    const button = (label: string): HTMLButtonElement | undefined =>
      [...host.querySelectorAll('button')].find(b => b.textContent?.trim() === label);
    button('Leer')!.click();
    expect(asked).toEqual(['link']);
    expect(button('Releer')).toBeUndefined();

    fixture.componentRef.setInput('row', { ...open, readable: { reread: true } });
    fixture.detectChanges();
    expect(button('Releer')).toBeDefined();
    expect(button('Leer')).toBeUndefined();
  });

  it('never offers reading on a locked node', () => {
    const fixture = TestBed.createComponent(NodeMenuDetailComponent);
    fixture.componentRef.setInput('row', lockedRow);
    fixture.detectChanges();
    const buttons = [...(fixture.nativeElement as HTMLElement).querySelectorAll('button')];
    expect(buttons.some(b => ['Leer', 'Releer'].includes(b.textContent?.trim() ?? ''))).toBe(false);
  });
});
