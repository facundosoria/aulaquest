import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { beforeEach, describe, expect, it, vi } from 'vitest';

import { GenericInput, GenericSlider } from '@2026-p4-fe/ui';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { ScoreBarComponent } from './score-bar.component';

describe('ScoreBarComponent', () => {
  let fixture: ComponentFixture<ScoreBarComponent>;
  const text = (): string => (fixture.nativeElement as HTMLElement).textContent ?? '';
  const slider = (): GenericSlider =>
    fixture.debugElement.query(By.directive(GenericSlider)).componentInstance as GenericSlider;
  const exact = (): GenericInput =>
    fixture.debugElement.query(By.directive(GenericInput)).componentInstance as GenericInput;

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [ScoreBarComponent],
      providers: [provideSpanishI18n()],
    });
    fixture = TestBed.createComponent(ScoreBarComponent);
    fixture.componentRef.setInput('label', 'Puntaje del nivel bajo');
    fixture.componentRef.setInput('exactLabel', 'Puntaje exacto del nivel bajo');
    fixture.componentRef.setInput('value', 72);
    fixture.detectChanges();
  });

  it('writes the zone besides coloring the bar, so color is never the only sign', () => {
    expect(text()).toContain('Zona alta');
    expect(slider().tone()).toBe('success');
    fixture.componentRef.setInput('value', 55);
    fixture.detectChanges();
    expect(text()).toContain('Zona media');
    expect(slider().tone()).toBe('warning');
    fixture.componentRef.setInput('value', 10);
    fixture.detectChanges();
    expect(text()).toContain('Zona baja');
    expect(slider().tone()).toBe('danger');
  });

  it('says when there is no score yet', () => {
    fixture.componentRef.setInput('value', null);
    fixture.detectChanges();
    expect(text()).toContain('Sin puntaje');
    expect(slider().tone()).toBe('neutral');
    expect(exact().value()).toBe('');
  });

  it('reports the dragged value and the typed one, within 0 to 100', () => {
    const changes = vi.fn();
    fixture.componentInstance.valueChange.subscribe(changes);
    slider().value.set(40.4);
    exact().value.set('150');
    exact().value.set('abc');
    expect(changes.mock.calls).toEqual([[40], [100]]);
  });

  it('shows the large percentage only where asked', () => {
    expect((fixture.nativeElement as HTMLElement).querySelector('.big')).toBeNull();
    fixture.componentRef.setInput('large', true);
    fixture.detectChanges();
    expect((fixture.nativeElement as HTMLElement).querySelector('.big')?.textContent).toContain(
      '72 %',
    );
  });
});
