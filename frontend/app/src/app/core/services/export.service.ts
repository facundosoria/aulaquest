import { DOCUMENT, isPlatformBrowser } from '@angular/common';
import { Injectable, PLATFORM_ID, inject } from '@angular/core';

import { neutralizeCsvFormula } from '../utils/csv-formula';

export interface CsvColumn<T> {
  key: keyof T;
  header: string;
}

/**
 * Client-side export of data to JSON and CSV files (Slice 07). No backend
 * endpoint is involved: the file is built in the browser and downloaded.
 */
@Injectable({
  providedIn: 'root',
})
export class ExportService {
  private readonly document = inject(DOCUMENT);
  private readonly platformId = inject(PLATFORM_ID);

  /**
   * Exports any data structure to a .json file and starts the download.
   *
   * @param data data to export
   * @param filename file name, without extension
   */
  exportToJson(data: unknown, filename: string): void {
    const jsonString = JSON.stringify(data, null, 2);
    const blob = new Blob([jsonString], { type: 'application/json;charset=utf-8;' });
    this.triggerDownload(blob, `${filename}.json`);
  }

  /**
   * Converts a list of objects to CSV and starts the download.
   *
   * @param data objects to export
   * @param filename file name, without extension
   * @param columns optional mapping of keys to readable headers
   */
  exportToCsv<T extends Record<string, unknown>>(
    data: T[],
    filename: string,
    columns?: CsvColumn<T>[],
  ): void {
    const csvContent = this.convertToCsv(data, columns);
    const blob = new Blob([csvContent], { type: 'text/csv;charset=utf-8;' });
    this.triggerDownload(blob, `${filename}.csv`);
  }

  /**
   * Saves a file the backend already built, e.g. an asynchronous export (HU09).
   *
   * @param blob file content
   * @param fullFilename file name, with extension
   */
  saveBlob(blob: Blob, fullFilename: string): void {
    this.triggerDownload(blob, fullFilename);
  }

  /**
   * Converts a list of objects to a CSV string, escaping commas, line breaks
   * and quotes.
   *
   * @param delimiter field separator; `;` for a spreadsheet whose locale writes decimals with a comma
   */
  convertToCsv<T extends Record<string, unknown>>(
    data: T[],
    columns?: CsvColumn<T>[],
    delimiter = ',',
  ): string {
    if (!data || data.length === 0) {
      if (columns && columns.length > 0) {
        return columns.map(c => this.escapeCsvValue(c.header)).join(delimiter);
      }
      return '';
    }

    const resolvedColumns: CsvColumn<T>[] =
      columns && columns.length > 0
        ? columns
        : (Object.keys(data[0]) as (keyof T)[]).map(key => ({
            key,
            header: String(key),
          }));

    const headerRow = resolvedColumns.map(col => this.escapeCsvValue(col.header)).join(delimiter);

    const rows = data.map(item =>
      resolvedColumns
        .map(col => {
          const val = item[col.key];
          return this.escapeCsvValue(val);
        })
        .join(delimiter),
    );

    return [headerRow, ...rows].join('\r\n');
  }

  /**
   * Escapes a value so it is valid CSV (RFC 4180).
   */
  private escapeCsvValue(value: unknown): string {
    if (value === null || value === undefined) {
      return '""';
    }

    let stringVal: string;
    if (typeof value === 'string') {
      stringVal = value;
    } else if (
      typeof value === 'number' ||
      typeof value === 'boolean' ||
      typeof value === 'bigint'
    ) {
      stringVal = value.toString();
    } else if (typeof value === 'object') {
      stringVal = JSON.stringify(value);
    } else {
      stringVal = JSON.stringify(value) ?? '';
    }

    // A text a spreadsheet would run as a formula opens as plain text (CSV injection).
    // Numbers keep their sign.
    if (typeof value === 'string') {
      stringVal = neutralizeCsvFormula(stringVal);
    }

    // Double the quotes to escape them.
    const escaped = stringVal.replace(/"/g, '""');
    return `"${escaped}"`;
  }

  /**
   * Downloads the blob through a temporary anchor. Does nothing outside the
   * browser (SSR or prerendering), where there is no DOM nor object URLs.
   */
  private triggerDownload(blob: Blob, fullFilename: string): void {
    if (!isPlatformBrowser(this.platformId)) {
      return;
    }
    const url = URL.createObjectURL(blob);
    const anchor = this.document.createElement('a');
    anchor.href = url;
    anchor.download = fullFilename;
    anchor.style.display = 'none';

    this.document.body.appendChild(anchor);
    anchor.click();

    setTimeout(() => {
      this.document.body.removeChild(anchor);
      URL.revokeObjectURL(url);
    }, 100);
  }
}
