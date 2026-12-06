import { TestBed } from '@angular/core/testing';

import { provideSpanishI18n } from '../../../../../../core/i18n/i18n-testing';
import { EVIDENCE_EVENT_CATALOG } from '../../evidence-catalog';
import { EvidenceCatalogComponent } from './evidence-catalog.component';
import { disclosureToggle } from '../../../../../../testing/disclosure.testing';

describe('EvidenceCatalogComponent', () => {
  it('preserves five groups and makes every known type explanation independently available', () => {
    TestBed.configureTestingModule({
      imports: [EvidenceCatalogComponent],
      providers: [provideSpanishI18n()],
    });
    const fixture = TestBed.createComponent(EvidenceCatalogComponent);
    fixture.detectChanges();
    const root = fixture.nativeElement as HTMLElement;
    // The title carries the count of the group, so adding an event must not break this spec.
    const connectionCount = Object.values(EVIDENCE_EVENT_CATALOG).filter(
      entry => entry.group === 'connection',
    ).length;
    expect(root.querySelectorAll('generic-disclosure').length).toBe(5);
    expect(root.querySelector('.tpi-count')).toBeNull();
    expect(disclosureToggle(root)?.textContent).toContain(`Conexión · ${connectionCount}`);
    expect(root.querySelectorAll('app-evidence-event-help').length).toBe(
      Object.keys(EVIDENCE_EVENT_CATALOG).length,
    );
    expect(root.textContent).toContain('Conexión');
    expect(root.textContent).toContain('Asistencia de IA');
    expect(root.textContent).not.toContain('APP_FOCUS_LOST');
    const controls = [...root.querySelectorAll('button[aria-controls]')].map(button =>
      button.getAttribute('aria-controls'),
    );
    expect(new Set(controls).size).toBe(controls.length);
    expect(root.querySelector('button button')).toBeNull();
  });
});
