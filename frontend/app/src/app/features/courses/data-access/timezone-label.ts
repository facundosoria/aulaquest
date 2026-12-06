/** UTC offset of a zone right now, as the browser names it (`GMT-3`), or '' when unknown. */
function currentOffset(timeZone: string): string {
  try {
    return (
      new Intl.DateTimeFormat('en', { timeZone, timeZoneName: 'shortOffset' })
        .formatToParts(new Date())
        .find(part => part.type === 'timeZoneName')?.value ?? ''
    );
  } catch {
    return '';
  }
}

/**
 * The zone as a person reads it: `America/Argentina/Buenos_Aires` becomes
 * "Buenos Aires, Argentina (GMT-3)". The offset is left out when the browser cannot tell it.
 * @param timeZone IANA zone id
 */
export function timezoneLabel(timeZone: string): string {
  const [place, ...rest] = timeZone.split('/').reverse();
  const where = [place, rest[0]]
    .filter(Boolean)
    .map(part => part.replace(/_/g, ' '))
    .join(', ');
  const offset = currentOffset(timeZone);
  return offset ? `${where} (${offset})` : where;
}
