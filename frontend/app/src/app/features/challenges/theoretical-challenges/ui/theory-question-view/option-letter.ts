/** Stable option reference, independent of label length and the selected order. */
export function optionLetter(index: number): string {
  if (index < 0) return '';
  let code = '';
  for (let value = index + 1; value > 0; value = Math.floor((value - 1) / 26)) {
    code = String.fromCharCode(65 + ((value - 1) % 26)) + code;
  }
  return code;
}
