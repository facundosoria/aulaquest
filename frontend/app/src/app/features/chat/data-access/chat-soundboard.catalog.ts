export interface ChatSoundboardSound {
  readonly id: string;
  readonly label: string;
  readonly path: string;
}

/**
 * Soundboard sounds available from the chat panel (`assets/sounds/PanelChat`).
 * The `id` is stable and can be sent over realtime events.
 */
export const CHAT_SOUNDBOARD_SOUNDS: readonly ChatSoundboardSound[] = [
  { id: 'aplausos', label: 'APLAUSOS', path: '/assets/sounds/PanelChat/APLAUSOS.mp3' },
  { id: 'ba-dum-tss', label: 'BA DUM TSS', path: '/assets/sounds/PanelChat/BA DUM TSS.mp3' },
  { id: 'boca', label: 'BOCA', path: '/assets/sounds/PanelChat/BOCA.mp3' },
  { id: 'boee', label: 'BOEE', path: '/assets/sounds/PanelChat/BOEE.mp3' },
  { id: 'bueenas', label: 'BUEEENAS', path: '/assets/sounds/PanelChat/BUEEENAS.mp3' },
  { id: 'enrique', label: 'ENRIQUE', path: '/assets/sounds/PanelChat/ENRIQUE.mp3' },
  { id: 'fahh', label: 'FAHH', path: '/assets/sounds/PanelChat/FAHH.mp3' },
  {
    id: 'falta-envido-truco',
    label: 'FALTA ENVIDO TRUCO',
    path: '/assets/sounds/PanelChat/FALTA ENVIDO TRUCO.mp3',
  },
  { id: 'formidable', label: 'FORMIDABLE', path: '/assets/sounds/PanelChat/FORMIDABLE.mp3' },
  { id: 'grillos', label: 'GRILLOS', path: '/assets/sounds/PanelChat/GRILLOS.mp3' },
  { id: 'levantense', label: 'LEVANTENSE', path: '/assets/sounds/PanelChat/LEVANTENSE.mp3' },
  {
    id: 'manteca-mantecosa',
    label: 'MANTECA MANTECOSA',
    path: '/assets/sounds/PanelChat/MANTECA MANTECOSA.mp3',
  },
  { id: 'martinnn', label: 'MARTINNN', path: '/assets/sounds/PanelChat/MARTINNN.mp3' },
  { id: 'meme', label: 'MEME', path: '/assets/sounds/PanelChat/MEME.mp3' },
  { id: 'no-creooo', label: 'NO CREOOO', path: '/assets/sounds/PanelChat/NO CREOOO.mp3' },
  {
    id: 'no-digas-mamadas',
    label: 'NO DIGAS MAMADAS',
    path: '/assets/sounds/PanelChat/NO DIGAS MAMADAS.mp3',
  },
  { id: 'quack', label: 'QUACK', path: '/assets/sounds/PanelChat/QUACK.mp3' },
  { id: 'que-es-eso', label: 'QUE ES ESO', path: '/assets/sounds/PanelChat/QUE ES ESO.mp3' },
  { id: 'raaar', label: 'RAAAR', path: '/assets/sounds/PanelChat/RAAAR.mp3' },
  { id: 'suuu', label: 'SUUU', path: '/assets/sounds/PanelChat/SUUU.mp3' },
  { id: 'cuevas', label: 'CUEVAS', path: '/assets/sounds/PanelChat/CUEVAS.mp3' },
];

const BY_ID = new Map(CHAT_SOUNDBOARD_SOUNDS.map(sound => [sound.id, sound]));

export function chatSoundboardSoundById(soundId: string): ChatSoundboardSound | null {
  return BY_ID.get(soundId) ?? null;
}
