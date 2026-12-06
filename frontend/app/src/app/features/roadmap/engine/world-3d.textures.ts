import * as THREE from 'three';

/**
 * Canvas-drawn textures of the 3D world (fog, particles, decals). They have no scene state:
 * the world service asks for them and owns the returned textures.
 */
export class WorldTextures {
  private dustTex: THREE.Texture | null = null;

  /** Quiet blue vault and pale, dusty horizon; equirectangular so camera rotation is seamless. */
  desertSky(): THREE.Texture {
    const texture = this.canvasTexture(512, 256, ctx => {
      const sky = ctx.createLinearGradient(0, 0, 0, 256);
      sky.addColorStop(0, '#638da8');
      sky.addColorStop(0.32, '#91b4c5');
      sky.addColorStop(0.49, '#d9d9ca');
      sky.addColorStop(0.56, '#ded6bc');
      sky.addColorStop(1, '#b6a585');
      ctx.fillStyle = sky;
      ctx.fillRect(0, 0, 512, 256);
    });
    texture.mapping = THREE.EquirectangularReflectionMapping;
    return texture;
  }

  /** Tileable fine sand, wind ripples and sparse gravel, with deterministic sampling. */
  desertSand(): THREE.Texture {
    return this.canvasTexture(
      512,
      512,
      ctx => {
        let seed = 3819;
        const random = (): number => {
          seed = (Math.imul(seed, 1664525) + 1013904223) >>> 0;
          return seed / 4294967296;
        };
        ctx.fillStyle = '#e2cfaa';
        ctx.fillRect(0, 0, 512, 512);
        for (let i = 0; i < 16000; i++) {
          ctx.fillStyle = i % 3 ? 'rgba(107, 85, 57, 0.11)' : 'rgba(255, 248, 224, 0.32)';
          const size = 0.5 + random() * 1.5;
          ctx.fillRect(random() * 512, random() * 512, size, size);
        }
        ctx.lineWidth = 1;
        for (let row = -1; row < 25; row++) {
          ctx.beginPath();
          for (let x = 0; x <= 512; x += 4) {
            const y = row * 23 + Math.sin((x / 512) * Math.PI * 4) * 3;
            if (x === 0) ctx.moveTo(x, y);
            else ctx.lineTo(x, y);
          }
          ctx.strokeStyle = 'rgba(143, 115, 74, 0.12)';
          ctx.stroke();
        }
        for (let i = 0; i < 240; i++) {
          ctx.fillStyle = i % 2 ? 'rgba(108, 93, 70, 0.28)' : 'rgba(245, 231, 195, 0.6)';
          ctx.fillRect(random() * 510, random() * 510, 1 + random() * 2, 1 + random() * 2);
        }
      },
      [1, 1],
    );
  }

  /** Small canvas-drawn texture (the zombie backdrop is procedural: no extra image assets). */
  canvasTexture(
    w: number,
    h: number,
    draw: (ctx: CanvasRenderingContext2D) => void,
    repeat?: [number, number],
  ): THREE.CanvasTexture {
    const canvas = document.createElement('canvas');
    canvas.width = w;
    canvas.height = h;
    const ctx = canvas.getContext('2d');
    if (ctx) draw(ctx);
    const tex = new THREE.CanvasTexture(canvas);
    tex.colorSpace = THREE.SRGBColorSpace;
    if (repeat) {
      tex.wrapS = tex.wrapT = THREE.RepeatWrapping;
      tex.repeat.set(repeat[0], repeat[1]);
    }
    return tex;
  }

  confettiTexture(color: string): THREE.Texture {
    const c = document.createElement('canvas');
    c.width = 32;
    c.height = 32;
    const ctx = c.getContext('2d')!;
    ctx.fillStyle = color;
    ctx.fillRect(9, 3, 14, 26);
    return new THREE.CanvasTexture(c);
  }

  fogTexture(): THREE.Texture {
    const c = document.createElement('canvas');
    c.width = 256;
    c.height = 256;
    const ctx = c.getContext('2d')!;

    // Multiple lobes that create a fluffy, organic shape (real mist/cloud look)
    const lobes = [
      { x: 128, y: 128, r: 85, a: 0.45 },
      { x: 95, y: 110, r: 65, a: 0.35 },
      { x: 160, y: 115, r: 68, a: 0.38 },
      { x: 115, y: 150, r: 64, a: 0.34 },
      { x: 148, y: 144, r: 62, a: 0.32 },
      { x: 88, y: 140, r: 52, a: 0.28 },
      { x: 168, y: 135, r: 54, a: 0.28 },
      { x: 130, y: 92, r: 58, a: 0.3 },
    ];

    for (const l of lobes) {
      const g = ctx.createRadialGradient(l.x, l.y, 0, l.x, l.y, l.r);
      g.addColorStop(0, `rgba(240, 244, 250, ${l.a})`);
      g.addColorStop(0.4, `rgba(230, 238, 246, ${l.a * 0.7})`);
      g.addColorStop(0.75, `rgba(215, 226, 238, ${l.a * 0.22})`);
      g.addColorStop(1, 'rgba(215, 226, 238, 0)');
      ctx.fillStyle = g;
      ctx.beginPath();
      ctx.arc(l.x, l.y, l.r, 0, Math.PI * 2);
      ctx.fill();
    }

    return new THREE.CanvasTexture(c);
  }

  emojiTexture(e: string): THREE.Texture {
    const c = document.createElement('canvas');
    c.width = 128;
    c.height = 128;
    const ctx = c.getContext('2d')!;
    ctx.font = '96px serif';
    ctx.textAlign = 'center';
    ctx.textBaseline = 'middle';
    ctx.fillText(e, 64, 70);
    return new THREE.CanvasTexture(c);
  }

  snowTexture(): THREE.Texture {
    const c = document.createElement('canvas');
    c.width = 64;
    c.height = 64;
    const ctx = c.getContext('2d')!;
    const g = ctx.createRadialGradient(32, 32, 0, 32, 32, 30);
    g.addColorStop(0, 'rgba(255, 255, 255, 1)');
    g.addColorStop(0.5, 'rgba(255, 255, 255, 0.85)');
    g.addColorStop(1, 'rgba(255, 255, 255, 0)');
    ctx.fillStyle = g;
    ctx.beginPath();
    ctx.arc(32, 32, 30, 0, Math.PI * 2);
    ctx.fill();
    return new THREE.CanvasTexture(c);
  }

  petalTexture(): THREE.Texture {
    const c = document.createElement('canvas');
    c.width = 64;
    c.height = 64;
    const ctx = c.getContext('2d')!;
    ctx.translate(32, 32);
    ctx.rotate(-0.5);
    const g = ctx.createLinearGradient(0, -26, 0, 26);
    g.addColorStop(0, 'rgba(255, 226, 238, 1)');
    g.addColorStop(1, 'rgba(244, 143, 177, 1)');
    ctx.fillStyle = g;
    ctx.beginPath();
    ctx.ellipse(0, 0, 12, 22, 0, 0, Math.PI * 2);
    ctx.fill();
    return new THREE.CanvasTexture(c);
  }

  dustTexture(): THREE.Texture {
    if (this.dustTex) return this.dustTex;
    const c = document.createElement('canvas');
    c.width = c.height = 32;
    const ctx = c.getContext('2d');
    if (ctx) {
      const grad = ctx.createRadialGradient(16, 16, 0, 16, 16, 16);
      grad.addColorStop(0, 'rgba(255,255,255,1)');
      grad.addColorStop(1, 'rgba(255,255,255,0)');
      ctx.fillStyle = grad;
      ctx.fillRect(0, 0, 32, 32);
    }
    this.dustTex = new THREE.CanvasTexture(c);
    return this.dustTex;
  }

  sparkTexture(): THREE.Texture {
    const c = document.createElement('canvas');
    c.width = 64;
    c.height = 64;
    const ctx = c.getContext('2d')!;
    const g = ctx.createRadialGradient(32, 32, 0, 32, 32, 30);
    g.addColorStop(0, 'rgba(255, 255, 220, 1)');
    g.addColorStop(0.35, 'rgba(255, 170, 30, 0.9)');
    g.addColorStop(0.7, 'rgba(255, 60, 10, 0.4)');
    g.addColorStop(1, 'rgba(255, 40, 0, 0)');
    ctx.fillStyle = g;
    ctx.beginPath();
    ctx.arc(32, 32, 30, 0, Math.PI * 2);
    ctx.fill();
    return new THREE.CanvasTexture(c);
  }

  rippleTexture(): THREE.Texture {
    const c = document.createElement('canvas');
    c.width = 128;
    c.height = 128;
    const ctx = c.getContext('2d')!;
    ctx.strokeStyle = 'rgba(255, 255, 255, 0.9)';
    ctx.lineWidth = 6;
    ctx.beginPath();
    ctx.arc(64, 64, 48, 0, Math.PI * 2);
    ctx.stroke();

    ctx.strokeStyle = 'rgba(200, 235, 255, 0.5)';
    ctx.lineWidth = 4;
    ctx.beginPath();
    ctx.arc(64, 64, 28, 0, Math.PI * 2);
    ctx.stroke();
    return new THREE.CanvasTexture(c);
  }

  pirateFoamTexture(): THREE.Texture {
    const c = document.createElement('canvas');
    c.width = 128;
    c.height = 128;
    const ctx = c.getContext('2d')!;
    ctx.strokeStyle = 'rgba(255, 255, 255, 0.85)';
    ctx.lineWidth = 7;
    ctx.beginPath();
    ctx.arc(64, 64, 50, 0, Math.PI * 2);
    ctx.stroke();
    ctx.strokeStyle = 'rgba(255, 255, 255, 0.45)';
    ctx.lineWidth = 4;
    ctx.beginPath();
    ctx.arc(64, 64, 32, 0, Math.PI * 2);
    ctx.stroke();
    return new THREE.CanvasTexture(c);
  }

  pirateFootprintTexture(): THREE.Texture {
    const c = document.createElement('canvas');
    c.width = 64;
    c.height = 64;
    const ctx = c.getContext('2d')!;
    const g = ctx.createRadialGradient(32, 32, 4, 32, 32, 30);
    g.addColorStop(0, 'rgba(101, 67, 33, 0.9)');
    g.addColorStop(0.7, 'rgba(101, 67, 33, 0.55)');
    g.addColorStop(1, 'rgba(101, 67, 33, 0)');
    ctx.fillStyle = g;
    ctx.beginPath();
    ctx.ellipse(32, 32, 28, 18, 0, 0, Math.PI * 2);
    ctx.fill();
    return new THREE.CanvasTexture(c);
  }

  dispose(): void {
    this.dustTex?.dispose();
    this.dustTex = null;
  }
}
