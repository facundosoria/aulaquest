import { FunctionMode, ModeList, modeListOf } from './function-modes.models';

const TUTOR: FunctionMode = {
  function: 'tutor',
  mode: 'ORGANIZATION',
  updatedAt: null,
  updatedBy: null,
};

describe('modeListOf', () => {
  it('returns an empty list for null or undefined', () => {
    expect(modeListOf(null)).toEqual([]);
    expect(modeListOf(undefined)).toEqual([]);
  });

  it('returns the bare array as is', () => {
    expect(modeListOf([TUTOR])).toEqual([TUTOR]);
  });

  it('unwraps the { items } envelope', () => {
    expect(modeListOf({ items: [TUTOR] })).toEqual([TUTOR]);
  });

  it('unwraps the { functions } envelope llm-service answers', () => {
    expect(modeListOf({ functions: [TUTOR] })).toEqual([TUTOR]);
  });

  it('returns an empty list for an envelope without a list', () => {
    expect(modeListOf({} as unknown as ModeList)).toEqual([]);
  });
});
