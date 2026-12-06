/** Return whether a string contains no unpaired UTF-16 surrogate. */
export function isWellFormedString(value) {
  for (let index = 0; index < value.length; index += 1) {
    const codeUnit = value.charCodeAt(index);
    if (codeUnit >= 0xd800 && codeUnit <= 0xdbff) {
      const next = value.charCodeAt(index + 1);
      if (next >= 0xdc00 && next <= 0xdfff) {
        index += 1;
        continue;
      }
      return false;
    }
    if (codeUnit >= 0xdc00 && codeUnit <= 0xdfff) return false;
  }
  return true;
}

/** Replace every unpaired UTF-16 surrogate with U+FFFD. */
export function toWellFormedString(value) {
  let result = '';
  for (let index = 0; index < value.length; index += 1) {
    const codeUnit = value.charCodeAt(index);
    if (codeUnit >= 0xd800 && codeUnit <= 0xdbff) {
      const next = value.charCodeAt(index + 1);
      if (next >= 0xdc00 && next <= 0xdfff) {
        result += value[index] + value[index + 1];
        index += 1;
      } else {
        result += '\ufffd';
      }
    } else if (codeUnit >= 0xdc00 && codeUnit <= 0xdfff) {
      result += '\ufffd';
    } else {
      result += value[index];
    }
  }
  return result;
}

export const STRING_WELL_FORMED_POLYFILL = `
(() => {
  const isWellFormed = function () {
    if (this === null || this === undefined) throw new TypeError('String.prototype method called on null or undefined');
    const value = String(this);
    for (let index = 0; index < value.length; index += 1) {
      const codeUnit = value.charCodeAt(index);
      if (codeUnit >= 0xd800 && codeUnit <= 0xdbff) {
        const next = value.charCodeAt(index + 1);
        if (next >= 0xdc00 && next <= 0xdfff) { index += 1; continue; }
        return false;
      }
      if (codeUnit >= 0xdc00 && codeUnit <= 0xdfff) return false;
    }
    return true;
  };
  const toWellFormed = function () {
    if (this === null || this === undefined) throw new TypeError('String.prototype method called on null or undefined');
    const value = String(this);
    let result = '';
    for (let index = 0; index < value.length; index += 1) {
      const codeUnit = value.charCodeAt(index);
      if (codeUnit >= 0xd800 && codeUnit <= 0xdbff) {
        const next = value.charCodeAt(index + 1);
        if (next >= 0xdc00 && next <= 0xdfff) { result += value[index] + value[index + 1]; index += 1; }
        else result += '\\ufffd';
      } else if (codeUnit >= 0xdc00 && codeUnit <= 0xdfff) result += '\\ufffd';
      else result += value[index];
    }
    return result;
  };
  if (typeof String.prototype.isWellFormed !== 'function') Object.defineProperty(String.prototype, 'isWellFormed', { value: isWellFormed, configurable: true, writable: true });
  if (typeof String.prototype.toWellFormed !== 'function') Object.defineProperty(String.prototype, 'toWellFormed', { value: toWellFormed, configurable: true, writable: true });
})();
`;
