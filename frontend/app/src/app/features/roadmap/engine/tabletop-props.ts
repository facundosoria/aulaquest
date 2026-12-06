import * as THREE from 'three';

export class TabletopBuilder {
  private static woodTextureCache: THREE.CanvasTexture | null = null;
  private static sheetTextureCache: THREE.CanvasTexture | null = null;

  static getWoodTexture(): THREE.CanvasTexture {
    if (this.woodTextureCache) return this.woodTextureCache;

    const canvas = document.createElement('canvas');
    canvas.width = 1024;
    canvas.height = 1024;
    const ctx = canvas.getContext('2d')!;

    // Dark oak wood base background
    ctx.fillStyle = '#3a2315';
    ctx.fillRect(0, 0, 1024, 1024);

    // Horizontal planks
    const plankHeight = 128;
    for (let y = 0; y < 1024; y += plankHeight) {
      // Subtle color variation between planks
      const shade = (Math.random() - 0.5) * 15;
      const r = Math.min(255, Math.max(0, 58 + shade));
      const g = Math.min(255, Math.max(0, 35 + shade * 0.7));
      const b = Math.min(255, Math.max(0, 21 + shade * 0.5));
      ctx.fillStyle = `rgb(${r},${g},${b})`;
      ctx.fillRect(0, y, 1024, plankHeight);

      // Wood grain lines
      ctx.strokeStyle = 'rgba(25, 14, 7, 0.25)';
      ctx.lineWidth = 2;
      for (let i = 0; i < 18; i++) {
        const vy = y + Math.random() * plankHeight;
        ctx.beginPath();
        ctx.moveTo(0, vy);
        ctx.bezierCurveTo(
          300,
          vy + (Math.random() - 0.5) * 8,
          700,
          vy + (Math.random() - 0.5) * 8,
          1024,
          vy + (Math.random() - 0.5) * 6,
        );
        ctx.stroke();
      }

      // Dark groove between planks
      ctx.fillStyle = '#180e07';
      ctx.fillRect(0, y + plankHeight - 3, 1024, 3);
      // Lit bevel on the top edge of the plank
      ctx.fillStyle = 'rgba(255, 235, 205, 0.08)';
      ctx.fillRect(0, y, 1024, 2);
    }

    const tex = new THREE.CanvasTexture(canvas);
    tex.wrapS = THREE.RepeatWrapping;
    tex.wrapT = THREE.RepeatWrapping;
    tex.repeat.set(4, 4);
    this.woodTextureCache = tex;
    return tex;
  }

  static getCharacterSheetTexture(): THREE.CanvasTexture {
    if (this.sheetTextureCache) return this.sheetTextureCache;

    const canvas = document.createElement('canvas');
    canvas.width = 512;
    canvas.height = 700;
    const ctx = canvas.getContext('2d')!;

    // Aged parchment
    ctx.fillStyle = '#f5ebd7';
    ctx.fillRect(0, 0, 512, 700);

    // Parchment border
    ctx.strokeStyle = '#c4ab82';
    ctx.lineWidth = 4;
    ctx.strokeRect(16, 16, 480, 668);
    ctx.strokeStyle = '#8c6d48';
    ctx.lineWidth = 1.5;
    ctx.strokeRect(22, 22, 468, 656);

    // RPG character sheet header
    ctx.fillStyle = '#3e2c1c';
    ctx.font = 'bold 26px serif';
    ctx.fillText('HOJA DE PERSONAJE', 40, 60);

    // Attribute boxes (FUE, DES, CON, INT, SAB, CAR)
    const stats = ['FUE 16', 'DES 14', 'CON 15', 'INT 18', 'SAB 12', 'CAR 10'];
    ctx.font = 'bold 15px sans-serif';
    stats.forEach((s, idx) => {
      const sy = 100 + idx * 45;
      ctx.fillStyle = '#eae0cb';
      ctx.fillRect(40, sy, 85, 36);
      ctx.strokeRect(40, sy, 85, 36);
      ctx.fillStyle = '#2d1e12';
      ctx.fillText(s, 48, sy + 24);
    });

    // Central diagram / map
    ctx.fillStyle = '#ebdcc2';
    ctx.fillRect(145, 100, 325, 240);
    ctx.strokeStyle = '#a88c65';
    ctx.strokeRect(145, 100, 325, 240);
    ctx.fillStyle = '#5c432d';
    ctx.font = 'italic 16px serif';
    ctx.fillText('Diario de misiones y notas del mundo', 160, 130);

    // Simulated text lines
    ctx.strokeStyle = '#b8a280';
    ctx.lineWidth = 1;
    for (let ly = 160; ly <= 310; ly += 24) {
      ctx.beginPath();
      ctx.moveTo(160, ly);
      ctx.lineTo(450, ly);
      ctx.stroke();
    }

    // Dragon / shield sketch
    ctx.fillStyle = '#6b4f35';
    ctx.beginPath();
    ctx.arc(307, 480, 70, 0, Math.PI * 2);
    ctx.strokeStyle = '#8c6d48';
    ctx.lineWidth = 3;
    ctx.stroke();
    ctx.font = 'bold 36px serif';
    ctx.textAlign = 'center';
    ctx.fillText('⚔️ 🛡️', 307, 492);
    ctx.textAlign = 'start';

    const tex = new THREE.CanvasTexture(canvas);
    this.sheetTextureCache = tex;
    return tex;
  }

  static createTable(width: number, depth: number, yPos = -1.02): THREE.Mesh {
    const geo = new THREE.BoxGeometry(width, 1.0, depth);
    const mat = new THREE.MeshStandardMaterial({
      map: this.getWoodTexture(),
      roughness: 0.75,
      metalness: 0.05,
    });
    const mesh = new THREE.Mesh(geo, mat);
    mesh.position.set(0, yPos - 0.5, 0);
    mesh.receiveShadow = true;
    return mesh;
  }

  static createDice(type: 'd20' | 'd12' | 'd8' | 'd6', size: number, colorHex: number): THREE.Mesh {
    let geo: THREE.BufferGeometry;
    if (type === 'd20') {
      geo = new THREE.IcosahedronGeometry(size, 0);
    } else if (type === 'd12') {
      geo = new THREE.DodecahedronGeometry(size, 0);
    } else if (type === 'd8') {
      geo = new THREE.OctahedronGeometry(size, 0);
    } else {
      geo = new THREE.BoxGeometry(size * 1.5, size * 1.5, size * 1.5);
    }

    const mat = new THREE.MeshStandardMaterial({
      color: colorHex,
      roughness: 0.22,
      metalness: 0.15,
      flatShading: true,
    });

    const mesh = new THREE.Mesh(geo, mat);
    mesh.castShadow = true;
    mesh.receiveShadow = true;
    return mesh;
  }

  static createCharacterSheet(w = 4.2, h = 5.8): THREE.Mesh {
    const geo = new THREE.PlaneGeometry(w, h);
    const mat = new THREE.MeshStandardMaterial({
      map: this.getCharacterSheetTexture(),
      roughness: 0.9,
      metalness: 0.0,
      side: THREE.DoubleSide,
    });
    const mesh = new THREE.Mesh(geo, mat);
    mesh.rotation.x = -Math.PI / 2;
    mesh.receiveShadow = true;
    return mesh;
  }

  static createTokenStack(count: number, radius = 0.55, isGold = false): THREE.Group {
    const group = new THREE.Group();
    const height = 0.08;
    const geo = new THREE.CylinderGeometry(radius, radius, height, 16);
    const mat = new THREE.MeshStandardMaterial({
      color: isGold ? 0xd4af37 : 0x7c5030,
      roughness: isGold ? 0.35 : 0.8,
      metalness: isGold ? 0.75 : 0.05,
    });

    for (let i = 0; i < count; i++) {
      const coin = new THREE.Mesh(geo, mat);
      coin.position.y = i * (height + 0.01) + height / 2;
      coin.rotation.y = Math.random() * Math.PI;
      coin.position.x = (Math.random() - 0.5) * 0.06;
      coin.position.z = (Math.random() - 0.5) * 0.06;
      coin.castShadow = true;
      coin.receiveShadow = true;
      group.add(coin);
    }
    return group;
  }

  static createCoffeeMug(): THREE.Group {
    const group = new THREE.Group();

    // Cup body
    const bodyGeo = new THREE.CylinderGeometry(0.7, 0.62, 1.4, 18);
    const mugMat = new THREE.MeshStandardMaterial({
      color: 0xf5f0ea,
      roughness: 0.3,
      metalness: 0.1,
    });
    const body = new THREE.Mesh(bodyGeo, mugMat);
    body.position.y = 0.7;
    body.castShadow = true;
    body.receiveShadow = true;
    group.add(body);

    // Inner coffee
    const coffeeGeo = new THREE.CylinderGeometry(0.66, 0.66, 0.1, 16);
    const coffeeMat = new THREE.MeshStandardMaterial({
      color: 0x3d2011,
      roughness: 0.1,
    });
    const coffee = new THREE.Mesh(coffeeGeo, coffeeMat);
    coffee.position.y = 1.32;
    group.add(coffee);

    // Cup handle
    const handleGeo = new THREE.TorusGeometry(0.4, 0.1, 8, 16, Math.PI);
    const handle = new THREE.Mesh(handleGeo, mugMat);
    handle.rotation.z = Math.PI / 2;
    handle.position.set(0.7, 0.7, 0);
    handle.castShadow = true;
    group.add(handle);

    return group;
  }

  static createCompassRose(radius = 3.4): THREE.Group {
    const group = new THREE.Group();

    const brassMat = new THREE.MeshStandardMaterial({
      color: 0xd4af37,
      roughness: 0.3,
      metalness: 0.85,
    });
    const darkBrassMat = new THREE.MeshStandardMaterial({
      color: 0x85581a,
      roughness: 0.4,
      metalness: 0.75,
    });
    const redNorthMat = new THREE.MeshStandardMaterial({
      color: 0xb91c1c,
      roughness: 0.35,
      metalness: 0.3,
    });

    // Outer decorative ring
    const ringGeo = new THREE.TorusGeometry(radius, 0.12, 12, 36);
    const ring = new THREE.Mesh(ringGeo, brassMat);
    ring.rotation.x = Math.PI / 2;
    ring.castShadow = true;
    ring.receiveShadow = true;
    group.add(ring);

    // Inner bevel ring
    const innerRingGeo = new THREE.TorusGeometry(radius * 0.7, 0.06, 8, 32);
    const innerRing = new THREE.Mesh(innerRingGeo, darkBrassMat);
    innerRing.rotation.x = Math.PI / 2;
    group.add(innerRing);

    // Base plate
    const basePlateGeo = new THREE.CylinderGeometry(radius * 0.96, radius * 0.96, 0.05, 36);
    const plateMat = new THREE.MeshStandardMaterial({
      color: 0x1a120b,
      roughness: 0.7,
      metalness: 0.2,
    });
    const plate = new THREE.Mesh(basePlateGeo, plateMat);
    plate.position.y = -0.02;
    plate.receiveShadow = true;
    group.add(plate);

    // 4 Cardinal Star Points (North, South, East, West)
    const cardinalLen = radius * 0.88;
    const cardinalWidth = 0.5;
    const cardinalHeight = 0.12;

    const createPointMesh = (isNorth: boolean): THREE.Mesh => {
      const geo = new THREE.ConeGeometry(cardinalWidth, cardinalLen, 4);
      geo.rotateY(Math.PI / 4);
      const mat = isNorth ? redNorthMat : brassMat;
      const mesh = new THREE.Mesh(geo, mat);
      mesh.rotation.x = Math.PI / 2;
      mesh.position.z = -cardinalLen / 2;
      mesh.scale.set(1, 1, cardinalHeight / cardinalWidth);
      mesh.castShadow = true;
      return mesh;
    };

    // North
    const northP = createPointMesh(true);
    group.add(northP);

    // South
    const southP = createPointMesh(false);
    southP.rotation.z = Math.PI;
    southP.position.z = cardinalLen / 2;
    group.add(southP);

    // East
    const eastP = createPointMesh(false);
    eastP.rotation.z = -Math.PI / 2;
    eastP.position.set(cardinalLen / 2, 0, 0);
    group.add(eastP);

    // West
    const westP = createPointMesh(false);
    westP.rotation.z = Math.PI / 2;
    westP.position.set(-cardinalLen / 2, 0, 0);
    group.add(westP);

    // Center brass dome hub
    const hubGeo = new THREE.SphereGeometry(0.38, 16, 12);
    const hub = new THREE.Mesh(hubGeo, brassMat);
    hub.position.y = 0.08;
    hub.scale.set(1, 0.45, 1);
    hub.castShadow = true;
    group.add(hub);

    return group;
  }

  static createCandleWithLight(flameColor = 0xffa540): {
    group: THREE.Group;
    light: THREE.PointLight;
    flame: THREE.Mesh;
  } {
    const group = new THREE.Group();

    // Brass candlestick base & dish
    const brassMat = new THREE.MeshStandardMaterial({
      color: 0xcda434,
      roughness: 0.32,
      metalness: 0.8,
    });
    const dishGeo = new THREE.CylinderGeometry(0.85, 1.05, 0.18, 18);
    const dish = new THREE.Mesh(dishGeo, brassMat);
    dish.position.y = 0.09;
    dish.castShadow = true;
    dish.receiveShadow = true;
    group.add(dish);

    const stemGeo = new THREE.CylinderGeometry(0.24, 0.32, 0.65, 16);
    const stem = new THREE.Mesh(stemGeo, brassMat);
    stem.position.y = 0.45;
    stem.castShadow = true;
    group.add(stem);

    // Wax Candle body
    const waxMat = new THREE.MeshStandardMaterial({
      color: 0xfef3c7,
      roughness: 0.45,
      metalness: 0.05,
    });
    const candleHeight = 1.9;
    const candleGeo = new THREE.CylinderGeometry(0.36, 0.38, candleHeight, 16);
    const candle = new THREE.Mesh(candleGeo, waxMat);
    candle.position.y = 0.75 + candleHeight / 2;
    candle.castShadow = true;
    candle.receiveShadow = true;
    group.add(candle);

    // Black wick
    const wickGeo = new THREE.CylinderGeometry(0.04, 0.04, 0.22, 6);
    const wickMat = new THREE.MeshBasicMaterial({ color: 0x1c1917 });
    const wick = new THREE.Mesh(wickGeo, wickMat);
    wick.position.y = 0.75 + candleHeight + 0.1;
    group.add(wick);

    // Glowing flame mesh
    const flameGeo = new THREE.ConeGeometry(0.18, 0.48, 8);
    const flameMat = new THREE.MeshBasicMaterial({
      color: flameColor,
    });
    const flame = new THREE.Mesh(flameGeo, flameMat);
    flame.position.y = 0.75 + candleHeight + 0.32;
    group.add(flame);

    // Warm dynamic point light illuminating the tabletop and map frame
    const light = new THREE.PointLight(flameColor, 2.5, 34, 1.8);
    light.position.set(0, 0.75 + candleHeight + 0.4, 0);
    light.castShadow = false; // Soft ambient candlelight
    group.add(light);

    return { group, light, flame };
  }

  static createSpyglass(length = 4.2): THREE.Group {
    const group = new THREE.Group();

    const brassMat = new THREE.MeshStandardMaterial({
      color: 0xd4af37,
      roughness: 0.28,
      metalness: 0.85,
    });
    const leatherMat = new THREE.MeshStandardMaterial({
      color: 0x3d1f11,
      roughness: 0.75,
      metalness: 0.1,
    });

    // Main barrel wrapped in leather
    const mainLen = length * 0.42;
    const mainBarrelGeo = new THREE.CylinderGeometry(0.42, 0.44, mainLen, 16);
    const mainBarrel = new THREE.Mesh(mainBarrelGeo, leatherMat);
    mainBarrel.castShadow = true;
    mainBarrel.receiveShadow = true;
    group.add(mainBarrel);

    // Brass collars on the main barrel
    for (const offset of [-mainLen / 2 + 0.06, mainLen / 2 - 0.06]) {
      const collarGeo = new THREE.CylinderGeometry(0.46, 0.46, 0.12, 16);
      const collar = new THREE.Mesh(collarGeo, brassMat);
      collar.position.y = offset;
      group.add(collar);
    }

    // Mid telescoping barrel (brass)
    const midLen = length * 0.32;
    const midGeo = new THREE.CylinderGeometry(0.34, 0.36, midLen, 16);
    const midBarrel = new THREE.Mesh(midGeo, brassMat);
    midBarrel.position.y = mainLen / 2 + midLen / 2 - 0.08;
    midBarrel.castShadow = true;
    group.add(midBarrel);

    // Eyepiece barrel (brass)
    const eyeLen = length * 0.26;
    const eyeGeo = new THREE.CylinderGeometry(0.24, 0.26, eyeLen, 16);
    const eyeBarrel = new THREE.Mesh(eyeGeo, brassMat);
    eyeBarrel.position.y = mainLen / 2 + midLen + eyeLen / 2 - 0.14;
    eyeBarrel.castShadow = true;
    group.add(eyeBarrel);

    // Objective glass lens
    const lensGeo = new THREE.CylinderGeometry(0.38, 0.38, 0.06, 16);
    const lensMat = new THREE.MeshStandardMaterial({
      color: 0x38bdf8,
      roughness: 0.1,
      metalness: 0.6,
      transparent: true,
      opacity: 0.8,
    });
    const lens = new THREE.Mesh(lensGeo, lensMat);
    lens.position.y = -mainLen / 2 - 0.02;
    group.add(lens);

    return group;
  }

  static buildTabletopEnvironment(islandRadius: number): THREE.Group {
    const group = new THREE.Group();
    const tableY = -1.02;

    // Great Wooden Table placed under the lower base of all the hexagons
    const tableSpan = Math.max(140, islandRadius * 2.8);
    const table = this.createTable(tableSpan, tableSpan, tableY);
    group.add(table);

    // Place RPG tabletop accessories in corners outside island perimeter
    const margin = islandRadius + 8;

    // 1. Character sheet (bottom-left)
    const sheet = this.createCharacterSheet();
    sheet.position.set(-margin, tableY + 0.02, margin);
    sheet.rotation.z = 0.15;
    group.add(sheet);

    // 2. Polyhedral dice scattered near the sheet
    const d20 = this.createDice('d20', 0.6, 0xef4444);
    d20.position.set(-margin + 4.2, tableY + 0.5, margin - 1.2);
    d20.rotation.set(0.4, 0.8, 0.2);
    group.add(d20);

    const d12 = this.createDice('d12', 0.5, 0x3b82f6);
    d12.position.set(-margin + 5.2, tableY + 0.45, margin + 0.8);
    d12.rotation.set(-0.3, 0.5, 0.7);
    group.add(d12);

    const d8 = this.createDice('d8', 0.45, 0x10b981);
    d8.position.set(-margin + 3.2, tableY + 0.4, margin + 2.4);
    d8.rotation.set(0.6, -0.2, 0.4);
    group.add(d8);

    const d6 = this.createDice('d6', 0.35, 0xf59e0b);
    d6.position.set(-margin + 4.6, tableY + 0.35, margin + 2.0);
    d6.rotation.set(0.1, 0.9, -0.3);
    group.add(d6);

    // 3. Stacks of gold tokens (bottom-right)
    const tokens1 = this.createTokenStack(6, 0.65, true);
    tokens1.position.set(margin - 2, tableY + 0.02, margin - 1);
    group.add(tokens1);

    const tokens2 = this.createTokenStack(4, 0.55, true);
    tokens2.position.set(margin - 0.4, tableY + 0.02, margin - 2.2);
    group.add(tokens2);

    // 4. Coffee mug (bottom-right edge)
    const mug = this.createCoffeeMug();
    mug.position.set(margin + 2.5, tableY + 0.02, margin + 1.5);
    group.add(mug);

    // 5. Compass rose (top-left)
    const compass = this.createCompassRose(3.2);
    compass.position.set(-margin - 2, tableY + 0.02, -margin);
    group.add(compass);

    return group;
  }
}

export class ArcadeBuilder {
  static createArcadeTable(width: number, depth: number, yPos = -1.02): THREE.Group {
    const group = new THREE.Group();

    // Dark surface arcade table / cocktail cabinet style
    const geo = new THREE.BoxGeometry(width, 1.0, depth);
    const mat = new THREE.MeshStandardMaterial({
      color: 0x121318,
      roughness: 0.28,
      metalness: 0.55,
    });
    const table = new THREE.Mesh(geo, mat);
    table.position.set(0, yPos - 0.5, 0);
    table.receiveShadow = true;
    group.add(table);

    // Neon bevels on the table's edges (neon cyan)
    const rimGeo = new THREE.BoxGeometry(width + 0.2, 0.08, depth + 0.2);
    const rimMat = new THREE.MeshBasicMaterial({
      color: 0x06b6d4,
    });
    const rim = new THREE.Mesh(rimGeo, rimMat);
    rim.position.set(0, yPos - 0.02, 0);
    group.add(rim);

    return group;
  }

  static createJoystick(): THREE.Group {
    const group = new THREE.Group();

    // Base box of the arcade controller
    const baseGeo = new THREE.BoxGeometry(3.6, 0.8, 2.6);
    const baseMat = new THREE.MeshStandardMaterial({
      color: 0x1e1e24,
      roughness: 0.35,
      metalness: 0.4,
    });
    const base = new THREE.Mesh(baseGeo, baseMat);
    base.position.y = 0.4;
    base.castShadow = true;
    base.receiveShadow = true;
    group.add(base);

    // Glowing edge at the base (neon magenta)
    const edgeGeo = new THREE.BoxGeometry(3.65, 0.08, 2.65);
    const edgeMat = new THREE.MeshBasicMaterial({ color: 0xec4899 });
    const edge = new THREE.Mesh(edgeGeo, edgeMat);
    edge.position.y = 0.78;
    group.add(edge);

    // Metallic joystick shaft
    const shaftGeo = new THREE.CylinderGeometry(0.09, 0.09, 1.3, 16);
    const shaftMat = new THREE.MeshStandardMaterial({
      color: 0xe2e8f0,
      roughness: 0.1,
      metalness: 0.95,
    });
    const shaft = new THREE.Mesh(shaftGeo, shaftMat);
    shaft.position.set(-0.8, 1.25, 0);
    shaft.castShadow = true;
    group.add(shaft);

    // Classic red top ball (Sanwa style ball-top)
    const ballGeo = new THREE.SphereGeometry(0.5, 24, 24);
    const ballMat = new THREE.MeshStandardMaterial({
      color: 0xef4444,
      roughness: 0.15,
      metalness: 0.2,
    });
    const ball = new THREE.Mesh(ballGeo, ballMat);
    ball.position.set(-0.8, 1.85, 0);
    ball.castShadow = true;
    group.add(ball);

    // Arcade buttons (Blue, Yellow, Green)
    const buttonColors = [0x3b82f6, 0xfacc15, 0x10b981];
    const buttonGeo = new THREE.CylinderGeometry(0.24, 0.24, 0.18, 16);
    buttonColors.forEach((color, i) => {
      const btnMat = new THREE.MeshStandardMaterial({
        color,
        roughness: 0.2,
        metalness: 0.25,
      });
      const btn = new THREE.Mesh(buttonGeo, btnMat);
      btn.position.set(0.4 + (i % 2) * 0.7, 0.85, -0.4 + Math.floor(i / 2) * 0.7);
      btn.castShadow = true;
      group.add(btn);
    });

    return group;
  }

  static createArcadeTokenStack(count: number, isGold = false): THREE.Group {
    const group = new THREE.Group();
    const height = 0.07;
    const geo = new THREE.CylinderGeometry(0.55, 0.55, height, 20);
    const mat = new THREE.MeshStandardMaterial({
      color: isGold ? 0xf59e0b : 0xd1d5db,
      roughness: 0.25,
      metalness: 0.9,
    });

    for (let i = 0; i < count; i++) {
      const coin = new THREE.Mesh(geo, mat);
      coin.position.y = i * (height + 0.008) + height / 2;
      coin.rotation.y = Math.random() * Math.PI;
      coin.position.x = (Math.random() - 0.5) * 0.05;
      coin.position.z = (Math.random() - 0.5) * 0.05;
      coin.castShadow = true;
      coin.receiveShadow = true;
      group.add(coin);
    }
    return group;
  }

  static createNeonDrink(): THREE.Group {
    const group = new THREE.Group();

    // Translucent glass
    const cupGeo = new THREE.CylinderGeometry(0.65, 0.5, 1.8, 16);
    const cupMat = new THREE.MeshStandardMaterial({
      color: 0x06b6d4,
      roughness: 0.1,
      metalness: 0.1,
      transparent: true,
      opacity: 0.82,
    });
    const cup = new THREE.Mesh(cupGeo, cupMat);
    cup.position.y = 0.9;
    cup.castShadow = true;
    group.add(cup);

    // Neon straw / bombilla
    const strawGeo = new THREE.CylinderGeometry(0.05, 0.05, 2.4, 12);
    const strawMat = new THREE.MeshBasicMaterial({ color: 0xf43f5e });
    const straw = new THREE.Mesh(strawGeo, strawMat);
    straw.position.set(0.15, 1.3, 0);
    straw.rotation.z = 0.2;
    group.add(straw);

    return group;
  }

  static buildArcadeEnvironment(islandRadius: number): THREE.Group {
    const group = new THREE.Group();
    const tableY = -1.02;

    // Clean Cocktail Arcade style table
    const tableSpan = Math.max(140, islandRadius * 2.8);
    const table = this.createArcadeTable(tableSpan, tableSpan, tableY);
    group.add(table);

    return group;
  }
}
