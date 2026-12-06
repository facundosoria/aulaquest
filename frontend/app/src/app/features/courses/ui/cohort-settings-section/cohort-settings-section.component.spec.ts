import { ComponentFixture, TestBed } from '@angular/core/testing';

import { CohortSettingsSectionComponent } from './cohort-settings-section.component';
import { disclosureToggle, isDisclosureOpen } from '../../../../testing/disclosure.testing';

describe('CohortSettingsSectionComponent', () => {
  let fixture: ComponentFixture<CohortSettingsSectionComponent>;
  let component: CohortSettingsSectionComponent;

  function host(): HTMLElement {
    return fixture.nativeElement as HTMLElement;
  }

  /** Header of the kit disclosure: the title button, its summary and the chevron. */
  function head(): HTMLElement {
    return host().querySelector<HTMLElement>('generic-disclosure .head')!;
  }

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [CohortSettingsSectionComponent],
    }).compileComponents();
    fixture = TestBed.createComponent(CohortSettingsSectionComponent);
    component = fixture.componentInstance;
    fixture.componentRef.setInput('title', 'Apariencia');
    fixture.componentRef.setInput('icon', 'palette');
    fixture.componentRef.setInput('summary', 'Color: sin personalizar');
    fixture.detectChanges();
  });

  it('shows the title, the summary and the icon tile in its header', () => {
    expect(head().querySelector('h2')?.textContent).toContain('Apariencia');
    expect(head().querySelector('.tpi-disc-sum')?.textContent).toContain('Color: sin personalizar');
    expect(head().querySelector('.tile generic-icon')).toBeTruthy();
  });

  it('keeps the chevron at the end of the header', () => {
    expect(head().lastElementChild?.classList).toContain('chevron');
  });

  it('starts closed and opens from a click on the title button', async () => {
    expect(isDisclosureOpen(host())).toBe(false);

    disclosureToggle(host())!.click();
    await fixture.whenStable();
    fixture.detectChanges();

    expect(isDisclosureOpen(host())).toBe(true);
    expect(component.open()).toBe(true);
  });

  it('opens and closes from the bound value', () => {
    fixture.componentRef.setInput('open', true);
    fixture.detectChanges();
    expect(isDisclosureOpen(host())).toBe(true);

    fixture.componentRef.setInput('open', false);
    fixture.detectChanges();
    expect(isDisclosureOpen(host())).toBe(false);
  });

  it('carries no mark while it is untouched', () => {
    expect(host().classList).not.toContain('is-modified');
    expect(host().classList).not.toContain('is-invalid');
    expect(host().classList).not.toContain('is-danger');
  });

  it('marks pending changes', () => {
    fixture.componentRef.setInput('state', 'modified');
    fixture.detectChanges();

    expect(host().classList).toContain('is-modified');
    expect(host().classList).not.toContain('is-invalid');
  });

  it('marks an invalid field', () => {
    fixture.componentRef.setInput('state', 'invalid');
    fixture.detectChanges();

    expect(host().classList).toContain('is-invalid');
    expect(host().classList).not.toContain('is-modified');
  });

  it('switches back to no mark once the state is cleared', () => {
    fixture.componentRef.setInput('state', 'invalid');
    fixture.detectChanges();
    fixture.componentRef.setInput('state', 'idle');
    fixture.detectChanges();

    expect(host().classList).not.toContain('is-invalid');
  });

  it('takes the danger tone for destructive actions', () => {
    fixture.componentRef.setInput('tone', 'danger');
    fixture.detectChanges();

    expect(host().classList).toContain('is-danger');
  });

  it('shows no icon tile when it has no icon', () => {
    fixture.componentRef.setInput('icon', null);
    fixture.detectChanges();

    expect(head().querySelector('.tile')).toBeNull();
  });

  it('shows no summary line when the summary is empty', () => {
    fixture.componentRef.setInput('summary', '');
    fixture.detectChanges();

    expect(head().querySelector('.tpi-disc-sum')).toBeNull();
  });
});
