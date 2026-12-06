import { describe, expect, it } from 'vitest';
import {
  DEFAULT_PROFESSOR_HOME_LAYOUT,
  DEFAULT_STUDENT_HOME_LAYOUT,
  PROFESSOR_WIDGET_PICKER_OPTIONS,
  STUDENT_WIDGET_PICKER_OPTIONS,
  defaultHomeLayoutFor,
} from './home-layouts';

describe('Aula Quest home layouts', () => {
  it('allows 2x2 only on calendar across both student and professor defaults and picker options', () => {
    const allDefaults = [...DEFAULT_STUDENT_HOME_LAYOUT, ...DEFAULT_PROFESSOR_HOME_LAYOUT];
    for (const item of allDefaults) {
      if (item.id === 'calendar') {
        expect(item.allowedLayouts).toContain('2x2');
      } else {
        expect(item.allowedLayouts).not.toContain('2x2');
      }
    }

    const allOptions = [...STUDENT_WIDGET_PICKER_OPTIONS, ...PROFESSOR_WIDGET_PICKER_OPTIONS];
    for (const opt of allOptions) {
      if (opt.id === 'calendar') {
        expect(opt.sizes).toContain('2x2');
      } else {
        expect(opt.sizes).not.toContain('2x2');
      }
    }
  });

  it('returns fresh copies of default layouts for student and professor', () => {
    const student = defaultHomeLayoutFor('student');
    const professor = defaultHomeLayoutFor('professor');

    expect(student.map(i => i.id)).toEqual([
      'challenges',
      'calendar',
      'surveys',
      'backpack',
      'grades',
      'attendance',
    ]);
    expect(professor.map(i => i.id)).toEqual([
      'today-class',
      'calendar',
      'to-grade',
      'at-risk',
      'to-resolve',
    ]);
    expect(student[0]).not.toBe(DEFAULT_STUDENT_HOME_LAYOUT[0]);
  });
});
