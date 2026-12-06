import { TestBed } from '@angular/core/testing';

import { provideSpanishI18n } from '../../../../../../core/i18n/i18n-testing';

import { EstimatedAmountsNoteComponent } from './estimated-amounts-note.component';

describe('EstimatedAmountsNoteComponent', () => {
  it('tells the admin that the amounts are estimated and may differ from the invoice', () => {
    TestBed.configureTestingModule({
      imports: [EstimatedAmountsNoteComponent],
      providers: [provideSpanishI18n()],
    });
    const fixture = TestBed.createComponent(EstimatedAmountsNoteComponent);
    fixture.detectChanges();

    const text = (fixture.nativeElement as HTMLElement).textContent ?? '';
    expect(text).toContain('Importes estimados');
    expect(text).toContain('factura');
  });
});
