import { resolveManualKey, ManualKeyEvent } from './attendance-keyboard';

describe('resolveManualKey', () => {
  const statuses = [
    { id: 'present', letter: 'P' },
    { id: 'absent', letter: 'A' },
    { id: 'late', letter: 'T' },
  ];

  function press(key: string, modifiers: Partial<ManualKeyEvent> = {}, nextKey = 'ArrowDown') {
    const event: ManualKeyEvent = {
      key,
      ctrlKey: false,
      metaKey: false,
      altKey: false,
      ...modifiers,
    };
    return resolveManualKey(event, statuses, nextKey);
  }

  it('marks with the letter of an active status, whatever the case', () => {
    expect(press('p')).toEqual({ type: 'mark', statusId: 'present' });
    expect(press('A')).toEqual({ type: 'mark', statusId: 'absent' });
    expect(press('t')).toEqual({ type: 'mark', statusId: 'late' });
  });

  it('ignores letters that belong to no active status', () => {
    expect(press('x')).toEqual({ type: 'ignore' });
    expect(press('5')).toEqual({ type: 'ignore' });
    expect(press('Enter')).toEqual({ type: 'ignore' });
  });

  it('moves to the next student with ArrowDown by default', () => {
    expect(press('ArrowDown')).toEqual({ type: 'next' });
  });

  it('moves to the next student with the configured key and still with ArrowDown', () => {
    expect(press('Enter', {}, 'Enter')).toEqual({ type: 'next' });
    expect(press('ArrowDown', {}, 'Enter')).toEqual({ type: 'next' });
  });

  it('moves to the previous student with ArrowUp and Backspace, without clearing anything', () => {
    expect(press('ArrowUp')).toEqual({ type: 'previous' });
    expect(press('Backspace')).toEqual({ type: 'previous' });
  });

  it('clears the mark only with Delete', () => {
    expect(press('Delete')).toEqual({ type: 'clear' });
  });

  it('leaves combinations with Ctrl, Meta or Alt to the browser', () => {
    expect(press('p', { ctrlKey: true })).toEqual({ type: 'ignore' });
    expect(press('a', { metaKey: true })).toEqual({ type: 'ignore' });
    expect(press('ArrowDown', { altKey: true })).toEqual({ type: 'ignore' });
  });

  it('does not mark with the letter of a status that is not in the list', () => {
    const onlyPresent = [{ id: 'present', letter: 'P' }];
    const event: ManualKeyEvent = { key: 'a', ctrlKey: false, metaKey: false, altKey: false };

    expect(resolveManualKey(event, onlyPresent, 'ArrowDown')).toEqual({ type: 'ignore' });
  });
});
