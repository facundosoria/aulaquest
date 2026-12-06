import { ChangeDetectionStrategy, Component, signal } from '@angular/core';
import {
  GenericChat,
  GenericCodeBlock,
  GenericMarkupFence,
  GenericMarkupView,
  GenericMathBlock,
  GenericQrCode,
  GenericText,
} from '@2026-p4-fe/ui/public-api';

/** Showcase page: Contenido técnico. */
import { KitUses } from '../kit-uses';

import { EventLine } from '../event-line';

@Component({
  selector: 'tpi-showcase-technical',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    EventLine,
    KitUses,
    GenericChat,
    GenericCodeBlock,
    GenericMarkupFence,
    GenericMarkupView,
    GenericMathBlock,
    GenericQrCode,
    GenericText,
  ],
  templateUrl: './technical.page.html',
})
export class TechnicalPage {
  readonly technicalEvent = signal('');
  /** What the QR section draws: the link an authenticator app reads. */
  readonly qrValue =
    'otpauth://totp/UTN%20FRC%20TUP:ana%40frc.utn.edu.ar?secret=JBSWY3DPEHPK3PXP&issuer=UTN%20FRC%20TUP&algorithm=SHA1&digits=6&period=30';
  readonly code = "export class AppComponent {\n  readonly title = signal('TPI 2026');\n}";
  /** A forum answer in Markdown, with attacks the view neutralizes. */
  readonly markdownSample = [
    '# Recursión',
    '',
    'Una función **recursiva** se llama a sí misma hasta llegar a un _caso base_.',
    '',
    '```java',
    'int factorial(int n) {',
    '  return n <= 1 ? 1 : n * factorial(n - 1);',
    '}',
    '```',
    '',
    '- [x] Definir el caso base',
    '- [ ] Probar con `n = 0`',
    '',
    '| n | factorial(n) |',
    '|---|---:|',
    '| 3 | 6 |',
    '| 5 | 120 |',
    '',
    '> Sin caso base, la pila se desborda.',
    '',
    'Más en [el tutorial de Java](https://docs.oracle.com/javase/tutorial/) o en [este link](javascript:alert(1)).',
    '',
    '![Diagrama de la pila](https://imagenes.example/pila.png) <script>alert(1)</script>',
  ].join('\n');
  /** A fence a template draws in place of `generic-code-block`. */
  readonly fenceSample = ['```diagrama', 'A --> B --> C', '```'].join('\n');
  /** A challenge statement saved as HTML, with attacks the view removes. */
  readonly htmlSample =
    '<h1>Consigna</h1><p>Implementá <strong>búsqueda binaria</strong>.</p>' +
    '<p style="position:fixed;inset:0" onclick="alert(1)">Este párrafo pierde el estilo y el onclick.</p>' +
    '<pre><code class="language-python">def buscar(xs, x):\n    ...</code></pre>' +
    '<img src="https://imagenes.example/arbol.png" alt="Árbol de búsqueda"><script>alert(1)</script>';
}
