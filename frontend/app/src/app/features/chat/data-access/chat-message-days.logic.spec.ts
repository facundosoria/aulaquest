import { describe, expect, it } from 'vitest';

import { chatMessageDays, ChatMessageDaysFormat, indexOfDayOnTop } from './chat-message-days.logic';

interface Message {
  readonly id: string;
  readonly createdAt?: string;
}

describe('chatMessageDays', () => {
  const format: ChatMessageDaysFormat = {
    dayKey: value =>
      typeof value === 'string' && /^\d{4}-\d{2}-\d{2}/.test(value) ? value.slice(0, 10) : '',
    date: value => `date:${String(value)}`,
    todayAndYesterdayKeys: () => ({ today: '2026-11-06', yesterday: '2026-11-05' }),
  };

  it('opens a day per calendar day and names today and yesterday', () => {
    const days = chatMessageDays<Message>(
      [
        { id: 'a', createdAt: '2026-11-01T10:00:00Z' },
        { id: 'b', createdAt: '2026-11-01T11:00:00Z' },
        { id: 'c', createdAt: '2026-11-05T09:00:00Z' },
        { id: 'd', createdAt: '2026-11-06T09:00:00Z' },
      ],
      format,
    );

    expect(days.map(day => day.messages.map(message => message.id))).toEqual([
      ['a', 'b'],
      ['c'],
      ['d'],
    ]);
    expect(days.map(day => day.labelKey)).toEqual([null, 'chat.day.yesterday', 'chat.day.today']);
    expect(days[0]?.date).toBe('date:2026-11-01');
  });

  it('keeps a message without a readable date in the day it follows', () => {
    const days = chatMessageDays<Message>(
      [
        { id: 'a', createdAt: '2026-11-06T09:00:00Z' },
        { id: 'b' },
        { id: 'c', createdAt: 'not a date' },
      ],
      format,
    );

    expect(days).toHaveLength(1);
    expect(days[0]?.messages.map(message => message.id)).toEqual(['a', 'b', 'c']);
  });

  it('shows no day for messages that have none to follow', () => {
    const days = chatMessageDays<Message>([{ id: 'a' }], format);

    expect(days).toHaveLength(1);
    expect(days[0]?.day).toBe('');
    expect(days[0]?.date).toBe('');
    expect(days[0]?.labelKey).toBeNull();
  });

  it('keeps the order of the feed and a unique key when a day comes back', () => {
    const days = chatMessageDays<Message>(
      [
        { id: 'a', createdAt: '2026-11-06T09:00:00Z' },
        { id: 'b', createdAt: '2026-11-05T09:00:00Z' },
        { id: 'c', createdAt: '2026-11-06T10:00:00Z' },
      ],
      format,
    );

    expect(days.map(day => day.day)).toEqual(['2026-11-06', '2026-11-05', '2026-11-06']);
    expect(new Set(days.map(day => day.key)).size).toBe(3);
  });

  it('has no days without messages', () => {
    expect(chatMessageDays<Message>([], format)).toEqual([]);
  });
});

describe('indexOfDayOnTop', () => {
  it('picks the last day that already reached the top of the feed', () => {
    expect(indexOfDayOnTop([-300, -20, 150], 0)).toBe(1);
  });

  it('counts a day that starts exactly at the top', () => {
    expect(indexOfDayOnTop([-300, 0, 150], 0)).toBe(1);
  });

  it('stays on the first day while none reached the top', () => {
    expect(indexOfDayOnTop([12, 300], 0)).toBe(0);
  });
});
