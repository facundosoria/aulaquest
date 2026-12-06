import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';

import { provideSpanishI18n } from '../../../../../../core/i18n/i18n-testing';

import { AttentionItem } from '../../data-access/attention';
import { AttentionQueueComponent } from './attention-queue.component';

const item = (overrides: Partial<AttentionItem> = {}): AttentionItem => ({
  id: 'alert-1',
  kind: 'alert',
  severity: 'danger',
  title: 'Tasa de reprobación fuera del umbral',
  detail: 'Curso C-1 · valor 31 · hace 1 h',
  action: 'Ver alerta',
  route: '/admin/alerts',
  ...overrides,
});

describe('AttentionQueueComponent', () => {
  let fixture: ComponentFixture<AttentionQueueComponent>;

  function render(items: AttentionItem[], hidden = 0): HTMLElement {
    TestBed.configureTestingModule({
      imports: [AttentionQueueComponent],
      providers: [provideRouter([]), provideSpanishI18n()],
    });
    fixture = TestBed.createComponent(AttentionQueueComponent);
    fixture.componentRef.setInput('items', items);
    fixture.componentRef.setInput('hidden', hidden);
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  it('says nothing needs attention when there are no items', () => {
    const host = render([]);

    expect(host.textContent).toContain('Todo en orden. No hay nada que atender.');
    expect(host.querySelector('ul')).toBeNull();
  });

  it('links each item to the screen that solves it', () => {
    const host = render([
      item(),
      item({ id: 's', route: '/admin/ingestion', action: 'Revisar fuente' }),
    ]);

    const links = Array.from(host.querySelectorAll<HTMLAnchorElement>('a.action'));
    expect(links.map(link => [link.textContent?.trim(), link.getAttribute('href')])).toEqual([
      ['Ver alerta', '/admin/alerts'],
      ['Revisar fuente', '/admin/ingestion'],
    ]);
  });

  it('spells out how serious each item is, so color is never the only signal', () => {
    const host = render([item(), item({ id: 's', severity: 'warning' })]);

    const badges = Array.from(host.querySelectorAll('generic-badge')).map(badge =>
      badge.textContent?.trim(),
    );
    expect(badges).toEqual(['Urgente', 'Atención']);
  });

  it('offers to see the items that did not fit', () => {
    const host = render([item()], 3);

    const more = host.querySelector<HTMLAnchorElement>('a.more');
    expect(more?.textContent?.trim()).toBe('Ver 3 más');
    // The list of alerts, not the thresholds tab the alerts screen opens on.
    expect(more?.getAttribute('href')).toBe('/admin/alerts?tab=alerts');
  });

  it('does not offer more when everything fit', () => {
    const host = render([item()]);

    expect(host.querySelector('a.more')).toBeNull();
  });
});
