/**
 * The same address pointing at an element of the page (`#section-…`), replacing any fragment it
 * already had. The creation pages carry it in their `returnUrl` so the course opens again where
 * the teacher was working.
 * @param url the address, with or without a query
 * @param fragment the id of the element, without the `#`
 * @returns the address with the fragment
 */
export function withFragment(url: string, fragment: string): string {
  return `${url.split('#')[0]}#${fragment}`;
}
