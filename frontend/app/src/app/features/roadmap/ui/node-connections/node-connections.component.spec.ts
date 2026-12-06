import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { NodeConnectionsComponent } from './node-connections.component';

describe('NodeConnectionsComponent', () => {
  it('shows both empty directions without a toggle', async () => {
    await TestBed.configureTestingModule({
      imports: [NodeConnectionsComponent],
      providers: [provideSpanishI18n()],
    }).compileComponents();
    const fixture = TestBed.createComponent(NodeConnectionsComponent);
    fixture.detectChanges();
    const host = fixture.nativeElement as HTMLElement;
    expect(host.textContent).toContain('Necesita');
    expect(host.textContent).toContain('Desbloquea');
    expect(host.querySelector('.connections-toggle')).toBeNull();
    expect(host.querySelectorAll('h4.connections-title')).toHaveLength(1);
    expect(host.querySelectorAll('h5.section-label')).toHaveLength(2);
    fixture.componentRef.setInput('minimumXp', 150);
    fixture.detectChanges();
    expect(host.querySelector('.xp-pill')?.textContent?.trim()).toBe('150 XP');
  });
});
