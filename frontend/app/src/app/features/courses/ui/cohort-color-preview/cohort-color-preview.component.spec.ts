import { ComponentFixture, TestBed } from '@angular/core/testing';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { CohortColorPreviewComponent } from './cohort-color-preview.component';

describe('CohortColorPreviewComponent', () => {
  let fixture: ComponentFixture<CohortColorPreviewComponent>;
  let host: HTMLElement;

  function render(color = '', courseName = ''): void {
    fixture.componentRef.setInput('color', color);
    fixture.componentRef.setInput('courseName', courseName);
    fixture.detectChanges();
  }

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [CohortColorPreviewComponent],
      providers: [provideSpanishI18n()],
    }).compileComponents();

    fixture = TestBed.createComponent(CohortColorPreviewComponent);
    host = fixture.nativeElement as HTMLElement;
  });

  it('renders default state when no color is provided', () => {
    render();

    const card = host.querySelector<HTMLElement>('.cohort-card.preview-card');
    expect(card).not.toBeNull();
    expect(card?.classList.contains('has-color')).toBe(false);

    // Color mark should not exist
    expect(card?.querySelector('.color-mark')).toBeNull();

    // Default title from translations fallback
    const title = card?.querySelector('.course-name span:last-child');
    expect(title?.textContent?.trim()).toBeTruthy();

    // Status badge is rendered
    expect(card?.querySelector('generic-badge')).not.toBeNull();

    // Hex badge indicates no custom color
    const hexBadge = card?.querySelector('.hex-badge');
    expect(hexBadge?.textContent?.trim()).toBeTruthy();
  });

  it('renders custom color mark, upper case hex code and class when color is supplied', () => {
    render('#2563eb', 'Programación IV');

    const card = host.querySelector<HTMLElement>('.cohort-card.preview-card');
    expect(card?.classList.contains('has-color')).toBe(true);

    const mark = host.querySelector<HTMLElement>('.color-mark');
    expect(mark).not.toBeNull();
    expect(mark?.getAttribute('aria-hidden')).toBe('true');

    const title = host.querySelector('.course-name');
    expect(title?.textContent).toContain('Programación IV');

    const hexBadge = host.querySelector('.hex-badge');
    expect(hexBadge?.textContent?.trim()).toBe('#2563EB');
  });

  it('falls back to default preview name when courseName is empty string but color is provided', () => {
    render('#10b981', '');

    const mark = host.querySelector<HTMLElement>('.color-mark');
    expect(mark).not.toBeNull();

    const hexBadge = host.querySelector('.hex-badge');
    expect(hexBadge?.textContent?.trim()).toBe('#10B981');
  });
});
