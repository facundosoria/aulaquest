# GenericPalettePicker

Institutional color and palette picker with curated preset swatches, 2D saturation/brightness spectrum slider, hue slider, and two-way hex color signal binding.

## Features

- **Curated Presets**: Quick selection of predefined course/institution theme colors (`role="radiogroup"` / `role="radio"`).
- **2D HSV Spectrum Slider**: Accessible 2D slider (`role="slider"`) navigable with Arrow keys (`Left`/`Right` for saturation, `Up`/`Down` for brightness, `Home`/`End`, `PageUp`/`PageDown`).
- **Hue Slider**: Continuous 0-360° hue selector with accessible value text announcement.
- **Hex Input & Preview**: Monospace hex input with real-time validation and preview chip.
- **Two-way Signal Model**: `[(value)]` bidirectional model signal.
- **Clearable & Disabled**: Optional clear button and full disabling.
- **Theme Support**: Standard and Arcade modes.

## Usage

```html
<generic-palette-picker
  [(value)]="courseColor"
  [presets]="cohortPresets"
  ariaLabel="Selector de color del curso"
  [clearable]="true"
/>
```

```typescript
import { Component, signal } from '@angular/core';
import { GenericPalettePicker, GenericColorPreset } from '@2026-p4-fe/ui';

@Component({
  imports: [GenericPalettePicker],
  template: `
    <generic-palette-picker
      [(value)]="themeColor"
      [presets]="presets"
      ariaLabel="Color de cohorte"
    />
  `,
})
export class CohortSettingsComponent {
  readonly themeColor = signal('#6366f1');

  readonly presets: GenericColorPreset[] = [
    { id: 'indigo', hex: '#6366f1', label: 'Índigo institucional' },
    { id: 'emerald', hex: '#10b981', label: 'Esmeralda' },
    { id: 'amber', hex: '#f59e0b', label: 'Ámbar' },
    { id: 'rose', hex: '#f43f5e', label: 'Rosa' },
  ];
}
```

## API

### Inputs and Models

| Property      | Type                                     | Default | Description                                                                    |
| ------------- | ---------------------------------------- | ------- | ------------------------------------------------------------------------------ |
| `value`       | `model.required<string>()`               | —       | Two-way bound hex color value (`#rrggbb`).                                     |
| `presets`     | `input<readonly GenericColorPreset[]>()` | `[]`    | Curated institutional color presets.                                           |
| `labels`      | `Partial<GenericPalettePickerLabels>`    | español | Textos (`presets`, `spectrum`, `hue`, `hex`, `clear`) para traducir o cambiar. |
| `allowCustom` | `input<boolean>()`                       | `true`  | Enables 2D spectrum canvas and hue slider.                                     |
| `disabled`    | `input<boolean>()`                       | `false` | Disables user interaction.                                                     |
| `ariaLabel`   | `input.required<string>()`               | —       | Accessible label for the control group.                                        |
| `clearable`   | `input<boolean>()`                       | `false` | Displays a clear button to reset color.                                        |

### Color Conversion Utilities

Exported pure functions:

- `hexToRgb(hex: string): { r: number, g: number, b: number } | null`
- `rgbToHex(r: number, g: number, b: number): string`
- `rgbToHsv(r: number, g: number, b: number): { h: number, s: number, v: number }`
- `hsvToRgb(h: number, s: number, v: number): { r: number, g: number, b: number }`
- `hsvToHex(h: number, s: number, v: number): string`
