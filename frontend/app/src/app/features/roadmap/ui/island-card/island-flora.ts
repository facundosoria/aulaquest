import type { Biome as WorldBiome } from '../../domain/world-gen/world-types';

/**
 * The ornament that grows over the corner of the card of an island, drawn for each biome: vines
 * and flowers in the meadow, icicles in the snow, glowing cracks in the lava... It is drawn for the
 * top left corner; the card turns it around for the bottom right one.
 *
 * TODO(ui-kit#340): literal colours, kept here until the kit takes a tone from its caller.
 */
const LEAF = 'M0 0C8-9 21-9 28 0C21 9 8 9 0 0Z';

const FLORA: Readonly<Record<WorldBiome, string>> = {
  meadow: `
    <path d='M4 104C30 98 58 76 76 42C86 24 98 12 124 6' fill='none' stroke='#2b5219' stroke-width='6' stroke-linecap='round'/>
    <path d='M4 104C30 98 58 76 76 42C86 24 98 12 124 6' fill='none' stroke='#4f8f2e' stroke-width='2.6' stroke-linecap='round'/>
    <path d='M30 92C26 74 14 66 6 66' fill='none' stroke='#3d7324' stroke-width='3' stroke-linecap='round'/>
    <g fill='#69b83c' stroke='#2b5219' stroke-width='1.4'>
      <path d='${LEAF}' transform='translate(44 84) rotate(-40)'/>
      <path d='${LEAF}' transform='translate(60 68) rotate(-62)'/>
      <path d='${LEAF}' transform='translate(76 44) rotate(-20)'/>
      <path d='${LEAF}' transform='translate(86 26) rotate(-52)'/>
      <path d='${LEAF}' transform='translate(104 12) rotate(-12)'/>
      <path d='${LEAF}' transform='translate(18 80) rotate(-100)'/>
      <path d='${LEAF}' transform='translate(8 66) rotate(-150)'/>
    </g>
    <g fill='#9bdc5a'><circle cx='50' cy='80' r='2'/><circle cx='80' cy='40' r='2'/><circle cx='108' cy='10' r='2'/></g>
    <g><circle cx='36' cy='94' r='6' fill='#ffd84a' stroke='#b8860b' stroke-width='1.2'/><circle cx='36' cy='94' r='2.4' fill='#e8731c'/>
    <circle cx='96' cy='22' r='5' fill='#ff8fb1' stroke='#b24a6c' stroke-width='1.2'/><circle cx='96' cy='22' r='2' fill='#ffe066'/></g>`,

  desert: `
    <path d='M0 110L0 74Q22 82 40 100L52 110Z' fill='#e0b765'/>
    <path d='M0 110L0 88Q18 92 30 104L36 110Z' fill='#c99a45'/>
    <g stroke='#2f6b2a' stroke-width='1.4' fill='#58a246'>
      <rect x='60' y='30' width='13' height='80' rx='6.5'/>
      <path d='M60 62h-10a6 6 0 0 1-6-6V42a5.5 5.5 0 0 1 11 0v8h5z'/>
      <path d='M73 52h10a6 6 0 0 0 6-6V34a5.5 5.5 0 0 0-11 0v8h-5z'/>
    </g>
    <path d='M64 40v60M66 50v50' stroke='#8cd07a' stroke-width='1.2' opacity='.7'/>
    <circle cx='66.5' cy='30' r='4.5' fill='#ff7aa8' stroke='#b0386b' stroke-width='1.2'/>
    <circle cx='118' cy='20' r='12' fill='#ffe27a' opacity='.9'/><circle cx='118' cy='20' r='7' fill='#fff3b0'/>`,

  snow: `
    <g fill='#e6f6ff' stroke='#7fb4dc' stroke-width='1.4' stroke-linejoin='round'>
      <path d='M0 0H132L128 12L122 4L116 34L110 6L100 20L94 4L86 46L78 8L68 24L60 4L50 38L42 6L34 22L26 4L16 30L8 6L0 14Z'/>
    </g>
    <g fill='#ffffff' opacity='.9'><path d='M0 0H132L128 6H0Z'/></g>
    <g stroke='#9ccaf0' stroke-width='2' stroke-linecap='round'><path d='M20 70v26M7 76l26 14M7 90l26-14'/></g>
    <g fill='#dff2ff' stroke='#7fb4dc' stroke-width='1.2'><circle cx='72' cy='84' r='3'/><circle cx='100' cy='64' r='2.4'/><circle cx='52' cy='62' r='2'/></g>
    <path d='M96 86l5 10 10 5-10 5-5 10-5-10-10-5 10-5z' fill='#ffffff' stroke='#9ccaf0' stroke-width='1.2'/>`,

  lava: `
    <path d='M0 0H120L108 14L96 8L84 26L70 12L58 34L44 18L32 42L18 28L8 60L0 52Z' fill='#2b1a17' stroke='#120a09' stroke-width='2'/>
    <g fill='none' stroke-linecap='round' stroke-linejoin='round'>
      <path d='M104 14L94 26L100 38L84 54M70 20L66 36L52 44L56 62' stroke='#ff7a1a' stroke-width='6' opacity='.35'/>
      <path d='M104 14L94 26L100 38L84 54M70 20L66 36L52 44L56 62' stroke='#ffb347' stroke-width='2.6'/>
      <path d='M30 26L24 44L10 56' stroke='#ff9a2a' stroke-width='2.4'/>
    </g>
    <g fill='#ffd27a'><circle cx='90' cy='70' r='2.6'/><circle cx='46' cy='80' r='2'/><circle cx='112' cy='54' r='2'/><circle cx='70' cy='96' r='1.6'/></g>
    <path d='M64 70c4 6 12 6 10 16-6-2-14-8-10-16z' fill='#ff7a1a'/><path d='M66 80c2 3 6 3 5 8-3-1-7-4-5-8z' fill='#ffd27a'/>`,

  space: `
    <g fill='#ffffff'>
      <path d='M24 20l3 9 9 3-9 3-3 9-3-9-9-3 9-3z'/>
      <path d='M104 62l2 6 6 2-6 2-2 6-2-6-6-2 6-2z'/>
      <circle cx='60' cy='12' r='2'/><circle cx='90' cy='30' r='1.6'/><circle cx='46' cy='56' r='1.6'/><circle cx='12' cy='70' r='2'/>
    </g>
    <circle cx='78' cy='76' r='22' fill='#7b6bff'/>
    <circle cx='72' cy='70' r='22' fill='#a79bff' opacity='.55'/>
    <ellipse cx='78' cy='76' rx='38' ry='9' fill='none' stroke='#ffd27a' stroke-width='4' transform='rotate(-18 78 76)'/>
    <path d='M58 68a22 22 0 0 1 40 6' fill='none' stroke='#ffffff' stroke-width='2' opacity='.5'/>`,

  japan: `
    <path d='M0 96C26 86 50 66 70 40C84 22 104 12 134 8' fill='none' stroke='#4a2a22' stroke-width='6' stroke-linecap='round'/>
    <path d='M44 74C50 60 58 52 70 50' fill='none' stroke='#4a2a22' stroke-width='3.4' stroke-linecap='round'/>
    <g stroke='#c2587a' stroke-width='1'>
      <g fill='#ffb7cf'><circle cx='34' cy='86' r='5'/><circle cx='40' cy='80' r='5'/><circle cx='30' cy='80' r='5'/><circle cx='38' cy='90' r='5'/></g>
      <g fill='#ffb7cf'><circle cx='72' cy='44' r='5.4'/><circle cx='79' cy='38' r='5.4'/><circle cx='66' cy='38' r='5.4'/><circle cx='74' cy='50' r='5.4'/><circle cx='64' cy='47' r='5.4'/></g>
      <g fill='#ff9fbf'><circle cx='108' cy='14' r='5'/><circle cx='114' cy='8' r='5'/><circle cx='102' cy='8' r='5'/><circle cx='112' cy='18' r='5'/></g>
    </g>
    <g fill='#ffe066'><circle cx='36' cy='84' r='2'/><circle cx='72' cy='44' r='2.2'/><circle cx='108' cy='12' r='2'/></g>
    <g fill='#ffc9dc'><path d='M20 100c4-3 8-1 7 3-4 3-9 1-7-3z'/><path d='M96 54c4-3 8-1 7 3-4 3-9 1-7-3z'/><path d='M120 40c4-3 8-1 7 3-4 3-9 1-7-3z'/></g>`,

  zombie: `
    <path d='M0 0H128C124 8 126 14 120 20C112 26 118 38 108 42C98 40 100 28 92 28C84 30 90 46 78 50C70 46 74 32 64 30C54 32 58 52 46 56C38 52 40 36 30 36C20 40 22 62 12 66C4 62 8 46 0 44Z' fill='#7fbf2a' stroke='#3f6b12' stroke-width='2'/>
    <path d='M0 0H128L124 10H0Z' fill='#a8e34a' opacity='.7'/>
    <g fill='#c8ef6a' opacity='.9'><circle cx='20' cy='20' r='3'/><circle cx='70' cy='14' r='2.4'/><circle cx='104' cy='24' r='2'/></g>
    <g stroke='#efe6c8' stroke-width='5' stroke-linecap='round'><path d='M18 84l30-18'/><path d='M14 76l8 14M42 62l8 14'/></g>
    <g fill='#efe6c8' stroke='#9a8f6a' stroke-width='1'><circle cx='14' cy='74' r='4'/><circle cx='24' cy='92' r='4'/><circle cx='44' cy='60' r='4'/><circle cx='54' cy='78' r='4'/></g>`,

  cemetery: `
    <g fill='none' stroke='#e9edf5' stroke-width='1.8' stroke-linecap='round' opacity='.95'>
      <path d='M0 0L110 90M0 0L88 100M0 0L120 62M0 0L58 108M0 0L130 30M0 0L28 110'/>
      <path d='M20 16Q34 30 18 44M38 30Q56 46 34 62M58 46Q82 64 52 84M80 62Q108 84 70 104M100 80Q124 100 90 110'/>
    </g>
    <path d='M0 100c14-4 22-14 28-26' fill='none' stroke='#2a2530' stroke-width='5' stroke-linecap='round'/>
    <path d='M16 90c4-10 10-14 18-16M24 82c8-3 12-2 16 2' fill='none' stroke='#2a2530' stroke-width='3' stroke-linecap='round'/>
    <ellipse cx='104' cy='26' rx='7' ry='6' fill='#1b1722'/><g stroke='#1b1722' stroke-width='1.6'><path d='M97 22l-8-6M97 26l-9 0M97 30l-8 6M111 22l8-6M111 26l9 0M111 30l8 6'/></g>`,

  cyberpunk: `
    <g fill='none' stroke-linecap='round' stroke-linejoin='round'>
      <path d='M0 30H44L62 12H132M0 62H70L86 46H120M24 108V84L40 68' stroke='#00e5ff' stroke-width='7' opacity='.28'/>
      <path d='M0 30H44L62 12H132M0 62H70L86 46H120M24 108V84L40 68' stroke='#00e5ff' stroke-width='2.4'/>
      <path d='M0 44H30L46 28H100M0 78H50' stroke='#ff3df0' stroke-width='2'/>
    </g>
    <g fill='#0d1130' stroke='#00e5ff' stroke-width='2'><circle cx='62' cy='12' r='4'/><circle cx='86' cy='46' r='4'/><circle cx='40' cy='68' r='4'/></g>
    <g fill='#ff3df0'><rect x='96' y='24' width='10' height='4'/><rect x='108' y='24' width='4' height='4'/><rect x='14' y='94' width='4' height='10'/></g>`,

  pirate: `
    <g fill='none' stroke-linecap='round'>
      <path d='M0 14C24 26 44 6 68 18C88 28 108 10 134 20' stroke='#7a5a2a' stroke-width='9'/>
      <path d='M0 14C24 26 44 6 68 18C88 28 108 10 134 20' stroke='#d6b06a' stroke-width='5'/>
      <path d='M4 16l8 8M24 20l8 8M46 12l8 8M70 18l8 8M92 18l8 8M114 14l8 8' stroke='#8c6a30' stroke-width='1.6'/>
    </g>
    <g fill='#d6b06a' stroke='#7a5a2a' stroke-width='1.6'><path d='M14 26c-8 8-8 22 0 28 6-6 6-20 0-28z'/><path d='M14 54c-2 8 2 14 8 18'/></g>
    <g fill='none' stroke='#2a3b4d' stroke-width='5' stroke-linecap='round'>
      <circle cx='96' cy='62' r='6'/><path d='M96 68V98M84 78h24M82 94c2 8 10 12 14 12s12-4 14-12'/>
    </g>`,
};

/**
 * The ornament of a biome as the value of a CSS `url()`.
 * @param biome the biome of the unit in the 3D world
 * @returns the CSS `url(...)` of an SVG image of 140 by 110
 */
export function floraUrl(biome: WorldBiome): string {
  const svg = `<svg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 140 110'>${FLORA[biome]}</svg>`;
  return `url("data:image/svg+xml;utf8,${encodeURIComponent(svg)}")`;
}
