import { coursePlaceOf } from './student-course-place';

describe('coursePlaceOf', () => {
  it('reads the course and the section of a market tab', () => {
    expect(coursePlaceOf('/courses/c1/market/auctions?x=1')).toEqual({
      kind: 'market',
      courseId: 'c1',
      section: 'auctions',
    });
  });

  it('maps the offer detail to the store and drops unknown sections', () => {
    expect(coursePlaceOf('/courses/c1/market/offers/o9')).toEqual({
      kind: 'market',
      courseId: 'c1',
      section: 'catalog',
    });
    expect(coursePlaceOf('/courses/c1/market')).toEqual({
      kind: 'market',
      courseId: 'c1',
      section: '',
    });
  });

  it('reads the course of the wallet and the backpack from the query', () => {
    expect(coursePlaceOf('/accounting/inventory?course=c2&row=a')).toEqual({
      kind: 'accounting',
      courseId: 'c2',
    });
    expect(coursePlaceOf('/accounting')).toEqual({ kind: 'accounting', courseId: null });
  });

  it('is null elsewhere', () => {
    expect(coursePlaceOf('/courses/c1/progress')).toBeNull();
    expect(coursePlaceOf('/dashboard')).toBeNull();
  });
});
