import { CourseContent } from './course-content.models';
import {
  countReadyResources,
  countReadyResourcesBySection,
  resourceCountOf,
} from './section-resource-counts';

function content(
  id: string,
  status: CourseContent['status'] = 'READY',
  courseSectionId = 'section-1',
): CourseContent {
  return {
    id,
    courseCohortId: 'cohort-1',
    courseSectionId,
    type: 'FILE',
    title: id,
    externalUrl: null,
    fileName: `${id}.pdf`,
    contentType: 'application/pdf',
    size: 100,
    status,
    createdDatetime: '2026-10-10T12:00:00Z',
  };
}

describe('countReadyResources', () => {
  it('counts every published resource of the section', () => {
    expect(countReadyResources([content('a'), content('b'), content('c')])).toBe(3);
  });

  it('leaves out the files still uploading', () => {
    expect(countReadyResources([content('a', 'PENDING'), content('b')])).toBe(1);
  });

  it('counts nothing without contents', () => {
    expect(countReadyResources([])).toBe(0);
  });
});

describe('countReadyResourcesBySection', () => {
  it('counts the published resources of each section', () => {
    const counts = countReadyResourcesBySection({
      'section-1': [content('a'), content('b', 'PENDING')],
      'section-2': [content('c', 'READY', 'section-2'), content('d', 'READY', 'section-2')],
      'section-3': [],
    });

    expect(counts.get('section-1')).toBe(1);
    expect(counts.get('section-2')).toBe(2);
    expect(counts.get('section-3')).toBe(0);
  });
});

describe('resourceCountOf', () => {
  const counts = new Map([['section-1', 4]]);

  it('gives the count of a section', () => {
    expect(resourceCountOf(counts, 'section-1')).toBe(4);
  });

  it('gives zero for a section that was not read', () => {
    expect(resourceCountOf(counts, 'section-9')).toBe(0);
  });

  it('knows no count while the counts are unknown', () => {
    expect(resourceCountOf(null, 'section-1')).toBeNull();
  });
});
