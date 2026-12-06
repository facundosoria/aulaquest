import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';

import { GenericConfirmModal } from '@2026-p4-fe/ui';

import {
  DEFAULT_SECTION_SETTINGS_RESPONSE,
  SectionResponse,
} from '../../data-access/section.models';
import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { SectionDeleteConfirmModalComponent } from './section-delete-confirm-modal.component';

const SECTION: SectionResponse = {
  id: 's1',
  courseCohortId: 'c1',
  title: 'Unidad 3',
  description: '',
  orderIndex: 2,
  isVisible: false,
  isActive: true,
  activeActivityCount: 5,
  settings: DEFAULT_SECTION_SETTINGS_RESPONSE,
  createdAt: '2026-01-01T00:00:00Z',
  updatedAt: '2026-01-01T00:00:00Z',
};

describe('SectionDeleteConfirmModalComponent', () => {
  let fixture: ComponentFixture<SectionDeleteConfirmModalComponent>;
  let component: SectionDeleteConfirmModalComponent;
  let compiled: HTMLElement;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      providers: [provideSpanishI18n()],
      imports: [SectionDeleteConfirmModalComponent],
    }).compileComponents();
    fixture = TestBed.createComponent(SectionDeleteConfirmModalComponent);
    component = fixture.componentInstance;
    compiled = fixture.nativeElement as HTMLElement;
    fixture.componentRef.setInput('section', SECTION);
    fixture.detectChanges();
  });

  it('is a destructive confirmation that waits for the server before closing', () => {
    const modal = fixture.debugElement.query(By.directive(GenericConfirmModal))
      .componentInstance as GenericConfirmModal;

    expect(modal.destructive()).toBe(true);
    expect(modal.closeOnConfirm()).toBe(false);
    expect(modal.confirmDisabled()).toBe(false);

    fixture.componentRef.setInput('submitting', true);
    fixture.detectChanges();

    expect(modal.confirmDisabled()).toBe(true);
    expect(modal.cancelDisabled()).toBe(true);
  });

  it('reports the affected activity count and the consequences', () => {
    const text = compiled.textContent ?? '';
    expect(text).toContain('5');
    expect(text).toContain('actividad');
    expect(text).toContain('dejarán de ver');
    expect(text).toContain('progreso');
    expect(text).toContain('no se puede restaurar');
  });

  it('emits confirmed when the destructive action is pressed', () => {
    let confirmed = false;
    component.confirmed.subscribe(() => (confirmed = true));

    const confirmBtn = fixture.debugElement
      .queryAll(By.css('generic-button'))
      .find(b => (b.nativeElement as HTMLElement).textContent?.includes('Dar de baja'));
    confirmBtn?.triggerEventHandler('click', null);

    expect(confirmed).toBe(true);
  });

  it('emits cancelled when cancel is pressed', () => {
    let cancelled = false;
    component.cancelled.subscribe(() => (cancelled = true));

    const cancelBtn = fixture.debugElement
      .queryAll(By.css('generic-button'))
      .find(b => (b.nativeElement as HTMLElement).textContent?.includes('Cancelar'));
    cancelBtn?.triggerEventHandler('click', null);

    expect(cancelled).toBe(true);
  });

  it('shows an in-progress label while submitting', () => {
    fixture.componentRef.setInput('submitting', true);
    fixture.detectChanges();
    expect(compiled.textContent).toContain('Dando de baja...');
  });
});
