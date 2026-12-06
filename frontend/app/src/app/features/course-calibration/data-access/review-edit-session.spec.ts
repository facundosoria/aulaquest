import { EditSession } from './review-edit-session';

describe('EditSession', () => {
  it('starts clean and becomes dirty with an edit', () => {
    const session = new EditSession({ text: 'a' });
    expect(session.status()).toBe('clean');
    expect(session.dirty()).toBe(false);

    session.edit({ text: 'ab' }, 'write', 'text');

    expect(session.status()).toBe('dirty');
    expect(session.dirty()).toBe(true);
    expect(session.pending()).toBe(true);
  });

  it('returns to clean when the edit goes back to what is saved', () => {
    const session = new EditSession({ text: 'a' });
    session.edit({ text: 'ab' }, 'write', 'text');
    session.edit({ text: 'a' }, 'write', 'text');

    expect(session.status()).toBe('clean');
  });

  it('undoes one step per field, not one per key, and goes back to the start', () => {
    const session = new EditSession({ text: 'a', other: '' });
    session.edit({ text: 'ab', other: '' }, 'write', 'text');
    session.edit({ text: 'abc', other: '' }, 'write', 'text');
    session.edit({ text: 'abc', other: 'x' }, 'write', 'other');

    session.undo();
    expect(session.draft()).toEqual({ text: 'abc', other: '' });
    session.undo();
    expect(session.draft()).toEqual({ text: 'a', other: '' });
    expect(session.canUndo()).toBe(false);
    expect(session.status()).toBe('clean');
  });

  it('discards the edits and the server errors', () => {
    const session = new EditSession({ text: 'a' });
    session.edit({ text: 'zz' }, 'write', 'text');
    session.failed({ '/x': { key: 'k' } });

    session.discard();

    expect(session.draft()).toEqual({ text: 'a' });
    expect(session.status()).toBe('clean');
    expect(session.serverErrors()).toEqual({});
    expect(session.canUndo()).toBe(false);
  });

  it('keeps a newer edit made during a save when the older snapshot succeeds', () => {
    const session = new EditSession({ text: 'a' });
    session.edit({ text: 'b' }, 'write', 'text');

    session.saving();
    expect(session.status()).toBe('saving');
    expect(session.pending()).toBe(true);
    session.edit({ text: 'c' }, 'write', 'text');
    expect(session.draft()).toEqual({ text: 'c' });
    session.succeeded({ text: 'b' });
    expect(session.saved()).toEqual({ text: 'b' });
    expect(session.draft()).toEqual({ text: 'c' });
    expect(session.status()).toBe('dirty');
    expect(session.pending()).toBe(true);
  });

  it('keeps what was typed when the save fails, with the errors by field', () => {
    const session = new EditSession({ text: 'a' });
    session.edit({ text: 'b' }, 'write', 'text');
    session.saving();

    session.failed({ '/text': { key: 'calibrationFlow.edit.error.required' } });

    expect(session.status()).toBe('error');
    expect(session.draft()).toEqual({ text: 'b' });
    expect(session.serverErrors()['/text']?.key).toContain('required');
    session.edit({ text: 'bc' }, 'write', 'text');
    expect(session.serverErrors()).toEqual({});
  });

  it('a reload never eats the edits in progress, and takes the new version when clean', () => {
    const session = new EditSession({ text: 'a' });
    session.sync({ text: 'new' });
    expect(session.draft()).toEqual({ text: 'new' });

    session.edit({ text: 'mine' }, 'write', 'text');
    session.sync({ text: 'newer' });
    expect(session.draft()).toEqual({ text: 'mine' });
    expect(session.status()).toBe('dirty');
  });
});
