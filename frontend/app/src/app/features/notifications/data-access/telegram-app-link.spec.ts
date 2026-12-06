import { describe, expect, it } from 'vitest';

import { telegramAppHref } from './telegram-app-link';

describe('telegramAppHref', () => {
  it('opens the institutional bot in the Telegram app', () => {
    expect(telegramAppHref('https://t.me/tpi_bot?start=code')).toBe(
      'tg://resolve?domain=tpi_bot&start=code',
    );
  });

  it('opens the bot for group binding in the Telegram app', () => {
    expect(telegramAppHref('https://t.me/tpi_bot?startgroup=groupcode')).toBe(
      'tg://resolve?domain=tpi_bot&startgroup=groupcode',
    );
    expect(
      telegramAppHref('https://t.me/tpi_bot?startgroup=groupcode&admin=invite_users+post_messages'),
    ).toBe('tg://resolve?domain=tpi_bot&startgroup=groupcode&admin=invite_users+post_messages');
  });

  it('does not open the Telegram homepage when the bot name is missing', () => {
    expect(telegramAppHref('https://t.me/bot?start=code')).toBeNull();
    expect(telegramAppHref('https://t.me/Bot?start=code')).toBeNull();
    expect(telegramAppHref('https://t.me/bot?startgroup=code')).toBeNull();
    expect(telegramAppHref(null)).toBeNull();
  });
});
