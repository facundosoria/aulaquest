import { describe, expect, it } from 'vitest';
import { parseAiBudgetHeaders } from './ai-budget';

const headers = (entries: Record<string, string>) => new Headers(entries);

describe('parseAiBudgetHeaders', () => {
  it('reads a full budget', () => {
    expect(
      parseAiBudgetHeaders(
        headers({
          'X-AI-Budget-Turns-Used': '2',
          'X-AI-Budget-Turns-Max': '5',
          'X-AI-Budget-Steps-Used': '120',
        }),
      ),
    ).toEqual({ turnsUsed: 2, turnsMax: 5, stepsUsed: 120 });
  });

  it('reads an omitted Turns-Max header as unlimited turns', () => {
    expect(
      parseAiBudgetHeaders(
        headers({
          'X-AI-Budget-Turns-Used': '1',
          'X-AI-Budget-Steps-Used': '9',
        }),
      ),
    ).toEqual({ turnsUsed: 1, turnsMax: null, stepsUsed: 9 });
  });

  it('ignores a Steps-Max header: the steps have no maximum', () => {
    expect(
      parseAiBudgetHeaders(
        headers({
          'X-AI-Budget-Turns-Used': '1',
          'X-AI-Budget-Steps-Used': '9',
          'X-AI-Budget-Steps-Max': '-3',
        }),
      ),
    ).toEqual({ turnsUsed: 1, turnsMax: null, stepsUsed: 9 });
  });

  it('is a no-op without any budget header', () => {
    expect(parseAiBudgetHeaders(headers({ 'Content-Type': 'application/json' }))).toBeUndefined();
  });

  it('ignores the budget when a Used header is missing or any header is malformed', () => {
    expect(parseAiBudgetHeaders(headers({ 'X-AI-Budget-Turns-Used': '1' }))).toBeUndefined();
    expect(
      parseAiBudgetHeaders(
        headers({ 'X-AI-Budget-Turns-Used': 'x', 'X-AI-Budget-Steps-Used': '1' }),
      ),
    ).toBeUndefined();
    expect(
      parseAiBudgetHeaders(
        headers({
          'X-AI-Budget-Turns-Used': '1',
          'X-AI-Budget-Steps-Used': '1',
          'X-AI-Budget-Turns-Max': '0',
        }),
      ),
    ).toBeUndefined();
  });
});
