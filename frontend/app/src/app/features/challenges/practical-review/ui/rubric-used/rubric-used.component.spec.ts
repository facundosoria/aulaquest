import { provideSystemSettingsTesting } from '../../../../../core/config/system-settings/system-settings.testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';

import { I18nPort } from '../../../../../core/i18n';
import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';

import { RubricView } from '../../data-access/attempt-feedback.rules';
import { RubricUsedComponent } from './rubric-used.component';

const rubric = (overrides: Partial<RubricView>): RubricView => ({
  mode: 'preset',
  presetName: 'Base',
  presetVersion: 3,
  profileName: null,
  profileVersion: null,
  correctnessThreshold: 60,
  weights: [{ dimension: 'CORRECTNESS', weight: 70 }],
  styleChecks: null,
  ...overrides,
});

describe('RubricUsedComponent', () => {
  let fixture: ComponentFixture<RubricUsedComponent>;
  let component: RubricUsedComponent;
  let host: HTMLElement;
  let i18n: I18nPort;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [RubricUsedComponent],
      providers: [provideSystemSettingsTesting(), provideSpanishI18n()],
    }).compileComponents();

    fixture = TestBed.createComponent(RubricUsedComponent);
    component = fixture.componentInstance;
    host = fixture.nativeElement as HTMLElement;
    i18n = TestBed.inject(I18nPort);
    fixture.componentRef.setInput('rubric', rubric({}));
    fixture.detectChanges();
  });

  it('names the preset and its version, and formats the threshold', () => {
    expect(component.baseName()).toBe('Base v3');
    expect(component.profileName()).toBeNull();
    expect(component.threshold()).toBe('60');
    expect(host.textContent).toContain(i18n.t('practicalReview.rubric.base', { name: 'Base v3' }));
    expect(host.textContent).toContain('60 %');
  });

  it('names the custom profile and its version', () => {
    fixture.componentRef.setInput(
      'rubric',
      rubric({
        mode: 'custom',
        presetName: null,
        presetVersion: null,
        profileName: 'Custom',
        profileVersion: 2,
      }),
    );
    fixture.detectChanges();

    expect(component.baseName()).toBe('Custom v2');
    expect(component.profileName()).toBe('Custom v2');
    expect(host.textContent).toContain(i18n.t('practicalReview.rubric.profile'));
  });

  it('prefers the preset as base and keeps the custom profile separate', () => {
    fixture.componentRef.setInput(
      'rubric',
      rubric({
        mode: 'custom',
        presetName: 'Base',
        presetVersion: 3,
        profileName: 'Custom',
        profileVersion: 2,
      }),
    );
    fixture.detectChanges();

    expect(component.baseName()).toBe('Base v3');
    expect(component.profileName()).toBe('Custom v2');
  });

  it('omits the version when it is unknown', () => {
    fixture.componentRef.setInput('rubric', rubric({ presetVersion: null }));
    fixture.detectChanges();

    expect(component.baseName()).toBe('Base');
    expect(host.textContent).toContain(i18n.t('practicalReview.rubric.base', { name: 'Base' }));
  });

  it('renders the weights and the active style criteria', () => {
    fixture.componentRef.setInput('rubric', rubric({ styleChecks: ['NAMING', 'LONG_METHOD'] }));
    fixture.detectChanges();

    expect(host.querySelectorAll('.weight').length).toBe(1);
    expect(host.querySelectorAll('.check').length).toBe(2);
    expect(host.textContent).toContain(i18n.t('rubricAuthoring.style.criteria.NAMING.title'));
    expect(host.textContent).toContain(i18n.t('rubricAuthoring.style.criteria.LONG_METHOD.title'));
  });

  it('distinguishes unknown style checks from no active checks', () => {
    fixture.componentRef.setInput('rubric', rubric({ styleChecks: null }));
    fixture.detectChanges();
    expect(host.textContent).toContain(i18n.t('practicalReview.rubric.styleChecksUnknown'));

    fixture.componentRef.setInput('rubric', rubric({ styleChecks: [] }));
    fixture.detectChanges();
    expect(host.textContent).toContain(i18n.t('practicalReview.rubric.styleChecksNone'));
  });

  it('falls back to the raw id for a style check the dictionary does not know', () => {
    fixture.componentRef.setInput('rubric', rubric({ styleChecks: ['unknown-check'] }));
    fixture.detectChanges();

    expect(component.styleCheckLabels()).toEqual([{ id: 'unknown-check', label: 'unknown-check' }]);
    expect(host.textContent).toContain('unknown-check');
  });

  it('hides the weights section when the rubric has no weights', () => {
    fixture.componentRef.setInput('rubric', rubric({ weights: [] }));
    fixture.detectChanges();

    expect(host.querySelector('.weights')).toBeNull();
  });

  it('hides the threshold row when it is unknown', () => {
    fixture.componentRef.setInput('rubric', rubric({ correctnessThreshold: null }));
    fixture.detectChanges();

    expect(component.threshold()).toBeNull();
    expect(host.textContent).not.toContain(i18n.t('practicalReview.rubric.threshold'));
  });
});
