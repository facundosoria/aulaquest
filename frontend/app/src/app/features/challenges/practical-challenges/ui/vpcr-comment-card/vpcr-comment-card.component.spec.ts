import { ComponentFixture, TestBed } from '@angular/core/testing';
import { beforeEach, describe, expect, it } from 'vitest';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { VpcrCommentCardComponent } from './vpcr-comment-card.component';

describe('VpcrCommentCardComponent', () => {
  let fixture: ComponentFixture<VpcrCommentCardComponent>;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [VpcrCommentCardComponent],
      providers: [provideSpanishI18n()],
    }).compileComponents();

    fixture = TestBed.createComponent(VpcrCommentCardComponent);
    fixture.componentRef.setInput('location', 'src/Main.java · línea 4');
    fixture.componentRef.setInput('body', 'Rename the variable');
    fixture.detectChanges();
  });

  function text(): string {
    return (fixture.nativeElement as HTMLElement).textContent ?? '';
  }

  it('shows the severity, the location and what the reviewer wrote', () => {
    fixture.componentRef.setInput('severity', 'MAJOR');
    fixture.detectChanges();

    expect(text()).toContain('Mayor');
    expect(text()).toContain('src/Main.java · línea 4');
    expect(text()).toContain('Rename the variable');
  });

  it('draws no severity badge for a comment the service returns without one', () => {
    expect(text()).not.toContain('Sugerencia');
    expect((fixture.nativeElement as HTMLElement).querySelector('generic-badge')).toBeNull();
  });

  it('shows the suggested fix in a code box only when there is one', () => {
    expect((fixture.nativeElement as HTMLElement).querySelector('generic-code-block')).toBeNull();

    fixture.componentRef.setInput('suggestedFix', 'int total = subtotal.subtract(discount);');
    fixture.detectChanges();

    expect(text()).toContain('Solución sugerida');
    expect(text()).toContain('int total = subtotal.subtract(discount);');
  });
});
