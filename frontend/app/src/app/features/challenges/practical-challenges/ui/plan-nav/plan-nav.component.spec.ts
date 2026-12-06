import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { PlanItem } from '../../data-access/plan-items';
import { MATCH_MEDIA } from '../../data-access/viewport.service';

import { PlanNavComponent } from './plan-nav.component';

const item = (key: string, share: number | null, extra: Partial<PlanItem> = {}): PlanItem => ({
  key,
  family: 'ai',
  label: key.toUpperCase(),
  share,
  applicable: true,
  hasIssues: false,
  tone: 0,
  ...extra,
});

@Component({
  imports: [PlanNavComponent],
  template: `
    <app-plan-nav [items]="items" selected="a" groupLabel="Grupo">
      <p planNavTop class="top">top</p>
      <p planNavBottom class="bottom">bottom</p>
    </app-plan-nav>
  `,
})
class HostComponent {
  readonly items = [item('a', 60), item('b', 40)];
}

describe('PlanNavComponent', () => {
  const create = (items: readonly PlanItem[], selected = 'a') => {
    TestBed.configureTestingModule({ providers: [provideSpanishI18n()] });
    const fixture = TestBed.createComponent(PlanNavComponent);
    fixture.componentRef.setInput('items', items);
    fixture.componentRef.setInput('selected', selected);
    fixture.componentRef.setInput('groupLabel', 'Las corrige el sistema');
    const picked: string[] = [];
    fixture.componentInstance.selectItem.subscribe(key => picked.push(key));
    fixture.detectChanges();
    const root = fixture.nativeElement as HTMLElement;
    return { fixture, root, picked, rows: () => [...root.querySelectorAll<HTMLElement>('.row')] };
  };

  it('renders a row per item with its share', () => {
    const { rows, root } = create([item('a', 60), item('b', 40), item('instructions', null)]);

    expect(rows().length).toBe(3);
    expect(rows()[0].textContent).toContain('60 %');
    expect(rows()[1].textContent).toContain('40 %');
    expect(rows()[2].textContent).not.toContain('%');
    expect(root.querySelector('.group')?.textContent).toContain(
      'Las corrige el sistema · 2 · 100 %',
    );
  });

  it('lists a second group under the first and selects from it', () => {
    const { fixture, root, rows, picked } = create([item('a', 60, { family: 'system' })]);
    fixture.componentRef.setInput('extraItems', [item('b', 40), item('instructions', null)]);
    fixture.componentRef.setInput('extraGroupLabel', 'Las corrige la IA');
    fixture.detectChanges();

    const groups = [...root.querySelectorAll('.group')].map(group => group.textContent);
    expect(groups.length).toBe(2);
    expect(groups[0]).toContain('Las corrige el sistema · 1 · 60 %');
    expect(groups[1]).toContain('Las corrige la IA · 1 · 40 %');
    expect(rows().length).toBe(3);
    rows()[1].click();
    expect(picked).toEqual(['b']);
  });

  it('shows a literal system label as it is instead of translating it', () => {
    const { rows } = create([
      item('a', 100, { family: 'system', label: 'Short functions', literal: true }),
    ]);
    expect(rows()[0].textContent).toContain('Short functions');
  });

  it('writes shares with the separators of the active language', () => {
    const { rows, root } = create([item('a', 63.64), item('b', 36.36)]);

    expect(rows()[0].textContent).toContain('63,64 %');
    expect(root.querySelector('.group')?.textContent).toContain('100 %');
  });

  it('names an untitled AI criterion so the row is never empty', () => {
    const { rows } = create([item('a', 100, { label: '' })]);

    expect(rows()[0].textContent).toContain('Criterio sin nombre');
  });

  it('marks the selected row with aria-current', () => {
    const { rows } = create([item('a', 60), item('b', 40)], 'b');

    expect(rows()[0].getAttribute('aria-current')).toBeNull();
    expect(rows()[1].getAttribute('aria-current')).toBe('true');
  });

  it('shows Revisar on items with issues', () => {
    const { rows } = create([item('a', 60, { hasIssues: true }), item('b', 40)]);

    expect(rows()[0].textContent).toContain('Revisar');
    expect(rows()[1].textContent).not.toContain('Revisar');
  });

  it('emits select on click; a native button also answers Enter and Space', () => {
    const { rows, picked } = create([item('a', 60), item('b', 40)]);

    rows()[1].click();

    expect(picked).toEqual(['b']);
    expect(rows()[1].tagName).toBe('BUTTON');
  });

  it('disabled look and reason for non-applicable items', () => {
    const { rows } = create([
      item('a', 100),
      item('b', 0, { applicable: false, label: 'Rendimiento' }),
    ]);

    expect(rows()[1].getAttribute('data-applicable')).toBe('false');
    expect(rows()[1].textContent).toContain('No aplica a este lenguaje');
    expect(rows()[0].getAttribute('data-applicable')).toBe('true');
  });

  it('collapses to a rail and expands back with an accessible toggle', () => {
    const { root, fixture } = create([item('a', 60)]);
    const toggle = () => root.querySelector<HTMLElement>('.toggle');

    expect(toggle()?.getAttribute('aria-label')).toBe('Contraer el plan');
    expect(toggle()?.getAttribute('aria-expanded')).toBe('true');

    toggle()?.click();
    fixture.detectChanges();

    expect(toggle()?.getAttribute('aria-label')).toBe('Expandir el plan');
    expect(toggle()?.getAttribute('aria-expanded')).toBe('false');
    expect(root.querySelector('.body')?.hasAttribute('hidden')).toBe(true);
    expect(root.querySelectorAll('.dot').length).toBe(1);
  });

  it('never hides the list while the toggle is not available (narrow screens)', () => {
    let narrow = false;
    const listeners: (() => void)[] = [];
    const query = {
      get matches() {
        return narrow;
      },
      addEventListener: (_: string, listener: () => void) => listeners.push(listener),
      removeEventListener: () => undefined,
    } as unknown as MediaQueryList;
    TestBed.configureTestingModule({
      providers: [provideSpanishI18n(), { provide: MATCH_MEDIA, useValue: () => query }],
    });
    const fixture = TestBed.createComponent(PlanNavComponent);
    fixture.componentRef.setInput('items', [item('a', 60)]);
    fixture.componentRef.setInput('selected', 'a');
    fixture.componentRef.setInput('groupLabel', 'Grupo');
    fixture.detectChanges();
    const root = fixture.nativeElement as HTMLElement;
    root.querySelector<HTMLElement>('.toggle')?.click();
    fixture.detectChanges();
    expect(root.querySelector('.body')?.hasAttribute('hidden')).toBe(true);

    narrow = true;
    listeners.forEach(listener => listener());
    fixture.detectChanges();

    expect(root.querySelector('.body')?.hasAttribute('hidden')).toBe(false);
    expect(root.querySelectorAll('.dot').length).toBe(0);
  });

  it('projects the top and bottom slots', () => {
    TestBed.configureTestingModule({ providers: [provideSpanishI18n()] });
    const fixture = TestBed.createComponent(HostComponent);
    fixture.detectChanges();
    const root = fixture.nativeElement as HTMLElement;

    expect(root.querySelector('.body .top')).not.toBeNull();
    expect(root.querySelector('.body .bottom')).not.toBeNull();
  });
});
