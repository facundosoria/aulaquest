/**
 * Turns a `t.me` start or startgroup link into the Telegram app protocol.
 * `https://t.me/bot?start=…` is the public homepage, so a missing bot name does not open.
 */
export function telegramAppHref(deepLink: string | null | undefined): string | null {
  if (!deepLink) return null;
  let url: URL;
  try {
    url = new URL(deepLink);
  } catch {
    return null;
  }
  const domain = url.pathname.split('/').find(part => part.length > 0) ?? '';
  const start = url.searchParams.get('start');
  const startgroup = url.searchParams.get('startgroup');
  if ((!start && !startgroup) || domain.length === 0 || domain.toLowerCase() === 'bot') {
    return null;
  }
  if (startgroup) {
    const admin = url.searchParams.get('admin');
    const adminParam = admin ? `&admin=${encodeURIComponent(admin).replace(/%20/g, '+')}` : '';
    return `tg://resolve?domain=${encodeURIComponent(domain)}&startgroup=${encodeURIComponent(startgroup)}${adminParam}`;
  }
  return `tg://resolve?domain=${encodeURIComponent(domain)}&start=${encodeURIComponent(start!)}`;
}
