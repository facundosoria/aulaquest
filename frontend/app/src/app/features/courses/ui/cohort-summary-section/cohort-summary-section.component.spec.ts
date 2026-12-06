import { ComponentFixture, TestBed } from '@angular/core/testing';

import { disclosureToggle, isDisclosureOpen } from '../../../../testing/disclosure.testing';
import { CohortSummarySectionComponent } from './cohort-summary-section.component';

describe('CohortSummarySectionComponent', () => {
  let fixture: ComponentFixture<CohortSummarySectionComponent>;
  let component: CohortSummarySectionComponent;

  const host = (): HTMLElement => fixture.nativeElement as HTMLElement;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [CohortSummarySectionComponent],
    }).compileComponents();
    fixture = TestBed.createComponent(CohortSummarySectionComponent);
    component = fixture.componentInstance;
    fixture.componentRef.setInput('title', 'Matrícula');
    fixture.componentRef.setInput('icon', 'users');
    fixture.componentRef.setInput('summary', 'Validadas: 38');
    fixture.detectChanges();
  });

  it('shows the icon tile, the title and the summary line in its header', () => {
    expect(host().querySelector('.head .tile generic-icon')).not.toBeNull();
    expect(host().querySelector('h2 .title-text')?.textContent).toContain('Matrícula');
    expect(host().querySelector('.tpi-disc-sum')?.textContent).toContain('Validadas: 38');
  });

  it('starts closed and opens and closes from a click on the title button', async () => {
    expect(isDisclosureOpen(host())).toBe(false);

    disclosureToggle(host())!.click();
    await fixture.whenStable();
    fixture.detectChanges();
    expect(isDisclosureOpen(host())).toBe(true);
    expect(component.open()).toBe(true);

    disclosureToggle(host())!.click();
    await fixture.whenStable();
    fixture.detectChanges();
    expect(isDisclosureOpen(host())).toBe(false);
  });

  it('follows the bound open value', () => {
    fixture.componentRef.setInput('open', true);
    fixture.detectChanges();
    expect(isDisclosureOpen(host())).toBe(true);

    fixture.componentRef.setInput('open', false);
    fixture.detectChanges();
    expect(isDisclosureOpen(host())).toBe(false);
  });
});
