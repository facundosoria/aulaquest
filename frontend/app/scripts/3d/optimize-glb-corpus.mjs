import { createHash } from 'node:crypto';
import { spawn } from 'node:child_process';
import { createServer } from 'node:http';
import { access, mkdir, readFile, rename, rm, stat, writeFile } from 'node:fs/promises';
import os from 'node:os';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

import {
  createContext,
  runIdFromArgs,
  verifyCorpus,
  initializeRun,
  expectedOutput,
  assertRunArtifact,
  noSymlinks,
} from './corpus-contract.mjs';

const scriptDirectory = path.dirname(fileURLToPath(import.meta.url));
const repositoryRoot = path.resolve(scriptDirectory, '..', '..');
const assetRoot = path.join(repositoryRoot, 'src', 'assets');
const loaderPagePath = path.join(
  repositoryRoot,
  'docs/performance/evidence/t-08-3/loader-check.html',
);
const gltfTransformConfigPath = path.join(scriptDirectory, 'gltf-transform.config.mjs');
const correctiveSampleModels = [
  'src/assets/roadmap/world-3d/Assets/House/Desert/desert_voxel_low_poly.glb',
  'src/assets/roadmap/world-3d/Assets/Space/Nodes/earth-dec.glb',
  'src/assets/roadmap/world/Hexagon/Assets/gltf/decoration/nature/snowman.glb',
];
const gltfTransformVersion = '4.5.1';
const threeVersion = '0.186.0';
const reportFormatterVersion = '3.9.8';
const thresholds = {
  textureDominatedPercent: 50,
  minimumEstimatedSavingsPercent: 10,
};
const boundsTolerance = {
  // POSITION uses 14 bits (maximum quantization step about 1 / 16383). A 0.01% relative
  // tolerance is slightly larger than one step while still rejecting visible scale collapse.
  relative: 1e-4,
  absolute: 1e-5,
};
const quantizeArguments = [
  '--pattern',
  '{POSITION,NORMAL,TEXCOORD_*,COLOR_*}',
  '--quantize-position',
  '14',
  '--quantize-normal',
  '10',
  '--quantize-texcoord',
  '12',
  '--quantize-color',
  '8',
  '--quantization-volume',
  'mesh',
];
const toolConfiguration = {
  executable: 'npx',
  package: '@gltf-transform/cli',
  version: gltfTransformVersion,
  loader: { package: 'three', version: threeVersion },
  command: 'quantize-conservative',
  config: toRepositoryPath(gltfTransformConfigPath),
  moduleIntegration: 'ESM @gltf-transform/functions entry colocated with the pinned CLI',
  arguments: quantizeArguments,
  cleanup: 'dispose only original accessors replaced and orphaned by quantization',
  explicitlyExcluded: [
    'WEIGHTS_*',
    'simplify',
    'texture compression or conversion',
    'animation resampling',
    'join',
    'flatten',
    'prune',
    'weld',
    'Draco',
    'Meshopt',
    'KTX2',
  ],
  reportFormatter: `prettier@${reportFormatterVersion}`,
};
export const configurationSha256 = hashJson({ thresholds, boundsTolerance, toolConfiguration });
export const scope = await createContext(repositoryRoot, configurationSha256, runIdFromArgs());
const evidenceDirectory = scope.runRoot;
const generatedRoot = scope.outputRoot;
const analysisJsonPath = path.join(evidenceDirectory, 'corpus-analysis.json');
const analysisMarkdownPath = path.join(evidenceDirectory, 'classification-proposal.md');
const manifestPath = path.join(evidenceDirectory, 'run-manifest.json');
const runReportJsonPath = path.join(evidenceDirectory, 'run-report.json');
const runReportMarkdownPath = path.join(evidenceDirectory, 'run-report.md');
const sampleReportPath = path.join(evidenceDirectory, 'sample-report.json');

const componentReaders = new Map([
  [5120, { bytes: 1, read: (buffer, offset) => buffer.readInt8(offset) }],
  [5121, { bytes: 1, read: (buffer, offset) => buffer.readUInt8(offset) }],
  [5122, { bytes: 2, read: (buffer, offset) => buffer.readInt16LE(offset) }],
  [5123, { bytes: 2, read: (buffer, offset) => buffer.readUInt16LE(offset) }],
  [5125, { bytes: 4, read: (buffer, offset) => buffer.readUInt32LE(offset) }],
  [5126, { bytes: 4, read: (buffer, offset) => buffer.readFloatLE(offset) }],
]);
const typeComponents = new Map([
  ['SCALAR', 1],
  ['VEC2', 2],
  ['VEC3', 3],
  ['VEC4', 4],
  ['MAT2', 4],
  ['MAT3', 9],
  ['MAT4', 16],
]);
const quantizedComponentBytes = new Map([
  ['POSITION', 2],
  ['NORMAL', 2],
  ['TEXCOORD_', 2],
  ['COLOR_', 1],
]);

function sha256(value) {
  return createHash('sha256').update(value).digest('hex');
}

function hashJson(value) {
  return sha256(Buffer.from(JSON.stringify(value), 'utf8'));
}

function hashNumbers(values) {
  const hash = createHash('sha256');
  const bytes = Buffer.allocUnsafe(8);
  for (const value of values) {
    bytes.writeDoubleLE(Object.is(value, -0) ? 0 : value);
    hash.update(bytes);
  }
  return hash.digest('hex');
}

function toRepositoryPath(absolutePath) {
  const relativePath = path.relative(repositoryRoot, absolutePath);
  if (relativePath.startsWith('..') || path.isAbsolute(relativePath)) {
    throw new Error(`Path escapes repository root: ${absolutePath}`);
  }
  return relativePath.replaceAll('\\', '/');
}

function assertInside(parent, child, label) {
  const relativePath = path.relative(parent, child);
  if (relativePath.startsWith('..') || path.isAbsolute(relativePath) || relativePath === '') {
    throw new Error(`${label} is outside its controlled directory: ${child}`);
  }
}

async function exists(filePath) {
  try {
    await access(filePath);
    return true;
  } catch {
    return false;
  }
}

async function writeAtomic(filePath, contents) {
  await assertRunArtifact(scope, filePath, contents);
  await mkdir(path.dirname(filePath), { recursive: true });
  const temporaryPath = `${filePath}.tmp-${process.pid}`;
  await noSymlinks(repositoryRoot, temporaryPath);
  await writeFile(temporaryPath, contents, 'utf8');
  await rename(temporaryPath, filePath);
}

function parseGlb(fileBuffer, relativePath) {
  if (fileBuffer.length < 20) throw new Error(`${relativePath}: file is too small to be a GLB`);
  if (fileBuffer.readUInt32LE(0) !== 0x46546c67) {
    throw new Error(`${relativePath}: invalid GLB magic`);
  }
  if (fileBuffer.readUInt32LE(4) !== 2) {
    throw new Error(`${relativePath}: expected glTF 2.0`);
  }
  if (fileBuffer.readUInt32LE(8) !== fileBuffer.length) {
    throw new Error(`${relativePath}: declared GLB length does not match file size`);
  }

  let json;
  let binary = Buffer.alloc(0);
  let offset = 12;
  while (offset < fileBuffer.length) {
    if (offset + 8 > fileBuffer.length) {
      throw new Error(`${relativePath}: truncated GLB chunk header`);
    }
    const chunkLength = fileBuffer.readUInt32LE(offset);
    const chunkType = fileBuffer.readUInt32LE(offset + 4);
    const chunkEnd = offset + 8 + chunkLength;
    if (chunkEnd > fileBuffer.length) throw new Error(`${relativePath}: truncated GLB chunk`);
    const chunk = fileBuffer.subarray(offset + 8, chunkEnd);
    if (chunkType === 0x4e4f534a) {
      json = JSON.parse(chunk.toString('utf8').replace(/[\u0000 ]+$/u, ''));
    } else if (chunkType === 0x004e4942) {
      binary = chunk;
    }
    offset = chunkEnd;
  }
  if (!json) throw new Error(`${relativePath}: missing JSON chunk`);
  return { json, binary };
}

function readAccessor(document, accessorIndex) {
  const accessor = document.json.accessors?.[accessorIndex];
  if (!accessor) throw new Error(`missing accessor ${accessorIndex}`);
  if (accessor.sparse) throw new Error(`sparse accessor ${accessorIndex} requires manual review`);
  const view = document.json.bufferViews?.[accessor.bufferView];
  if (!view) throw new Error(`accessor ${accessorIndex} is missing its buffer view`);
  const reader = componentReaders.get(accessor.componentType);
  const components = typeComponents.get(accessor.type);
  if (!reader || !components) throw new Error(`unsupported accessor ${accessorIndex}`);
  const elementBytes = reader.bytes * components;
  const stride = view.byteStride ?? elementBytes;
  const start = (view.byteOffset ?? 0) + (accessor.byteOffset ?? 0);
  const values = [];
  for (let element = 0; element < accessor.count; element += 1) {
    const elementOffset = start + element * stride;
    for (let component = 0; component < components; component += 1) {
      values.push(reader.read(document.binary, elementOffset + component * reader.bytes));
    }
  }
  return values;
}

function normalizedComponent(value, componentType, normalized) {
  if (!normalized || componentType === 5126) return value;
  if (componentType === 5120) return Math.max(value / 127, -1);
  if (componentType === 5121) return value / 255;
  if (componentType === 5122) return Math.max(value / 32767, -1);
  if (componentType === 5123) return value / 65535;
  return value;
}

function readAccessorElements(document, accessorIndex) {
  const accessor = document.json.accessors?.[accessorIndex];
  if (!accessor) throw new Error(`missing accessor ${accessorIndex}`);
  const components = typeComponents.get(accessor.type);
  if (!components) throw new Error(`unsupported accessor ${accessorIndex}`);
  const values = readAccessor(document, accessorIndex).map(value =>
    normalizedComponent(value, accessor.componentType, accessor.normalized === true),
  );
  return Array.from({ length: accessor.count }, (_, element) =>
    values.slice(element * components, (element + 1) * components),
  );
}

function identityMatrix() {
  return [1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1];
}

function multiplyMatrices(left, right) {
  const result = Array(16).fill(0);
  for (let column = 0; column < 4; column += 1) {
    for (let row = 0; row < 4; row += 1) {
      for (let index = 0; index < 4; index += 1) {
        result[column * 4 + row] += left[index * 4 + row] * right[column * 4 + index];
      }
    }
  }
  return result;
}

function nodeMatrix(node) {
  if (node.matrix) return [...node.matrix];
  const [x, y, z, w] = node.rotation ?? [0, 0, 0, 1];
  const [scaleX, scaleY, scaleZ] = node.scale ?? [1, 1, 1];
  const [translateX, translateY, translateZ] = node.translation ?? [0, 0, 0];
  const x2 = x + x;
  const y2 = y + y;
  const z2 = z + z;
  const xx = x * x2;
  const xy = x * y2;
  const xz = x * z2;
  const yy = y * y2;
  const yz = y * z2;
  const zz = z * z2;
  const wx = w * x2;
  const wy = w * y2;
  const wz = w * z2;
  return [
    (1 - (yy + zz)) * scaleX,
    (xy + wz) * scaleX,
    (xz - wy) * scaleX,
    0,
    (xy - wz) * scaleY,
    (1 - (xx + zz)) * scaleY,
    (yz + wx) * scaleY,
    0,
    (xz + wy) * scaleZ,
    (yz - wx) * scaleZ,
    (1 - (xx + yy)) * scaleZ,
    0,
    translateX,
    translateY,
    translateZ,
    1,
  ];
}

function transformPoint(matrix, point) {
  const [x, y, z] = point;
  const transformedW = matrix[3] * x + matrix[7] * y + matrix[11] * z + matrix[15];
  const divisor = transformedW === 0 ? 1 : transformedW;
  return [
    (matrix[0] * x + matrix[4] * y + matrix[8] * z + matrix[12]) / divisor,
    (matrix[1] * x + matrix[5] * y + matrix[9] * z + matrix[13]) / divisor,
    (matrix[2] * x + matrix[6] * y + matrix[10] * z + matrix[14]) / divisor,
  ];
}

function compactNumber(value) {
  return Number(value.toPrecision(12));
}

function calculateSceneBounds(document) {
  const { json } = document;
  const minimum = [Infinity, Infinity, Infinity];
  const maximum = [-Infinity, -Infinity, -Infinity];
  let positionCount = 0;
  const defaultScene = json.scenes?.[json.scene ?? 0];
  const childNodes = new Set((json.nodes ?? []).flatMap(node => node.children ?? []));
  const roots =
    defaultScene?.nodes ??
    (json.nodes ?? []).map((_, index) => index).filter(index => !childNodes.has(index));

  function visit(nodeIndex, parentMatrix, ancestors) {
    if (ancestors.has(nodeIndex)) throw new Error(`node cycle detected at ${nodeIndex}`);
    const node = json.nodes?.[nodeIndex];
    if (!node) throw new Error(`missing node ${nodeIndex}`);
    const worldMatrix = multiplyMatrices(parentMatrix, nodeMatrix(node));
    const mesh = node.mesh === undefined ? null : json.meshes?.[node.mesh];
    for (const primitive of mesh?.primitives ?? []) {
      const accessorIndex = primitive.attributes?.POSITION;
      if (accessorIndex === undefined) throw new Error('mesh primitive is missing POSITION');
      for (const position of readAccessorElements(document, accessorIndex)) {
        const transformed = transformPoint(worldMatrix, position);
        for (let axis = 0; axis < 3; axis += 1) {
          minimum[axis] = Math.min(minimum[axis], transformed[axis]);
          maximum[axis] = Math.max(maximum[axis], transformed[axis]);
        }
        positionCount += 1;
      }
    }
    const nextAncestors = new Set(ancestors).add(nodeIndex);
    for (const childIndex of node.children ?? []) {
      visit(childIndex, worldMatrix, nextAncestors);
    }
  }

  for (const root of roots) visit(root, identityMatrix(), new Set());
  if (positionCount === 0) throw new Error('scene has no POSITION values for bounds validation');
  const size = maximum.map((value, axis) => value - minimum[axis]);
  const center = maximum.map((value, axis) => (value + minimum[axis]) / 2);
  return {
    minimum: minimum.map(compactNumber),
    maximum: maximum.map(compactNumber),
    center: center.map(compactNumber),
    size: size.map(compactNumber),
    effectiveScale: compactNumber(Math.hypot(...size)),
    maxExtent: compactNumber(Math.max(...size)),
    positionCount,
  };
}

function accessorPackedBytes(json, accessorIndex) {
  const accessor = json.accessors?.[accessorIndex];
  if (!accessor) throw new Error(`missing accessor ${accessorIndex}`);
  const reader = componentReaders.get(accessor.componentType);
  const components = typeComponents.get(accessor.type);
  if (!reader || !components) throw new Error(`unsupported accessor ${accessorIndex}`);
  return accessor.count * reader.bytes * components;
}

function trianglesForPrimitive(json, primitive) {
  const positionAccessor = json.accessors?.[primitive.attributes?.POSITION];
  if (!positionAccessor) throw new Error('mesh primitive is missing POSITION');
  const elementCount =
    primitive.indices === undefined
      ? positionAccessor.count
      : json.accessors?.[primitive.indices]?.count;
  if (elementCount === undefined) throw new Error('mesh primitive has invalid indices');
  switch (primitive.mode ?? 4) {
    case 4:
      return Math.floor(elementCount / 3);
    case 5:
    case 6:
      return Math.max(0, elementCount - 2);
    default:
      return 0;
  }
}

function quantizedBytesForSemantic(semantic, accessor) {
  const targetBytes = [...quantizedComponentBytes.entries()].find(([prefix]) =>
    semantic.startsWith(prefix),
  )?.[1];
  const components = typeComponents.get(accessor.type);
  return targetBytes && components ? accessor.count * targetBytes * components : null;
}

function embeddedImageRecord(document, image) {
  if (image.bufferView === undefined) return null;
  const view = document.json.bufferViews?.[image.bufferView];
  if (!view) throw new Error(`image references missing buffer view ${image.bufferView}`);
  const bytes = document.binary.subarray(
    view.byteOffset ?? 0,
    (view.byteOffset ?? 0) + view.byteLength,
  );
  return { bytes: bytes.length, sha256: sha256(bytes), mimeType: image.mimeType ?? null };
}

async function inspectImages(document, modelPath) {
  const embedded = [];
  const external = [];
  const dataUris = [];
  for (const image of document.json.images ?? []) {
    const embeddedRecord = embeddedImageRecord(document, image);
    if (embeddedRecord) {
      embedded.push(embeddedRecord);
      continue;
    }
    if (!image.uri) continue;
    if (image.uri.startsWith('data:')) {
      const encodedPayload = image.uri.split(',', 2)[1] ?? '';
      const bytes = image.uri.includes(';base64,')
        ? Buffer.from(encodedPayload, 'base64')
        : Buffer.from(decodeURIComponent(encodedPayload), 'utf8');
      dataUris.push({ bytes: bytes.length, sha256: sha256(bytes) });
      continue;
    }
    const externalPath = path.resolve(path.dirname(modelPath), decodeURIComponent(image.uri));
    const relativeExternalPath = toRepositoryPath(externalPath);
    const bytes = await readFile(externalPath);
    external.push({ path: relativeExternalPath, bytes: bytes.length, sha256: sha256(bytes) });
  }
  return { embedded, external, dataUris };
}

function materialSummary(json) {
  return (json.materials ?? []).map(material => ({
    name: material.name ?? null,
    alphaMode: material.alphaMode ?? 'OPAQUE',
    alphaCutoff: material.alphaCutoff ?? 0.5,
    doubleSided: material.doubleSided ?? false,
    emissiveFactor: material.emissiveFactor ?? [0, 0, 0],
    pbrMetallicRoughness: {
      baseColorFactor: material.pbrMetallicRoughness?.baseColorFactor ?? [1, 1, 1, 1],
      baseColorTexture: Boolean(material.pbrMetallicRoughness?.baseColorTexture),
      metallicFactor: material.pbrMetallicRoughness?.metallicFactor ?? 1,
      metallicRoughnessTexture: Boolean(material.pbrMetallicRoughness?.metallicRoughnessTexture),
      roughnessFactor: material.pbrMetallicRoughness?.roughnessFactor ?? 1,
    },
    normalTexture: Boolean(material.normalTexture),
    occlusionTexture: Boolean(material.occlusionTexture),
    emissiveTexture: Boolean(material.emissiveTexture),
  }));
}

function animationSummary(document) {
  return (document.json.animations ?? []).map(animation => {
    const inputAccessors = animation.samplers?.map(sampler => sampler.input) ?? [];
    const times = inputAccessors.flatMap(index => readAccessor(document, index));
    return {
      name: animation.name ?? null,
      channels: animation.channels?.length ?? 0,
      samplers: animation.samplers?.length ?? 0,
      durationSeconds: times.length === 0 ? 0 : Math.max(...times),
    };
  });
}

function summarize(document, fileBuffer, images) {
  const { json } = document;
  const quantizableAccessors = new Map();
  const weightAccessors = new Set();
  const attributeComponentTypes = new Map();
  const meshBufferViews = new Set();
  let vertices = 0;
  let triangles = 0;
  let primitives = 0;
  let hasVertexColors = false;
  let hasMorphTargets = false;
  let hasSkinAttributes = false;

  for (const mesh of json.meshes ?? []) {
    for (const primitive of mesh.primitives ?? []) {
      primitives += 1;
      const position = json.accessors?.[primitive.attributes?.POSITION];
      if (!position) throw new Error('mesh primitive is missing POSITION');
      vertices += position.count;
      triangles += trianglesForPrimitive(json, primitive);
      hasMorphTargets ||= (primitive.targets?.length ?? 0) > 0;
      for (const accessorIndex of [
        primitive.indices,
        ...Object.values(primitive.attributes ?? {}),
      ]) {
        if (accessorIndex === undefined) continue;
        const bufferView = json.accessors?.[accessorIndex]?.bufferView;
        if (bufferView !== undefined) meshBufferViews.add(bufferView);
      }
      for (const [semantic, accessorIndex] of Object.entries(primitive.attributes ?? {})) {
        attributeComponentTypes.set(semantic, attributeComponentTypes.get(semantic) ?? new Set());
        attributeComponentTypes.get(semantic).add(json.accessors[accessorIndex].componentType);
        hasVertexColors ||= semantic.startsWith('COLOR_');
        hasSkinAttributes ||= semantic.startsWith('JOINTS_') || semantic.startsWith('WEIGHTS_');
        if (semantic.startsWith('WEIGHTS_')) weightAccessors.add(accessorIndex);
        if ([...quantizedComponentBytes.keys()].some(prefix => semantic.startsWith(prefix))) {
          quantizableAccessors.set(accessorIndex, semantic);
        }
      }
    }
  }

  let quantizablePackedBytes = 0;
  let estimatedQuantizedPackedBytes = 0;
  const quantizableSemantics = new Set();
  for (const [accessorIndex, semantic] of quantizableAccessors) {
    const accessor = json.accessors[accessorIndex];
    quantizablePackedBytes += accessorPackedBytes(json, accessorIndex);
    estimatedQuantizedPackedBytes +=
      quantizedBytesForSemantic(semantic, accessor) ?? accessorPackedBytes(json, accessorIndex);
    quantizableSemantics.add(semantic.replace(/_\d+$/u, '_*'));
  }

  const embeddedImageBytes = images.embedded.reduce((total, image) => total + image.bytes, 0);
  const externalImageBytes = images.external.reduce((total, image) => total + image.bytes, 0);
  const dataUriImageBytes = images.dataUris.reduce((total, image) => total + image.bytes, 0);
  const texturePayloadBytes = embeddedImageBytes + externalImageBytes + dataUriImageBytes;
  const packageBytes = fileBuffer.length + externalImageBytes;
  const estimatedSavingsBytes = Math.max(0, quantizablePackedBytes - estimatedQuantizedPackedBytes);
  const skins = json.skins ?? [];
  const animations = animationSummary(document);
  const bounds = calculateSceneBounds(document);

  return {
    fileBytes: fileBuffer.length,
    sha256: sha256(fileBuffer),
    binaryBytes: document.binary.length,
    embeddedImageBytes,
    externalImageBytes,
    dataUriImageBytes,
    externalImageUris: images.external.map(image => image.path).sort(),
    texturePayloadBytes,
    texturePayloadPercent: packageBytes === 0 ? 0 : (texturePayloadBytes / packageBytes) * 100,
    packageBytes,
    meshBufferBytes: [...meshBufferViews].reduce(
      (total, index) => total + (json.bufferViews?.[index]?.byteLength ?? 0),
      0,
    ),
    quantizablePackedBytes,
    estimatedSavingsBytes,
    estimatedSavingsPercent:
      fileBuffer.length === 0 ? 0 : (estimatedSavingsBytes / fileBuffer.length) * 100,
    meshes: json.meshes?.length ?? 0,
    primitives,
    vertices,
    triangles,
    materials: json.materials?.length ?? 0,
    textures: json.textures?.length ?? 0,
    images: json.images?.length ?? 0,
    skins: skins.length,
    joints: new Set(skins.flatMap(skin => skin.joints ?? [])).size,
    skinnedNodes: (json.nodes ?? []).filter(node => node.skin !== undefined).length,
    animations: animations.length,
    animationChannels: animations.reduce((total, animation) => total + animation.channels, 0),
    animationSamplers: animations.reduce((total, animation) => total + animation.samplers, 0),
    hasSkinAttributes,
    hasVertexColors,
    hasMorphTargets,
    sparseAccessors: (json.accessors ?? []).filter(accessor => accessor.sparse).length,
    bounds,
    quantizableSemantics: [...quantizableSemantics].sort(),
    attributeComponentTypes: Object.fromEntries(
      [...attributeComponentTypes.entries()]
        .sort(([left], [right]) => left.localeCompare(right, 'en'))
        .map(([semantic, types]) => [semantic, [...types].sort((left, right) => left - right)]),
    ),
    extensionsUsed: [...(json.extensionsUsed ?? [])].sort(),
    extensionsRequired: [...(json.extensionsRequired ?? [])].sort(),
    signatures: {
      nodeNamesSha256: hashJson((json.nodes ?? []).map(node => node.name ?? null)),
      meshNamesSha256: hashJson((json.meshes ?? []).map(mesh => mesh.name ?? null)),
      materialsSha256: hashJson(materialSummary(json)),
      imagesSha256: hashJson({ embedded: images.embedded, dataUris: images.dataUris }),
      animationsSha256: hashJson(animations),
      weightsSha256: hashJson(
        [...weightAccessors]
          .sort((left, right) => left - right)
          .map(index => ({
            componentType: json.accessors[index].componentType,
            type: json.accessors[index].type,
            count: json.accessors[index].count,
            valuesSha256: hashNumbers(readAccessor(document, index)),
          })),
      ),
      skinJointSetsSha256: hashJson(
        skins.map(skin => ({
          joints: (skin.joints ?? []).map(index => json.nodes?.[index]?.name ?? index),
          skeleton:
            skin.skeleton === undefined ? null : (json.nodes?.[skin.skeleton]?.name ?? null),
        })),
      ),
    },
  };
}

function classify(model) {
  const sensitiveReasons = [];
  if (model.skins > 0 || model.hasSkinAttributes) sensitiveReasons.push('skinning');
  if (model.animations > 0) sensitiveReasons.push('animations');
  if (model.hasMorphTargets) sensitiveReasons.push('morph targets');
  if (model.sparseAccessors > 0) sensitiveReasons.push('sparse accessors');
  if (model.externalImageUris.length > 0) sensitiveReasons.push('external image packaging');
  if (sensitiveReasons.length > 0) {
    return {
      profile: `sensitive (${sensitiveReasons.join(', ')})`,
      action: 'manual-review',
      reason: `Requires validation for ${sensitiveReasons.join(', ')} before rewriting`,
    };
  }
  if (model.texturePayloadPercent > thresholds.textureDominatedPercent) {
    return {
      profile: 'texture-dominated',
      action: 'skip-texture-dominated',
      reason: `${model.texturePayloadPercent.toFixed(2)}% of self-contained bytes are images`,
    };
  }
  if (model.estimatedSavingsPercent < thresholds.minimumEstimatedSavingsPercent) {
    return {
      profile: 'low quantization yield',
      action: 'skip-low-yield',
      reason: `Estimated attribute saving is only ${model.estimatedSavingsPercent.toFixed(2)}%`,
    };
  }
  return {
    profile: 'static geometry candidate',
    action: 'quantize',
    reason: `Static, self-contained; estimated attribute saving ${model.estimatedSavingsPercent.toFixed(2)}%`,
  };
}

function percentile(sortedValues, value) {
  if (sortedValues.length === 0) return 0;
  const index = (sortedValues.length - 1) * value;
  const lower = Math.floor(index);
  const upper = Math.ceil(index);
  if (lower === upper) return sortedValues[lower];
  return sortedValues[lower] + (sortedValues[upper] - sortedValues[lower]) * (index - lower);
}

function distribution(values) {
  const sorted = [...values].sort((left, right) => left - right);
  return {
    min: sorted[0] ?? 0,
    p25: percentile(sorted, 0.25),
    median: percentile(sorted, 0.5),
    p75: percentile(sorted, 0.75),
    p90: percentile(sorted, 0.9),
    max: sorted.at(-1) ?? 0,
  };
}

function largestGap(values) {
  const sorted = [...new Set(values)].sort((left, right) => left - right);
  let result = { lower: 0, upper: 0, gap: 0, midpoint: 0 };
  for (let index = 1; index < sorted.length; index += 1) {
    const lower = sorted[index - 1];
    const upper = sorted[index];
    const gap = upper - lower;
    if (gap > result.gap) result = { lower, upper, gap, midpoint: (lower + upper) / 2 };
  }
  return result;
}

function outputPathFor(modelPath) {
  return expectedOutput(scope, modelPath);
}

function temporaryOutputPathFor(modelPath) {
  return outputPathFor(modelPath).replace(/\.glb$/u, '.tmp.glb');
}

function quantizeCliArguments(inputPath, outputPath) {
  return [
    '--yes',
    `@gltf-transform/cli@${gltfTransformVersion}`,
    'quantize-conservative',
    inputPath,
    outputPath,
    '--config',
    toRepositoryPath(gltfTransformConfigPath),
  ];
}

function quoteCommandArgument(argument) {
  return /^[a-z0-9@._/*{}:-]+$/iu.test(argument)
    ? argument
    : `"${argument.replaceAll('"', '\\"')}"`;
}

function displayNpxCommand(argumentsList) {
  return `npx ${argumentsList.map(quoteCommandArgument).join(' ')}`;
}

async function analyzeModel(absolutePath) {
  const model = toRepositoryPath(absolutePath);
  try {
    const fileBuffer = await readFile(absolutePath);
    const document = parseGlb(fileBuffer, model);
    const images = await inspectImages(document, absolutePath);
    const summary = summarize(document, fileBuffer, images);
    const classification = classify(summary);
    const plannedOutput =
      classification.action === 'quantize' ? toRepositoryPath(outputPathFor(model)) : null;
    return {
      model,
      ...summary,
      ...classification,
      plannedOutput,
      plannedCommand:
        classification.action === 'quantize'
          ? displayNpxCommand(
              quantizeCliArguments(model, toRepositoryPath(temporaryOutputPathFor(model))),
            )
          : null,
    };
  } catch (error) {
    throw new Error(
      `Unable to analyze ${model}: ${error instanceof Error ? error.message : String(error)}`,
      { cause: error },
    );
  }
}

export async function analyzeCorpus() {
  await verifyCorpus(scope);
  const files = scope.snapshot.models
    .map(([model]) => path.resolve(repositoryRoot, model))
    .sort((left, right) => left.localeCompare(right, 'en'));
  const models = [];
  for (const filePath of files) models.push(await analyzeModel(filePath));
  const safeModels = models.filter(model => model.action !== 'manual-review');
  const observedTextureGap = largestGap(safeModels.map(model => model.texturePayloadPercent));
  const observedSavingsGap = largestGap(
    safeModels
      .filter(model => model.texturePayloadPercent <= thresholds.textureDominatedPercent)
      .map(model => model.estimatedSavingsPercent),
  );
  return {
    generatedAt: new Date().toISOString(),
    sourceRoot: toRepositoryPath(assetRoot),
    context: scope.context,
    expectedModels: scope.snapshot.count,
    discoveredModels: models.length,
    totalBytes: models.reduce((total, model) => total + model.fileBytes, 0),
    inventorySha256: hashJson(models.map(({ model, sha256: hash }) => ({ model, sha256: hash }))),
    thresholds,
    toolConfiguration,
    configurationSha256,
    observedGaps: {
      texturePayloadPercent: observedTextureGap,
      estimatedSavingsPercent: observedSavingsGap,
    },
    featureCounts: {
      withEmbeddedImages: models.filter(model => model.embeddedImageBytes > 0).length,
      withExternalImages: models.filter(model => model.externalImageBytes > 0).length,
      withSkins: models.filter(model => model.skins > 0 || model.hasSkinAttributes).length,
      withAnimations: models.filter(model => model.animations > 0).length,
      withVertexColors: models.filter(model => model.hasVertexColors).length,
      withMorphTargets: models.filter(model => model.hasMorphTargets).length,
      withSparseAccessors: models.filter(model => model.sparseAccessors > 0).length,
      withExtensions: models.filter(model => model.extensionsUsed.length > 0).length,
    },
    distributions: {
      fileBytes: distribution(models.map(model => model.fileBytes)),
      texturePayloadPercent: distribution(models.map(model => model.texturePayloadPercent)),
      estimatedSavingsPercent: distribution(models.map(model => model.estimatedSavingsPercent)),
      vertices: distribution(models.map(model => model.vertices)),
      triangles: distribution(models.map(model => model.triangles)),
      primitives: distribution(models.map(model => model.primitives)),
    },
    models,
  };
}

function actionCounts(models) {
  return Object.fromEntries(
    ['quantize', 'skip-texture-dominated', 'skip-low-yield', 'manual-review'].map(action => [
      action,
      models.filter(model => model.action === action).length,
    ]),
  );
}

function formatBytes(bytes) {
  if (bytes >= 1024 * 1024) return `${(bytes / 1024 / 1024).toFixed(2)} MiB`;
  if (bytes >= 1024) return `${(bytes / 1024).toFixed(1)} KiB`;
  return `${bytes} B`;
}

function escapeCell(value) {
  return String(value).replaceAll('|', '\\|');
}

function markdownTable(headers, rows, rightAlignedColumns = []) {
  const widths = headers.map((header, index) =>
    Math.max(3, header.length, ...rows.map(row => row[index].length)),
  );
  const formatRow = row =>
    `| ${row
      .map((cell, index) =>
        rightAlignedColumns.includes(index)
          ? cell.padStart(widths[index])
          : cell.padEnd(widths[index]),
      )
      .join(' | ')} |`;
  const separator = widths.map((width, index) =>
    rightAlignedColumns.includes(index)
      ? `${'-'.repeat(Math.max(2, width - 1))}:`
      : '-'.repeat(width),
  );
  return [formatRow(headers), formatRow(separator), ...rows.map(formatRow)].join('\n');
}

function buildAnalysisMarkdown(result) {
  const counts = actionCounts(result.models);
  const rows = result.models.map(model => [
    escapeCell(model.model),
    escapeCell(model.profile),
    model.action,
    escapeCell(model.reason),
    formatBytes(model.fileBytes),
    model.plannedOutput ? escapeCell(model.plannedOutput) : '\u2014',
    '\u2014',
    'analyzed',
  ]);
  return `# T-08.3 classification proposal

This report is analysis-only. No GLB was transformed and no production asset was modified.

## Summary

- Models discovered: ${result.discoveredModels}
- Original GLB size: ${formatBytes(result.totalBytes)}
- Proposed \`quantize\`: ${counts.quantize}
- Proposed \`skip-texture-dominated\`: ${counts['skip-texture-dominated']}
- Proposed \`skip-low-yield\`: ${counts['skip-low-yield']}
- Proposed \`manual-review\`: ${counts['manual-review']}
- Texture boundary observed: ${result.observedGaps.texturePayloadPercent.lower.toFixed(2)}% to ${result.observedGaps.texturePayloadPercent.upper.toFixed(2)}%
- Estimated-saving boundary observed: ${result.observedGaps.estimatedSavingsPercent.lower.toFixed(2)}% to ${result.observedGaps.estimatedSavingsPercent.upper.toFixed(2)}%
- Approved thresholds: texture payload over ${thresholds.textureDominatedPercent}%; estimated saving under ${thresholds.minimumEstimatedSavingsPercent}%
- Inventory SHA-256: \`${result.inventorySha256}\`
- Configuration SHA-256: \`${result.configurationSha256}\`

## Per-model plan

${markdownTable(
  ['Model', 'Profile', 'Action', 'Reason', 'Original', 'Output', 'Reduction', 'Status'],
  rows,
  [4, 6],
)}
`;
}

function printDryRun(result) {
  const counts = actionCounts(result.models);
  console.log(
    `T-08.3 dry-run: ${result.discoveredModels} GLB files, ${formatBytes(result.totalBytes)}`,
  );
  console.log(`Corpus commit: ${scope.snapshot.commit}`);
  console.log(`Inventory SHA-256: ${result.inventorySha256}`);
  console.log(`Configuration SHA-256: ${result.configurationSha256}`);
  for (const model of result.models) {
    console.log(
      [
        model.action.padEnd(24),
        model.model,
        `output=${model.plannedOutput ?? '-'}`,
        `command=${model.plannedCommand ?? '-'}`,
        `reason=${model.reason}`,
      ].join(' | '),
    );
  }
  console.log(`Summary: ${JSON.stringify(counts)}`);
  console.log('No GLB was generated or modified.');
}

function runCommand(command, argumentsList, options = {}) {
  return new Promise((resolve, reject) => {
    const child = spawn(command, argumentsList, {
      cwd: repositoryRoot,
      windowsHide: true,
      stdio: options.capture ? ['ignore', 'pipe', 'pipe'] : 'inherit',
    });
    let stdout = '';
    let stderr = '';
    if (options.capture) {
      child.stdout.setEncoding('utf8');
      child.stderr.setEncoding('utf8');
      child.stdout.on('data', chunk => (stdout += chunk));
      child.stderr.on('data', chunk => (stderr += chunk));
    }
    child.on('error', reject);
    child.on('close', code => {
      if (code === 0) resolve({ stdout, stderr });
      else {
        reject(
          new Error(
            `${command} ${argumentsList.join(' ')} failed with exit code ${code}` +
              (stderr ? `: ${stderr.trim()}` : ''),
          ),
        );
      }
    });
  });
}

function runNpx(argumentsList, options = {}) {
  if (process.platform === 'win32') {
    const npxCli = path.join(
      path.dirname(process.execPath),
      'node_modules',
      'npm',
      'bin',
      'npx-cli.js',
    );
    return runCommand(process.execPath, [npxCli, ...argumentsList], options);
  }
  return runCommand('npx', argumentsList, options);
}

async function formatGeneratedReports(paths) {
  await runNpx([
    '--yes',
    `prettier@${reportFormatterVersion}`,
    '--write',
    ...paths.map(toRepositoryPath),
  ]);
}

async function verifyToolVersion() {
  const result = await runNpx(
    ['--yes', `@gltf-transform/cli@${gltfTransformVersion}`, '--version'],
    { capture: true },
  );
  const reportedVersion = result.stdout.match(/\d+\.\d+\.\d+/u)?.[0];
  if (reportedVersion !== gltfTransformVersion) {
    throw new Error(
      `Expected @gltf-transform/cli ${gltfTransformVersion}, received ${reportedVersion ?? 'unknown'}`,
    );
  }
}

function parseCsvLine(line) {
  const values = [];
  let value = '';
  let quoted = false;
  for (let index = 0; index < line.length; index += 1) {
    const character = line[index];
    if (character === '"') {
      if (quoted && line[index + 1] === '"') {
        value += '"';
        index += 1;
      } else quoted = !quoted;
    } else if (character === ',' && !quoted) {
      values.push(value);
      value = '';
    } else value += character;
  }
  values.push(value);
  return values;
}

async function validateWithOfficialValidator(outputPath) {
  const result = await runNpx(
    [
      '--yes',
      `@gltf-transform/cli@${gltfTransformVersion}`,
      'validate',
      toRepositoryPath(outputPath),
      '--format',
      'csv',
    ],
    { capture: true },
  );
  const rows = result.stdout.split(/\r?\n/u).slice(1).filter(Boolean).map(parseCsvLine);
  const counts = { errors: 0, warnings: 0, infos: 0, hints: 0 };
  for (const row of rows) {
    const severity = row[2]?.trim().toLowerCase();
    if (severity === 'error') counts.errors += 1;
    else if (severity === 'warning') counts.warnings += 1;
    else if (severity === 'information') counts.infos += 1;
    else if (severity === 'hint') counts.hints += 1;
  }
  if (counts.errors > 0) throw new Error(`Official validator reported ${counts.errors} errors`);
  return counts;
}

function compareBounds(original, output) {
  const referenceScale = Math.max(original.effectiveScale, output.effectiveScale, 1);
  const componentTolerance = Math.max(
    boundsTolerance.absolute,
    referenceScale * boundsTolerance.relative,
  );
  const centerDelta = original.center.map((value, axis) =>
    compactNumber(Math.abs(value - output.center[axis])),
  );
  const sizeDelta = original.size.map((value, axis) =>
    compactNumber(Math.abs(value - output.size[axis])),
  );
  const effectiveScaleDelta = compactNumber(
    Math.abs(original.effectiveScale - output.effectiveScale),
  );
  const maxExtentDelta = compactNumber(Math.abs(original.maxExtent - output.maxExtent));
  return {
    tolerance: {
      relative: boundsTolerance.relative,
      absolute: boundsTolerance.absolute,
      component: compactNumber(componentTolerance),
    },
    original,
    output,
    delta: { center: centerDelta, size: sizeDelta, effectiveScaleDelta, maxExtentDelta },
    centerPreserved: centerDelta.every(delta => delta <= componentTolerance),
    sizePreserved: sizeDelta.every(delta => delta <= componentTolerance),
    effectiveScalePreserved:
      effectiveScaleDelta <= componentTolerance && maxExtentDelta <= componentTolerance,
  };
}

function compareStructuralSummaries(original, output) {
  const bounds = compareBounds(original.bounds, output.bounds);
  const checks = {
    verticesEqual: original.vertices === output.vertices,
    trianglesEqual: original.triangles === output.triangles,
    primitivesEqual: original.primitives === output.primitives,
    meshNamesPreserved: original.signatures.meshNamesSha256 === output.signatures.meshNamesSha256,
    nodeNamesPreserved: original.signatures.nodeNamesSha256 === output.signatures.nodeNamesSha256,
    materialsPreserved: original.signatures.materialsSha256 === output.signatures.materialsSha256,
    embeddedImagesPreserved: original.signatures.imagesSha256 === output.signatures.imagesSha256,
    animationsPreserved:
      original.signatures.animationsSha256 === output.signatures.animationsSha256,
    skinJointSetsPreserved:
      original.signatures.skinJointSetsSha256 === output.signatures.skinJointSetsSha256,
    weightComponentTypesPreserved:
      hashJson(
        Object.fromEntries(
          Object.entries(original.attributeComponentTypes).filter(([semantic]) =>
            semantic.startsWith('WEIGHTS_'),
          ),
        ),
      ) ===
      hashJson(
        Object.fromEntries(
          Object.entries(output.attributeComponentTypes).filter(([semantic]) =>
            semantic.startsWith('WEIGHTS_'),
          ),
        ),
      ),
    weightValuesPreserved: original.signatures.weightsSha256 === output.signatures.weightsSha256,
    quantizationExtensionRequired: output.extensionsRequired.includes('KHR_mesh_quantization'),
    boundsCenterPreserved: bounds.centerPreserved,
    boundsSizePreserved: bounds.sizePreserved,
    effectiveScalePreserved: bounds.effectiveScalePreserved,
  };
  const failed = Object.entries(checks)
    .filter(([, passed]) => !passed)
    .map(([name]) => name);
  if (failed.length > 0) throw new Error(`Structural validation failed: ${failed.join(', ')}`);
  return { ...checks, bounds };
}

function chromeCandidates() {
  return [
    process.env.CHROME_PATH,
    process.platform === 'win32'
      ? 'C:\\Program Files\\Google\\Chrome\\Application\\chrome.exe'
      : null,
    process.platform === 'win32'
      ? 'C:\\Program Files (x86)\\Google\\Chrome\\Application\\chrome.exe'
      : null,
    process.platform === 'darwin'
      ? '/Applications/Google Chrome.app/Contents/MacOS/Google Chrome'
      : null,
    process.platform === 'linux' ? '/usr/bin/google-chrome' : null,
    process.platform === 'linux' ? '/usr/bin/chromium' : null,
  ].filter(Boolean);
}

async function findChrome() {
  for (const candidate of chromeCandidates()) if (await exists(candidate)) return candidate;
  throw new Error('Chrome was not found. Set CHROME_PATH to run GLTFLoader validation.');
}

async function verifyLoaderEnvironment() {
  const packageJson = JSON.parse(await readFile(path.join(repositoryRoot, 'package.json'), 'utf8'));
  if (packageJson.dependencies?.three !== threeVersion) {
    throw new Error(
      `Expected project dependency three@${threeVersion}, found ${packageJson.dependencies?.three ?? 'missing'}`,
    );
  }
  const loaderPath = path.join(
    repositoryRoot,
    'node_modules',
    'three',
    'examples',
    'jsm',
    'loaders',
    'GLTFLoader.js',
  );
  if (!(await exists(loaderPath))) {
    throw new Error(
      'Three.js is not installed. Run the project dependency installation before run.',
    );
  }
  await findChrome();
}

function contentType(filePath) {
  return (
    {
      '.glb': 'model/gltf-binary',
      '.html': 'text/html; charset=utf-8',
      '.js': 'text/javascript; charset=utf-8',
      '.mjs': 'text/javascript; charset=utf-8',
    }[path.extname(filePath).toLowerCase()] ?? 'application/octet-stream'
  );
}

async function createEvidenceServer(port) {
  const server = createServer(async (request, response) => {
    try {
      const url = new URL(request.url, `http://${request.headers.host}`);
      const requestedPath = decodeURIComponent(url.pathname).replace(/^\/+/, '');
      const filePath = path.resolve(repositoryRoot, requestedPath);
      assertInside(repositoryRoot, filePath, 'Requested file');
      const fileStat = await stat(filePath);
      if (!fileStat.isFile()) throw new Error('Not a file');
      const body = await readFile(filePath);
      response.writeHead(200, {
        'Content-Type': contentType(filePath),
        'Content-Length': body.length,
        'Cache-Control': 'no-store',
      });
      response.end(body);
    } catch {
      response.writeHead(404);
      response.end('Not found');
    }
  });
  await new Promise((resolve, reject) => {
    server.once('error', reject);
    server.listen(port, '127.0.0.1', resolve);
  });
  return server;
}

function wait(milliseconds) {
  return new Promise(resolve => setTimeout(resolve, milliseconds));
}

async function waitForJsonEndpoint(port) {
  for (let attempt = 0; attempt < 120; attempt += 1) {
    try {
      const response = await fetch(`http://127.0.0.1:${port}/json/list`);
      if (response.ok) return response.json();
    } catch {
      // Chrome has not opened the debugging endpoint yet.
    }
    await wait(250);
  }
  throw new Error(`Chrome DevTools endpoint did not open on port ${port}`);
}

function connectCdp(webSocketDebuggerUrl) {
  const socket = new WebSocket(webSocketDebuggerUrl);
  const pending = new Map();
  let nextId = 1;
  const opened = new Promise((resolve, reject) => {
    socket.addEventListener('open', resolve, { once: true });
    socket.addEventListener('error', reject, { once: true });
  });
  socket.addEventListener('message', event => {
    const message = JSON.parse(event.data);
    if (!message.id || !pending.has(message.id)) return;
    const { resolve, reject } = pending.get(message.id);
    pending.delete(message.id);
    if (message.error) reject(new Error(message.error.message));
    else resolve(message.result);
  });
  return {
    opened,
    close: () => socket.close(),
    send(method, params = {}) {
      const id = nextId;
      nextId += 1;
      return new Promise((resolve, reject) => {
        pending.set(id, { resolve, reject });
        socket.send(JSON.stringify({ id, method, params }));
      });
    },
  };
}

function repositoryUrl(filePath) {
  return `/${toRepositoryPath(filePath)
    .split('/')
    .map(segment => encodeURIComponent(segment))
    .join('/')}`;
}

async function validateWithGltfLoader(pairs) {
  const chromePath = await findChrome();
  const serverPort = Number(process.env.T08_3_SERVER_PORT ?? 43183);
  const debugPort = Number(process.env.T08_3_DEBUG_PORT ?? 9330);
  const profile = path.join(os.tmpdir(), `t08-3-cdp-${process.pid}-${Date.now()}`);
  const server = await createEvidenceServer(serverPort);
  const browser = spawn(
    chromePath,
    [
      '--headless=new',
      '--no-first-run',
      '--no-default-browser-check',
      '--enable-unsafe-swiftshader',
      `--user-data-dir=${profile}`,
      `--remote-debugging-port=${debugPort}`,
      'about:blank',
    ],
    { stdio: 'ignore', windowsHide: true },
  );
  let cdp;
  try {
    const targets = await waitForJsonEndpoint(debugPort);
    const target = targets.find(candidate => candidate.type === 'page');
    if (!target) throw new Error('Chrome did not expose a page target');
    cdp = connectCdp(target.webSocketDebuggerUrl);
    await cdp.opened;
    await cdp.send('Page.enable');
    await cdp.send('Runtime.enable');
    const results = new Map();
    for (const pair of pairs) {
      const token = sha256(`${pair.model}:${Date.now()}`).slice(0, 16);
      const query = new URLSearchParams({
        original: repositoryUrl(pair.originalPath),
        output: repositoryUrl(pair.outputPath),
        token,
      });
      await cdp.send('Page.navigate', {
        url: `http://127.0.0.1:${serverPort}/${toRepositoryPath(loaderPagePath)}?${query}`,
      });
      let ready = null;
      for (let attempt = 0; attempt < 240; attempt += 1) {
        const evaluation = await cdp.send('Runtime.evaluate', {
          expression: `window.__T08_3_RESULT__?.token === ${JSON.stringify(token)} ? (document.body?.dataset?.ready ?? null) : null`,
          returnByValue: true,
        });
        ready = evaluation.result.value;
        if (ready === 'true' || ready === 'error') break;
        await wait(250);
      }
      const evaluation = await cdp.send('Runtime.evaluate', {
        expression: 'window.__T08_3_RESULT__ ?? null',
        returnByValue: true,
      });
      const result = evaluation.result.value;
      if (ready !== 'true' || !result?.original?.loaded || !result?.output?.loaded) {
        throw new Error(`GLTFLoader failed for ${pair.model}: ${JSON.stringify(result)}`);
      }
      results.set(pair.model, result);
    }
    return results;
  } finally {
    cdp?.close();
    if (!browser.killed) browser.kill();
    if (browser.exitCode === null) {
      await Promise.race([new Promise(resolve => browser.once('exit', resolve)), wait(5000)]);
    }
    await new Promise(resolve => server.close(resolve));
    const temporaryRoot = path.resolve(os.tmpdir());
    assertInside(temporaryRoot, profile, 'Chrome profile');
    try {
      await rm(profile, { recursive: true, force: true, maxRetries: 10, retryDelay: 250 });
    } catch (error) {
      console.warn(
        `Chrome validation passed, but its temporary profile could not be removed: ${error instanceof Error ? error.message : String(error)}`,
      );
    }
  }
}

async function persistManifest(manifest) {
  await writeAtomic(manifestPath, `${JSON.stringify(manifest, null, 2)}\n`);
}

async function generateOutput(model, manifest) {
  const outputPath = outputPathFor(model.model);
  const outputRelativePath = toRepositoryPath(outputPath);
  if (await exists(outputPath)) {
    throw new Error(`Refusing to overwrite existing output: ${outputRelativePath}`);
  }

  await noSymlinks(repositoryRoot, outputPath);
  await mkdir(path.dirname(outputPath), { recursive: true });
  const temporaryPath = temporaryOutputPathFor(model.model);
  assertInside(generatedRoot, temporaryPath, 'Temporary output');
  await noSymlinks(repositoryRoot, temporaryPath);
  try {
    await rm(temporaryPath, { force: true });
    await runNpx(quantizeCliArguments(model.model, toRepositoryPath(temporaryPath)));
    await rename(temporaryPath, outputPath);
  } catch (error) {
    await rm(temporaryPath, { force: true });
    throw new Error(
      `Unable to quantize ${model.model}: ${error instanceof Error ? error.message : String(error)}`,
      { cause: error },
    );
  }
  const outputBuffer = await readFile(outputPath);
  manifest.outputs[model.model] = {
    originalSha256: model.sha256,
    output: outputRelativePath,
    outputSha256: sha256(outputBuffer),
  };
  await persistManifest(manifest);
  return { outputPath, outputBuffer, status: 'generated' };
}

async function inspectOutput(model, outputPath, outputBuffer) {
  const document = parseGlb(outputBuffer, toRepositoryPath(outputPath));
  const images = await inspectImages(document, outputPath);
  const output = summarize(document, outputBuffer, images);
  const comparison = compareStructuralSummaries(model, output);
  const validator = await validateWithOfficialValidator(outputPath);
  return { output, comparison, validator };
}

async function verifyOriginalsUnchanged(analysis) {
  await verifyCorpus(scope);
  const changed = [];
  for (const model of analysis.models) {
    const currentHash = sha256(await readFile(path.resolve(repositoryRoot, model.model)));
    if (currentHash !== model.sha256) changed.push(model.model);
  }
  if (changed.length > 0) {
    throw new Error(`Original GLB files changed during the run: ${changed.join(', ')}`);
  }
}

function buildRunMarkdown(report) {
  const rows = report.models.map(model => [
    escapeCell(model.model),
    escapeCell(model.profile),
    model.action,
    escapeCell(model.reason),
    formatBytes(model.originalBytes),
    model.outputBytes === null ? '\u2014' : formatBytes(model.outputBytes),
    model.reductionPercent === null ? '\u2014' : `${model.reductionPercent.toFixed(2)}%`,
    model.status,
  ]);
  return `# Approved corpus optimization run report

## Summary

- Models discovered: ${report.summary.discovered}
- Quantized: ${report.summary.quantized}
- Skipped: ${report.summary.skipped}
- Manual review: ${report.summary.manualReview}
- Original size of processed models: ${formatBytes(report.summary.processedOriginalBytes)}
- Output size: ${formatBytes(report.summary.processedOutputBytes)}
- Reduction: ${formatBytes(report.summary.reductionBytes)} (${report.summary.reductionPercent.toFixed(2)}%)
- Original inventory unchanged: ${report.summary.originalsUnchanged ? 'yes' : 'no'}

${markdownTable(
  ['Model', 'Profile', 'Action', 'Reason', 'Original', 'Output', 'Reduction', 'Status'],
  rows,
  [4, 5, 6],
)}
`;
}

async function processCandidates(analysis, candidates) {
  await verifyToolVersion();
  await verifyLoaderEnvironment();
  const manifest = { context: scope.context, configurationSha256, toolConfiguration, outputs: {} };
  const processed = [];
  const loaderPairs = [];
  for (const model of candidates) {
    try {
      const generated = await generateOutput(model, manifest);
      const validation = await inspectOutput(model, generated.outputPath, generated.outputBuffer);
      processed.push({ model, generated, validation });
      loaderPairs.push({
        model: model.model,
        originalPath: path.resolve(repositoryRoot, model.model),
        outputPath: generated.outputPath,
      });
    } catch (error) {
      throw new Error(
        `Run failed for ${model.model}: ${error instanceof Error ? error.message : String(error)}`,
        { cause: error },
      );
    }
  }
  const loaderResults = await validateWithGltfLoader(loaderPairs);
  await verifyOriginalsUnchanged(analysis);
  return { processed, loaderResults };
}

// The sample reproduces the T-08.3.1 corrective check on its three reference models.
// They are ordinary frontend assets, so they can legitimately disappear from the corpus.
export function correctiveSampleCandidates(models) {
  const modelByPath = new Map(models.map(model => [model.model, model]));
  const missing = correctiveSampleModels.filter(modelPath => !modelByPath.has(modelPath));
  if (missing.length) {
    throw new Error(
      `Sample mode needs the T-08.3.1 reference models, which are no longer in the current corpus: ${missing.join(', ')}. Use "run" for the current corpus, or choose new reference models in correctiveSampleModels.`,
    );
  }
  const unsuitable = correctiveSampleModels.filter(
    modelPath => modelByPath.get(modelPath).action !== 'quantize',
  );
  if (unsuitable.length) {
    throw new Error(
      `Sample mode reference models are no longer classified "quantize": ${unsuitable.join(', ')}`,
    );
  }
  return correctiveSampleModels.map(modelPath => modelByPath.get(modelPath));
}

async function runCorrectiveSample(analysis) {
  const candidates = correctiveSampleCandidates(analysis.models);
  const { processed, loaderResults } = await processCandidates(analysis, candidates);
  const models = processed.map(({ model, generated, validation }) => {
    const reductionBytes = model.fileBytes - validation.output.fileBytes;
    return {
      model: model.model,
      originalBytes: model.fileBytes,
      output: toRepositoryPath(generated.outputPath),
      outputBytes: validation.output.fileBytes,
      reductionBytes,
      reductionPercent: (reductionBytes / model.fileBytes) * 100,
      validator: validation.validator,
      structuralChecks: validation.comparison,
      loader: loaderResults.get(model.model),
      status: 'passed',
    };
  });
  const report = {
    context: scope.context,
    analysisSha256: hashJson(analysis),
    generatedAt: new Date().toISOString(),
    configurationSha256,
    boundsTolerance,
    toolConfiguration,
    summary: {
      requested: correctiveSampleModels.length,
      passed: models.length,
      failed: 0,
      originalsUnchanged: true,
    },
    models,
  };
  await writeAtomic(sampleReportPath, `${JSON.stringify(report, null, 2)}\n`);
  await formatGeneratedReports([sampleReportPath]);
  return report;
}

async function runApprovedCandidates(analysis) {
  const candidates = analysis.models.filter(item => item.action === 'quantize');
  const { processed, loaderResults } = await processCandidates(analysis, candidates);

  const processedByModel = new Map(processed.map(item => [item.model.model, item]));
  const models = analysis.models.map(model => {
    const processedModel = processedByModel.get(model.model);
    if (!processedModel) {
      return {
        model: model.model,
        profile: model.profile,
        action: model.action,
        reason: model.reason,
        originalBytes: model.fileBytes,
        originalSha256: model.sha256,
        output: null,
        outputBytes: null,
        outputSha256: null,
        reductionBytes: null,
        reductionPercent: null,
        status: model.action === 'manual-review' ? 'manual-review' : 'skipped',
      };
    }
    const { generated, validation } = processedModel;
    const reductionBytes = model.fileBytes - validation.output.fileBytes;
    return {
      model: model.model,
      profile: model.profile,
      action: model.action,
      reason: model.reason,
      originalBytes: model.fileBytes,
      originalSha256: model.sha256,
      output: toRepositoryPath(generated.outputPath),
      outputBytes: validation.output.fileBytes,
      outputSha256: validation.output.sha256,
      reductionBytes,
      reductionPercent: (reductionBytes / model.fileBytes) * 100,
      status: generated.status,
      validator: validation.validator,
      structuralChecks: validation.comparison,
      loader: loaderResults.get(model.model),
      skinning: {
        originalSkins: model.skins,
        outputSkins: validation.output.skins,
        originalJoints: model.joints,
        outputJoints: validation.output.joints,
      },
    };
  });
  const quantized = models.filter(model => model.action === 'quantize');
  const processedOriginalBytes = quantized.reduce((total, model) => total + model.originalBytes, 0);
  const processedOutputBytes = quantized.reduce(
    (total, model) => total + (model.outputBytes ?? 0),
    0,
  );
  const report = {
    context: scope.context,
    analysisSha256: hashJson(analysis),
    generatedAt: new Date().toISOString(),
    inventorySha256: analysis.inventorySha256,
    configurationSha256,
    toolConfiguration,
    summary: {
      discovered: models.length,
      quantized: quantized.length,
      skipped: models.filter(model => model.status === 'skipped').length,
      manualReview: models.filter(model => model.status === 'manual-review').length,
      processedOriginalBytes,
      processedOutputBytes,
      reductionBytes: processedOriginalBytes - processedOutputBytes,
      reductionPercent:
        ((processedOriginalBytes - processedOutputBytes) / processedOriginalBytes) * 100,
      originalsUnchanged: true,
    },
    models,
  };
  await writeAtomic(runReportJsonPath, `${JSON.stringify(report, null, 2)}\n`);
  await writeAtomic(runReportMarkdownPath, buildRunMarkdown(report));
  await formatGeneratedReports([runReportJsonPath, runReportMarkdownPath]);
  return report;
}

function printHelp() {
  console.log(`Usage:
  node scripts/3d/optimize-glb-corpus.mjs analyze --run-id <new-id>
  node scripts/3d/optimize-glb-corpus.mjs dry-run [--run-id <planned-id>]
  node scripts/3d/optimize-glb-corpus.mjs sample --confirm-run --run-id <new-id>
  node scripts/3d/optimize-glb-corpus.mjs run --confirm-run --run-id <new-id>

analyze  Writes compact JSON and Markdown analysis reports. Does not generate GLB files.
dry-run Prints the exact action planned for every discovered GLB. Writes nothing.
sample   Quantizes and validates only the three T-08.3.1 corrective sample models.
run      Quantizes approved candidates and validates outputs. Requires --confirm-run.`);
}

async function main() {
  const [mode, ...flags] = process.argv.slice(2);
  if (!['analyze', 'dry-run', 'sample', 'run'].includes(mode)) {
    printHelp();
    process.exitCode = mode ? 1 : 0;
  } else {
    if (['run', 'sample'].includes(mode) && !flags.includes('--confirm-run')) {
      throw new Error('Refusing to run without the explicit --confirm-run flag');
    }
    const analysis = await analyzeCorpus();
    if (mode === 'sample') correctiveSampleCandidates(analysis.models);
    if (mode !== 'dry-run') {
      await initializeRun(scope);
      await writeAtomic(analysisJsonPath, `${JSON.stringify(analysis, null, 2)}\n`);
    }
    if (mode === 'analyze') {
      await writeAtomic(analysisMarkdownPath, buildAnalysisMarkdown(analysis));
      await formatGeneratedReports([analysisJsonPath, analysisMarkdownPath]);
      console.log(
        `Analyzed ${analysis.discoveredModels} GLB files (${analysis.totalBytes} bytes).`,
      );
      console.log(`Report: ${toRepositoryPath(analysisJsonPath)}`);
      console.log(`Proposal: ${toRepositoryPath(analysisMarkdownPath)}`);
      console.log(`Actions: ${JSON.stringify(actionCounts(analysis.models))}`);
    } else if (mode === 'dry-run') {
      printDryRun(analysis);
    } else {
      if (mode === 'sample') {
        const report = await runCorrectiveSample(analysis);
        console.log(`Corrective sample completed: ${JSON.stringify(report.summary)}`);
      } else {
        const report = await runApprovedCandidates(analysis);
        console.log(`Run completed: ${JSON.stringify(report.summary)}`);
      }
    }
  }
}
if (process.argv[1] && path.resolve(process.argv[1]) === fileURLToPath(import.meta.url))
  await main();
