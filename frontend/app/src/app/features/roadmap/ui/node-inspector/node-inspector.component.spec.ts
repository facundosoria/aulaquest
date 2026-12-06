import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';

import { RegionalFormatService } from '../../../../core/format';
import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { NodeInspectorComponent } from './node-inspector.component';

describe('NodeInspectorComponent', () => {
  it('shows saved node details without editing controls', async () => {
    await TestBed.configureTestingModule({
      imports: [NodeInspectorComponent],
      providers: [provideSpanishI18n()],
    }).compileComponents();
    const fixture = TestBed.createComponent(NodeInspectorComponent);
    fixture.componentRef.setInput('name', 'Entrega');
    fixture.componentRef.setInput('typeLabel', 'Desafío práctico');
    fixture.componentRef.setInput('unitName', 'Unidad 1');
    fixture.componentRef.setInput('activity', {
      id: 'a',
      name: 'Entrega',
      type: 'practical-challenge',
      isMandatory: true,
      positionX: 0,
      positionY: 0,
      allowedRetries: 2,
    });
    fixture.detectChanges();
    const element = fixture.nativeElement as HTMLElement;
    expect(element.textContent).toContain('Entrega');
    expect(element.textContent).toContain('Intentos que no consumen vidas');
    expect(element.textContent).toContain('2');
    expect(element.querySelector('input, select')).toBeNull();
    const back = element.querySelector('button[genericIconButton]');
    expect(back?.getAttribute('aria-label')).toBeTruthy();
    expect(back?.querySelector('generic-icon')?.getAttribute('name')).toBe('arrow-left');
  });

  it('formats window bounds in the active locale and falls back for invalid dates', async () => {
    await TestBed.configureTestingModule({
      imports: [NodeInspectorComponent],
      providers: [provideSpanishI18n()],
    }).compileComponents();
    const fixture = TestBed.createComponent(NodeInspectorComponent);
    fixture.componentRef.setInput('name', 'Node');
    const activity = {
      id: 'a',
      name: 'Node',
      type: 'theory',
      isMandatory: true,
      positionX: 0,
      positionY: 0,
    };
    fixture.componentRef.setInput('activity', {
      ...activity,
      availableFrom: '2026-11-01T01:40:00Z',
      availableUntil: '2026-11-08T01:40:00Z',
    });
    fixture.detectChanges();
    const element = fixture.nativeElement as HTMLElement;
    const stat = element.querySelector<HTMLElement>('.window-bounded')!;
    // The component formats with the active system settings (SYS-02/03/04), not raw `Intl`.
    const expected = TestBed.inject(RegionalFormatService).dateTime('2026-11-01T01:40:00Z');
    expect(stat.textContent).toContain(`Desde ${expected}`);
    expect(stat.textContent).toContain('Hasta ');
    expect(stat.textContent).not.toContain('2026-11-01T01:40:00Z');
    expect(stat.textContent).toContain('\n');

    fixture.componentRef.setInput('activity', { ...activity, availableUntil: 'not-a-date' });
    fixture.detectChanges();
    expect(stat.textContent).toContain('Hasta not-a-date');
    expect(stat.textContent).not.toContain('Desde');

    fixture.componentRef.setInput('activity', activity);
    fixture.detectChanges();
    expect(element.textContent).toContain('Sin límite');
    expect(element.querySelector('.window-bounded')).toBeNull();
  });
});
