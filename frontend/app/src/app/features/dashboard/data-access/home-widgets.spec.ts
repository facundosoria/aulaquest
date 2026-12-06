import {
  GenericDashboardLayoutItem,
  GenericHomeLayoutItem,
  GenericWidgetLayout,
  analyzeBentoGrid,
} from '@2026-p4-fe/ui';

import { defaultHomeLayout, homeWidgetsOf, parseWidgetLayout, snapLayout } from './home-widgets';

const widget = (id: string): GenericHomeLayoutItem =>
  homeWidgetsOf('student').find(item => item.id === id)!;
const footprint = (item: GenericDashboardLayoutItem): GenericWidgetLayout =>
  `${item.w}x${item.h}` as GenericWidgetLayout;
const holesOf = (layout: readonly GenericDashboardLayoutItem[]): number =>
  analyzeBentoGrid(layout.map(item => ({ layout: footprint(item) }))).holes;

describe('home widgets', () => {
  it('starts the student with the widgets that have data, packed with no holes', () => {
    const layout = defaultHomeLayout('student');

    expect(layout.map(item => item.id).sort()).toEqual(
      ['attendance', 'backpack', 'calendar', 'grades', 'surveys'].sort(),
    );
    expect(holesOf(layout)).toBe(0);
    const { minW, maxW, minH, maxH } = layout.find(item => item.id === 'attendance')!;
    expect({ minW, maxW, minH, maxH }).toEqual({ minW: 1, maxW: 4, minH: 1, maxH: 1 });
  });

  it('starts the professor without at-risk (still in the picker), packed with no holes', () => {
    const layout = defaultHomeLayout('professor');

    expect(layout.map(item => item.id).sort()).toEqual(
      ['calendar', 'to-grade', 'to-resolve', 'today-class'].sort(),
    );
    expect(homeWidgetsOf('professor').map(widget => widget.id)).toContain('at-risk');
    expect(holesOf(layout)).toBe(0);
  });

  it('keeps the student and professor boards apart: a widget of one role is dropped in the other', () => {
    const saved = JSON.stringify([{ id: 'grades', x: 0, y: 0, w: 2, h: 1 }]);

    expect(parseWidgetLayout(saved, 'professor')).toEqual([]);
  });

  it('gives the default layout when nothing is saved, the JSON is broken or not a list', () => {
    const fallback = defaultHomeLayout('student');

    expect(parseWidgetLayout(null, 'student')).toEqual(fallback);
    expect(parseWidgetLayout('{not json', 'student')).toEqual(fallback);
    expect(parseWidgetLayout('{"id":"grades"}', 'student')).toEqual(fallback);
  });

  it('keeps an empty board empty', () => {
    expect(parseWidgetLayout('[]', 'student')).toEqual([]);
  });

  it('keeps saved positions and drops unknown ids, repeats and footprints not allowed', () => {
    const saved = [
      { id: 'grades', x: 2, y: 0, w: 2, h: 1 },
      { id: 'grades', x: 0, y: 1, w: 1, h: 1 },
      { id: 'challenges', x: 0, y: 0, w: 2, h: 1 },
      { id: 'surveys', x: 0, y: 0, w: 2, h: 1 },
      { id: 'backpack', x: -1, y: 0, w: 1, h: 1 },
      { id: 'attendance', x: 0, y: 1, w: 4, h: 1 },
      'garbage',
    ];

    const layout = parseWidgetLayout(JSON.stringify(saved), 'student');

    expect(layout.map(({ id, x, y, w, h }) => ({ id, x, y, w, h }))).toEqual([
      { id: 'grades', x: 2, y: 0, w: 2, h: 1 },
      { id: 'attendance', x: 0, y: 1, w: 4, h: 1 },
    ]);
  });

  it('migrates the 0.21 layout to the bento instead of dropping it', () => {
    const saved = [
      { id: 'surveys', size: 'medium' },
      { id: 'attendance', size: 'large' },
      { id: 'grades', size: 'mini' },
      { id: 'backpack', size: 'huge' },
    ];

    const layout = parseWidgetLayout(JSON.stringify(saved), 'student');

    const sizeOf = (id: string): GenericWidgetLayout =>
      footprint(layout.find(entry => entry.id === id)!);
    expect(layout.length).toBe(3);
    // Surveys only allows 1x1, so its old "medium" falls back to the widget's default.
    expect(sizeOf('surveys')).toBe('1x1');
    expect(sizeOf('attendance')).toBe('4x1');
    expect(sizeOf('grades')).toBe('1x1');
  });

  it('snaps a free resize to the closest footprint the widget allows', () => {
    expect(snapLayout(widget('attendance'), 3, 1)).toBe('2x1');
    expect(snapLayout(widget('attendance'), 4, 1)).toBe('4x1');
    expect(snapLayout(widget('grades'), 2, 2)).toBe('2x1');
    expect(snapLayout(widget('surveys'), 2, 1)).toBe('1x1');
  });
});
