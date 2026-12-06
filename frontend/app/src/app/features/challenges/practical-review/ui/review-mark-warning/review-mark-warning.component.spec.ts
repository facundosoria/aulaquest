import { TestBed } from '@angular/core/testing';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { ReviewMarkWarningComponent } from './review-mark-warning.component';

describe('ReviewMarkWarningComponent', () => {
  beforeEach(() => TestBed.configureTestingModule({ providers: [provideSpanishI18n()] }));

  it('shows no warning without a confirmed projection', () => {
    const fixture = TestBed.createComponent(ReviewMarkWarningComponent);
    fixture.detectChanges();
    expect((fixture.nativeElement as HTMLElement).querySelector('generic-callout')).toBeNull();
  });

  it('shows the written rationale as text and explicitly preserves the grade', () => {
    const fixture = TestBed.createComponent(ReviewMarkWarningComponent);
    fixture.componentRef.setInput('mark', {
      motive: 'OTHER',
      severity: 'SERIOUS',
      state: 'CONFIRMED',
      rationale: '<script>not executable</script> Detailed professor rationale.',
      confirmedAt: '2026-10-20T12:00:00Z',
    });
    fixture.detectChanges();
    const host = fixture.nativeElement as HTMLElement;
    expect(host.textContent).toContain('La nota del intento no cambió.');
    expect(host.querySelector('.rationale')?.textContent).toContain(
      '<script>not executable</script>',
    );
    expect(host.querySelector('script')).toBeNull();
    fixture.componentRef.setInput('mark', null);
    fixture.detectChanges();
    expect(host.querySelector('generic-callout')).toBeNull();
  });
});
