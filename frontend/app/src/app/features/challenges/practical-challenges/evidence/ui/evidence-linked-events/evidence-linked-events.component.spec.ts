import { ComponentFixture, TestBed } from '@angular/core/testing';

import { provideSpanishI18n } from '../../../../../../core/i18n/i18n-testing';
import { TimelineItem } from '../../evidence-panel.models';
import { EvidenceLinkedEventsComponent } from './evidence-linked-events.component';

describe('EvidenceLinkedEventsComponent', () => {
  let fixture: ComponentFixture<EvidenceLinkedEventsComponent>;
  const event = (eventId: string, type = 'EDITOR_PASTE'): TimelineItem => ({
    eventId,
    type,
    sessionId: 'session',
    serverTs: '2026-10-20T06:35:07Z',
    clientTs: null,
    confidence: 'CLIENT_REPORTED',
    confidenceExplanation: '',
    confidenceReferences: [],
    source: 'CLIENT',
    summary: 'Technical summary must not replace the event name',
    payloadAvailable: true,
    payloadErased: false,
    flagCodes: [],
  });

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideSpanishI18n()] });
    fixture = TestBed.createComponent(EvidenceLinkedEventsComponent);
  });

  it('shows only distinct exact links with readable names and dates, never raw IDs or unrelated activity', () => {
    fixture.componentRef.setInput('eventIds', ['linked', 'linked']);
    fixture.componentRef.setInput('metadata', [event('linked'), event('unrelated', 'AI_RESPONSE')]);
    fixture.detectChanges();
    const root = fixture.nativeElement as HTMLElement;
    expect(root.querySelectorAll('li').length).toBe(1);
    expect(root.textContent).toContain('Pegado');
    expect(root.textContent).not.toContain('Technical summary');
    expect(root.textContent).not.toContain('linked');
    expect(root.querySelector('time')?.dateTime).toBe('2026-10-20T06:35:07Z');
    const selected: string[] = [];
    fixture.componentInstance.eventSelected.subscribe(id => selected.push(id));
    root.querySelector<HTMLButtonElement>('button')!.click();
    expect(selected).toEqual(['linked']);
  });

  it('keeps unavailable references explicit and updates when their metadata arrives', () => {
    fixture.componentRef.setInput('eventIds', ['missing']);
    fixture.detectChanges();
    const root = fixture.nativeElement as HTMLElement;
    expect(root.textContent).toContain('sin detalle disponible');
    expect(root.textContent).not.toContain('missing');
    fixture.componentRef.setInput('metadata', [event('missing')]);
    fixture.detectChanges();
    expect(root.textContent).toContain('Pegado');
    expect(root.textContent).not.toContain('sin detalle disponible');
    fixture.componentRef.setInput('eventIds', []);
    fixture.detectChanges();
    expect(root.textContent).toContain('No hay eventos individuales vinculados.');
  });
});
