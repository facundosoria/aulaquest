import type { RegionalFormatService } from '../../../core/format/regional-format.service';

/** The part of the regional format that decides which day a message belongs to. */
export type ChatMessageDaysFormat = Pick<
  RegionalFormatService,
  'dayKey' | 'date' | 'todayAndYesterdayKeys'
>;

/** Messages of a feed sent on the same calendar day, one after the other. */
export interface ChatMessageDay<T> {
  /** Stable and unique in the feed, to track the group while messages arrive. */
  readonly key: string;
  /** Calendar day as `yyyy-MM-dd`; empty when no message of the group carries a date. */
  readonly day: string;
  /** Translation key of "today" or "yesterday"; `null` for any other day. */
  readonly labelKey: 'chat.day.today' | 'chat.day.yesterday' | null;
  /** The day in the regional format; empty when the group has no day. */
  readonly date: string;
  readonly messages: readonly T[];
}

/**
 * Splits a feed by the day each message was sent, in the system zone and keeping its order. A
 * message without a readable date stays with the one before it, so it never opens a day of its own.
 */
export function chatMessageDays<T extends { readonly createdAt?: string | null | undefined }>(
  messages: readonly T[],
  format: ChatMessageDaysFormat,
): readonly ChatMessageDay<T>[] {
  const { today, yesterday } = format.todayAndYesterdayKeys();
  const days: { day: string; key: string; messages: T[] }[] = [];
  const seen = new Map<string, number>();

  for (const message of messages) {
    const current = days.at(-1);
    const read = message.createdAt ? format.dayKey(message.createdAt) : '';
    const day = read !== '' ? read : (current?.day ?? '');
    if (current?.day === day) {
      current.messages.push(message);
      continue;
    }
    const times = seen.get(day) ?? 0;
    seen.set(day, times + 1);
    days.push({ day, key: times === 0 ? day : `${day}#${times}`, messages: [message] });
  }

  return days.map(({ day, key, messages: dayMessages }) => ({
    key,
    day,
    labelKey: labelKeyOf(day, today, yesterday),
    date: day ? format.date(day) : '',
    messages: dayMessages,
  }));
}

/**
 * Finds the day being read: the last one whose start already reached the top of the feed. The first
 * day counts until then, because the padding of the feed keeps it just below the top.
 */
export function indexOfDayOnTop(dayTops: readonly number[], feedTop: number): number {
  return dayTops.reduce((onTop, top, index) => (top <= feedTop ? index : onTop), 0);
}

function labelKeyOf(
  day: string,
  today: string,
  yesterday: string,
): ChatMessageDay<never>['labelKey'] {
  if (day === today) return 'chat.day.today';
  return day === yesterday ? 'chat.day.yesterday' : null;
}
