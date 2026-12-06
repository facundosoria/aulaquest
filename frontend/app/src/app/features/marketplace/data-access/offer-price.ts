/** Maximum coin price for a new offer or a changed price. Stored legacy prices are retained. */
export const MAX_OFFER_COIN_PRICE = 999999;

/** Validate the original text before conversion; leading zeros count towards the six positions. */
export function isOfferPriceText(value: string): boolean {
  return /^[0-9]{1,6}$/.test(value) && Number(value) >= 1;
}

/** Whether an existing price can be preserved without submitting it again. */
export function isLegacyOfferPrice(value: number | undefined): boolean {
  return value !== undefined && Number.isSafeInteger(value) && value > MAX_OFFER_COIN_PRICE;
}
