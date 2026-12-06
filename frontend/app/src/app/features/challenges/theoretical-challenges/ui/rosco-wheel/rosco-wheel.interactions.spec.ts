import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';

import { beforeEach, describe, expect, it, vi } from 'vitest';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { DEFAULT_ROSCO_LETTERS } from '../../data-access/rosco.models';
import { RoscoWheelComponent } from './rosco-wheel.component';

describe('RoscoWheelComponent rendered wheel', () => {
  let fixture: ComponentFixture<RoscoWheelComponent>;
  let component: RoscoWheelComponent;

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideSpanishI18n()] });
    fixture = TestBed.createComponent(RoscoWheelComponent);
    fixture.componentRef.setInput('letters', DEFAULT_ROSCO_LETTERS);
    fixture.detectChanges();
    component = fixture.componentInstance;
  });

  it('renders every letter as a selectable node', () => {
    expect(
      (fixture.nativeElement as HTMLElement).querySelectorAll('.rosco-letter-node'),
    ).toHaveLength(27);
    expect(component.nodes()).toHaveLength(27);
    expect(component.currentLetter()?.letter).toBe('A');
  });

  it('emits the index of a node clicked in the rendered wheel', () => {
    const selected = vi.fn();
    component.letterSelected.subscribe(selected);
    fixture.debugElement.queryAll(By.css('.rosco-letter-node'))[2].triggerEventHandler('click');
    expect(selected).toHaveBeenCalledExactlyOnceWith(2);
  });

  it('updates the current letter and label when the active index changes', () => {
    fixture.componentRef.setInput('letters', [
      { ...DEFAULT_ROSCO_LETTERS[0], mode: 'STARTS_WITH' },
      { ...DEFAULT_ROSCO_LETTERS[1], mode: 'CONTAINS' },
    ]);
    expect(component.modeLabel()).toBe('EMPIEZA CON');
    fixture.componentRef.setInput('currentIndex', 1);
    fixture.detectChanges();
    expect(component.currentLetter()?.letter).toBe('B');
    expect(component.modeLabel()).toBe('CONTIENE');
    expect(component.nodes()[1].isCurrent).toBe(true);
    expect(component.nodes()[0].isCurrent).toBe(false);
  });

  it('handles an empty wheel without an active letter', () => {
    fixture.componentRef.setInput('letters', []);
    fixture.detectChanges();
    expect(component.currentLetter()).toBeNull();
    expect(component.modeLabel()).toBe('');
    expect(component.nodes()).toEqual([]);
    expect(
      (fixture.nativeElement as HTMLElement).querySelectorAll('.rosco-letter-node'),
    ).toHaveLength(0);
  });

  it('handles a stale active index after the letter list shrinks', () => {
    fixture.componentRef.setInput('currentIndex', 26);
    fixture.componentRef.setInput('letters', DEFAULT_ROSCO_LETTERS.slice(0, 2));
    fixture.detectChanges();
    expect(component.currentLetter()).toBeNull();
    expect(component.modeLabel()).toBe('');
    expect(component.nodes().every(node => !node.isCurrent)).toBe(true);
  });

  it('reacts to saved answers after the first render', () => {
    fixture.componentRef.setInput('answers', {
      A: { letter: 'A', given: 'Array', status: 'ANSWERED' },
    });
    fixture.detectChanges();
    expect(component.nodes()[0].status).toBe('ANSWERED');
    expect(component.nodes()[0].ariaLabel).toContain('En foco');
    fixture.componentRef.setInput('currentIndex', 1);
    fixture.detectChanges();
    expect(component.nodes()[0].ariaLabel).toContain('Respondida');
    expect(component.nodes()[1].status).toBe('PENDING');
  });

  it('removes the active highlight when the attempt finishes', () => {
    fixture.componentRef.setInput('finished', true);
    fixture.detectChanges();
    expect(component.nodes().every(node => !node.isCurrent)).toBe(true);
    expect((fixture.nativeElement as HTMLElement).querySelector('.is-current')).toBeNull();
  });

  it('shows teacher availability instead of student response labels', () => {
    fixture.componentRef.setInput('isTeacher', true);
    fixture.componentRef.setInput('letters', [{ ...DEFAULT_ROSCO_LETTERS[0], enabled: false }]);
    fixture.detectChanges();
    expect(component.nodes()[0].ariaLabel).toContain('Excluida');
    expect(component.nodes()[0].ariaLabel).not.toContain('Pendiente');
  });
});
