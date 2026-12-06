import { matchCourseSection, toLinkableMaterials } from './courses-material';

describe('courses-material', () => {
  const sections = [
    { id: 'cs-1', title: 'Unidad 1' },
    { id: 'cs-2', title: 'Unidad 2' },
  ];

  it('pairs a unit with the Courses section of the same name', () => {
    expect(matchCourseSection('Unidad 2', sections)).toBe('cs-2');
  });

  it('ignores case and surrounding spaces when pairing', () => {
    expect(matchCourseSection('  unidad 1 ', sections)).toBe('cs-1');
  });

  it('does not pair a unit that has no section with its name', () => {
    expect(matchCourseSection('Unidad 3', sections)).toBeUndefined();
  });

  it('does not guess when two sections share the name', () => {
    const repeated = [...sections, { id: 'cs-3', title: 'Unidad 1' }];

    expect(matchCourseSection('Unidad 1', repeated)).toBeUndefined();
  });

  it('keeps files, links and external videos, which a node can be linked to', () => {
    const materials = toLinkableMaterials([
      { id: 'm-1', type: 'FILE', title: 'Guía' },
      { id: 'm-2', type: 'LINK', title: 'Sitio' },
      { id: 'm-3', type: 'VIDEO_EXTERNAL', title: 'Clase' },
      { id: 'm-4', type: 'UNKNOWN', title: 'Otro' },
    ]);

    expect(materials).toEqual([
      { contentId: 'm-1', title: 'Guía' },
      { contentId: 'm-2', title: 'Sitio' },
      { contentId: 'm-3', title: 'Clase' },
    ]);
  });
});
