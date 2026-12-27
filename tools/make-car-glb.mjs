#!/usr/bin/env node
// Generates tools/sample-car/car.glb: a small, valid glTF 2.0 binary of the number 07
// car, built from the same tapered segments as vehicle/CarMeshFactory.kt.
//
// It exists so the gltfio loading path in vehicle/PlayerCar.kt can be exercised
// before you have a production model. To try it:
//
//     node tools/make-car-glb.mjs
//     cp tools/sample-car/car.glb app/src/main/assets/models/car.glb
//
// The file follows the contract PlayerCar expects: +Y up, nose toward +Z, nodes
// named wheel_fl / wheel_fr / wheel_rl / wheel_rr, and a material called "taillight".
// No dependencies: the PNG encoder and GLB writer are below.
import fs from "node:fs";
import path from "node:path";
import zlib from "node:zlib";
import { fileURLToPath } from "node:url";

const OUT = path.join(path.dirname(fileURLToPath(import.meta.url)), "sample-car", "car.glb");

// ------------------------------------------------------------------ mesh builder

class Mesh {
  constructor() {
    this.pos = []; this.nrm = []; this.uv = []; this.idx = [];
    this.fixedUv = null;
  }
  // Authoring space matches the Kotlin code (nose toward -Z). glTF wants the nose on
  // +Z, so every vertex is rotated 180 degrees about Y on the way in (x,z -> -x,-z).
  vertex(p, n, uv) {
    this.pos.push(-p[0], p[1], -p[2]);
    this.nrm.push(-n[0], n[1], -n[2]);
    const t = this.fixedUv ?? uv;
    this.uv.push(t[0], t[1]);
    return this.pos.length / 3 - 1;
  }
  // a = bottom-left, b = bottom-right, c = top-right, d = top-left (counter-clockwise from the front)
  quad(a, b, c, d, uvs = [[0, 0], [1, 0], [1, 1], [0, 1]]) {
    const e1 = sub(b, a);
    let n = cross(e1, sub(d, a));
    if (len(n) < 1e-9) n = cross(e1, sub(c, b));
    if (len(n) < 1e-9) return;
    n = norm(n);
    const i = [a, b, c, d].map((p, k) => this.vertex(p, n, uvs[k]));
    this.idx.push(i[0], i[1], i[2], i[0], i[2], i[3]);
  }
  hexa(p) {
    const f = (a, b, c, d) => this.quad(p[a], p[b], p[c], p[d]);
    f(1, 0, 4, 5); f(3, 2, 6, 7); f(2, 1, 5, 6); f(0, 3, 7, 4); f(7, 6, 5, 4); f(0, 1, 2, 3);
  }
  box(cx, cy, cz, hx, hy, hz) {
    this.hexa([
      [cx - hx, cy - hy, cz - hz], [cx + hx, cy - hy, cz - hz], [cx + hx, cy - hy, cz + hz], [cx - hx, cy - hy, cz + hz],
      [cx - hx, cy + hy, cz - hz], [cx + hx, cy + hy, cz - hz], [cx + hx, cy + hy, cz + hz], [cx - hx, cy + hy, cz + hz],
    ]);
  }
  seg(z0, z1, yb0, yb1, yt0, yt1, wb0, wb1, wt0, wt1, x = 0) {
    this.hexa([
      [x - wb0, yb0, z0], [x + wb0, yb0, z0], [x + wb1, yb1, z1], [x - wb1, yb1, z1],
      [x - wt0, yt0, z0], [x + wt0, yt0, z0], [x + wt1, yt1, z1], [x - wt1, yt1, z1],
    ]);
  }
  cylinderX(radius, halfWidth, segments, side = true) {
    const TAU = Math.PI * 2;
    if (side) {
      const base = this.pos.length / 3;
      for (let i = 0; i <= segments; i++) {
        const a = (i / segments) * TAU, y = Math.cos(a), z = Math.sin(a);
        this.vertex([-halfWidth, y * radius, z * radius], [0, y, z], [0, i / segments]);
        this.vertex([halfWidth, y * radius, z * radius], [0, y, z], [1, i / segments]);
      }
      for (let i = 0; i < segments; i++) {
        const l0 = base + i * 2, r0 = l0 + 1, l1 = l0 + 2, r1 = l0 + 3;
        this.idx.push(l0, r1, r0, l0, l1, r1);
      }
    }
    for (const s of [1, -1]) {
      const c = this.vertex([halfWidth * s, 0, 0], [s, 0, 0], [0.5, 0.5]);
      const ring = this.pos.length / 3;
      for (let i = 0; i <= segments; i++) {
        const a = (i / segments) * TAU, y = Math.cos(a), z = Math.sin(a);
        this.vertex([halfWidth * s, y * radius, z * radius], [s, 0, 0], [0.5 + 0.5 * z, 0.5 + 0.5 * y]);
      }
      for (let i = 0; i < segments; i++) {
        if (s > 0) this.idx.push(c, ring + i, ring + i + 1);
        else this.idx.push(c, ring + i + 1, ring + i);
      }
    }
  }
}
const sub = (a, b) => [a[0] - b[0], a[1] - b[1], a[2] - b[2]];
const cross = (a, b) => [a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0]];
const len = (a) => Math.hypot(a[0], a[1], a[2]);
const norm = (a) => { const l = len(a); return [a[0] / l, a[1] / l, a[2] / l]; };

// ------------------------------------------------------------------ car geometry

const PLAIN = [0.25, 0.25];
const NUMBER = [0.52, 0.02, 0.98, 0.48];   // u0, vTop, u1, vBottom
const STRIPES = [0.02, 0.52, 0.48, 0.98];
const rect = (r) => [[r[0], r[3]], [r[2], r[3]], [r[2], r[1]], [r[0], r[1]]];

const paint = new Mesh();
paint.fixedUv = PLAIN;
paint.seg(-2.2, -1.7, 0.22, 0.2, 0.42, 0.58, 0.8, 0.93, 0.74, 0.9);
paint.seg(-1.7, -0.6, 0.2, 0.2, 0.58, 0.72, 0.93, 0.95, 0.9, 0.93);
paint.seg(-0.6, 1.2, 0.2, 0.2, 0.72, 0.78, 0.95, 0.96, 0.93, 0.94);
paint.seg(1.2, 2.2, 0.2, 0.26, 0.78, 0.7, 0.96, 0.88, 0.94, 0.84);
paint.seg(0.1, 0.95, 1.12, 1.09, 1.17, 1.14, 0.66, 0.64, 0.62, 0.6);
for (const s of [-1, 1]) {
  paint.seg(-1.85, -0.85, 0.56, 0.66, 0.66, 0.76, 0.16, 0.16, 0.13, 0.13, s * 0.8);
  paint.seg(0.8, 1.85, 0.7, 0.72, 0.84, 0.8, 0.17, 0.17, 0.14, 0.14, s * 0.8);
}
paint.fixedUv = null;
paint.quad([-0.42, 1.165, 0.94], [0.42, 1.165, 0.94], [0.42, 1.185, 0.12], [-0.42, 1.185, 0.12], rect(NUMBER));
paint.quad([-0.5, 0.592, -1.7], [0.5, 0.592, -1.7], [0.5, 0.432, -2.19], [-0.5, 0.432, -2.19], rect(STRIPES));
paint.quad([-0.5, 0.732, -0.6], [0.5, 0.732, -0.6], [0.5, 0.592, -1.7], [-0.5, 0.592, -1.7], rect(STRIPES));
paint.quad([-0.5, 0.712, 2.19], [0.5, 0.712, 2.19], [0.5, 0.765, 1.64], [-0.5, 0.765, 1.64], rect(STRIPES));
paint.quad([0.968, 0.27, 0.62], [0.968, 0.27, 0.16], [0.968, 0.71, 0.16], [0.968, 0.71, 0.62], rect(NUMBER));
paint.quad([-0.968, 0.27, 0.16], [-0.968, 0.27, 0.62], [-0.968, 0.71, 0.62], [-0.968, 0.71, 0.16], rect(NUMBER));

const carbon = new Mesh();
carbon.box(0, 0.17, -2.08, 0.99, 0.035, 0.22);
carbon.box(0, 0.25, 2.12, 0.8, 0.09, 0.12);
for (const s of [-1, 1]) {
  carbon.box(s * 0.975, 0.22, 0.05, 0.035, 0.07, 0.95);
  carbon.box(s * 0.62, 0.93, 1.95, 0.035, 0.13, 0.1);
  carbon.box(s * 1.02, 0.82, -0.42, 0.09, 0.045, 0.06);
  carbon.box(s * 0.92, 1.1, 2.02, 0.02, 0.1, 0.21);
}
carbon.seg(1.84, 2.22, 1.05, 1.07, 1.085, 1.11, 0.92, 0.92, 0.92, 0.92);
carbon.box(0, 0.36, -2.19, 0.52, 0.09, 0.03);
carbon.box(0, 0.47, 2.19, 0.86, 0.1, 0.03);

const glass = new Mesh();
glass.seg(-0.58, 0.12, 0.72, 0.74, 0.735, 1.13, 0.84, 0.84, 0.82, 0.66);
glass.seg(0.12, 0.93, 0.74, 0.76, 1.13, 1.1, 0.84, 0.84, 0.66, 0.64);
glass.seg(0.93, 1.62, 0.76, 0.77, 1.1, 0.8, 0.84, 0.84, 0.64, 0.78);

const head = new Mesh();
for (const s of [-1, 1]) head.seg(-2.215, -1.98, 0.46, 0.52, 0.5, 0.565, 0.14, 0.15, 0.14, 0.15, s * 0.6);

const tail = new Mesh();
tail.box(0, 0.63, 2.205, 0.8, 0.022, 0.02);
for (const s of [-1, 1]) tail.box(s * 0.66, 0.63, 2.21, 0.16, 0.05, 0.02);

const tyre = new Mesh();
tyre.cylinderX(0.34, 0.14, 20);
const rim = new Mesh();
rim.cylinderX(0.235, 0.146, 14, false);
const spokes = new Mesh();
spokes.box(0, 0, 0, 0.15, 0.215, 0.035);
spokes.box(0, 0, 0, 0.15, 0.035, 0.215);

// ------------------------------------------------------------------ livery texture (PNG)

function liveryPng(size = 256) {
  const px = Buffer.alloc(size * size * 4);
  const half = size / 2;
  const yellow = [255, 196, 0], black = [14, 14, 16], white = [245, 245, 240];
  const segDist = (x, y, ax, ay, bx, by) => {
    const vx = bx - ax, vy = by - ay;
    const t = Math.max(0, Math.min(1, ((x - ax) * vx + (y - ay) * vy) / (vx * vx + vy * vy)));
    return Math.hypot(x - ax - vx * t, y - ay - vy * t);
  };
  for (let y = 0; y < size; y++) for (let x = 0; x < size; x++) {
    let c = yellow;
    if (x >= half && y < half) {
      const cx = half * 1.5, cy = half * 0.5, d = Math.hypot(x - cx, y - cy);
      if (d < half * 0.44) c = black;
      if (d < half * 0.37) c = white;
      const k = half / 128;
      // "0": elliptical ring, "7": bar + diagonal stroke
      const ex = (x - (cx - 17 * k)) / (13 * k), ey = (y - cy) / (21 * k), e = Math.hypot(ex, ey);
      if (e < 1 && e > 0.56) c = black;
      if (segDist(x, y, cx + 4 * k, cy - 18 * k, cx + 30 * k, cy - 18 * k) < 3.6 * k) c = black;
      if (segDist(x, y, cx + 30 * k, cy - 18 * k, cx + 13 * k, cy + 20 * k) < 3.6 * k) c = black;
    } else if (x < half && y >= half) {
      const u = x / half;
      if ((u > 0.3 && u < 0.46) || (u > 0.54 && u < 0.7)) c = black;
    } else if (x >= half && y >= half) c = black;
    px.set([c[0], c[1], c[2], 255], (y * size + x) * 4);
  }
  // PNG: signature, IHDR, IDAT (filter 0 per scanline), IEND
  const raw = Buffer.alloc((size * 4 + 1) * size);
  for (let y = 0; y < size; y++) px.copy(raw, y * (size * 4 + 1) + 1, y * size * 4, (y + 1) * size * 4);
  const table = new Uint32Array(256).map((_, n) => { let c = n; for (let k = 0; k < 8; k++) c = c & 1 ? 0xedb88320 ^ (c >>> 1) : c >>> 1; return c >>> 0; });
  const crc = (buf) => { let c = 0xffffffff; for (const b of buf) c = table[(c ^ b) & 0xff] ^ (c >>> 8); return (c ^ 0xffffffff) >>> 0; };
  const chunk = (type, data) => {
    const body = Buffer.concat([Buffer.from(type, "ascii"), data]);
    const out = Buffer.alloc(body.length + 8);
    out.writeUInt32BE(data.length, 0); body.copy(out, 4); out.writeUInt32BE(crc(body), body.length + 4);
    return out;
  };
  const ihdr = Buffer.alloc(13);
  ihdr.writeUInt32BE(size, 0); ihdr.writeUInt32BE(size, 4); ihdr[8] = 8; ihdr[9] = 6;
  return Buffer.concat([Buffer.from([137, 80, 78, 71, 13, 10, 26, 10]), chunk("IHDR", ihdr), chunk("IDAT", zlib.deflateSync(raw, { level: 9 })), chunk("IEND", Buffer.alloc(0))]);
}

// ------------------------------------------------------------------ glTF assembly

const bin = [];
let binLength = 0;
const bufferViews = [], accessors = [];
function addView(buffer, target) {
  const pad = (4 - (binLength % 4)) % 4;
  if (pad) { bin.push(Buffer.alloc(pad)); binLength += pad; }
  bufferViews.push({ buffer: 0, byteOffset: binLength, byteLength: buffer.length, ...(target ? { target } : {}) });
  bin.push(buffer); binLength += buffer.length;
  return bufferViews.length - 1;
}
function addAccessor(array, type, componentType, target, withBounds = false) {
  const comps = { SCALAR: 1, VEC2: 2, VEC3: 3 }[type];
  const typed = componentType === 5126 ? new Float32Array(array) : new Uint16Array(array);
  const acc = { bufferView: addView(Buffer.from(typed.buffer), target), componentType, count: array.length / comps, type };
  if (withBounds) {
    acc.min = [Infinity, Infinity, Infinity]; acc.max = [-Infinity, -Infinity, -Infinity];
    for (let i = 0; i < typed.length; i++) { acc.min[i % 3] = Math.min(acc.min[i % 3], typed[i]); acc.max[i % 3] = Math.max(acc.max[i % 3], typed[i]); }
  }
  accessors.push(acc);
  return accessors.length - 1;
}
const primitive = (mesh, material) => ({
  attributes: {
    POSITION: addAccessor(mesh.pos, "VEC3", 5126, 34962, true),
    NORMAL: addAccessor(mesh.nrm, "VEC3", 5126, 34962),
    TEXCOORD_0: addAccessor(mesh.uv, "VEC2", 5126, 34962),
  },
  indices: addAccessor(mesh.idx, "SCALAR", 5123, 34963),
  material,
});

const solid = (name, rgb, metallic, roughness, extra = {}) => ({
  name, pbrMetallicRoughness: { baseColorFactor: [...rgb, 1], metallicFactor: metallic, roughnessFactor: roughness }, ...extra,
});
const materials = [
  {
    name: "paint_07",
    pbrMetallicRoughness: { baseColorTexture: { index: 0 }, metallicFactor: 0.6, roughnessFactor: 0.38 },
    extensions: { KHR_materials_clearcoat: { clearcoatFactor: 1, clearcoatRoughnessFactor: 0.06 } },
  },
  solid("carbon", [0.03, 0.03, 0.035], 0.2, 0.35),
  solid("glass", [0.02, 0.03, 0.05], 0, 0.06),
  solid("headlight", [0.1, 0.1, 0.1], 0, 0.3, { emissiveFactor: [1, 0.95, 0.82] }),
  solid("taillight", [0.05, 0, 0], 0, 0.3, { emissiveFactor: [1, 0.07, 0.04] }),
  solid("tyre", [0.022, 0.022, 0.024], 0, 0.92),
  solid("rim_chrome", [0.92, 0.92, 0.95], 1, 0.12),
  solid("spoke", [0.05, 0.05, 0.06], 0.5, 0.4),
];

const meshes = [
  { name: "body", primitives: [primitive(paint, 0), primitive(carbon, 1), primitive(glass, 2), primitive(head, 3), primitive(tail, 4)] },
  { name: "wheel", primitives: [primitive(tyre, 5), primitive(rim, 6), primitive(spokes, 7)] },
];
const imageView = addView(liveryPng());

// wheel positions after the 180 degree turn: front axle on +Z, the car's left side on +X
const wheel = (name, x, z) => ({ name, mesh: 1, translation: [x, 0.34, z] });
const nodes = [
  { name: "car", children: [1, 2, 3, 4, 5] },
  { name: "body", mesh: 0 },
  wheel("wheel_fl", 0.83, 1.36),
  wheel("wheel_fr", -0.83, 1.36),
  wheel("wheel_rl", 0.83, -1.3),
  wheel("wheel_rr", -0.83, -1.3),
];

const gltf = {
  asset: { version: "2.0", generator: "neon-rush tools/make-car-glb.mjs" },
  extensionsUsed: ["KHR_materials_clearcoat"],
  scene: 0,
  scenes: [{ name: "Scene", nodes: [0] }],
  nodes, meshes, materials,
  textures: [{ sampler: 0, source: 0 }],
  samplers: [{ magFilter: 9729, minFilter: 9987, wrapS: 10497, wrapT: 10497 }],
  images: [{ name: "livery_07", mimeType: "image/png", bufferView: imageView }],
  accessors, bufferViews,
  buffers: [{ byteLength: 0 }],
};

const pad4 = (buf, fill) => (buf.length % 4 ? Buffer.concat([buf, Buffer.alloc(4 - (buf.length % 4), fill)]) : buf);
const binChunk = pad4(Buffer.concat(bin), 0);
gltf.buffers[0].byteLength = binChunk.length;
const jsonChunk = pad4(Buffer.from(JSON.stringify(gltf), "utf8"), 0x20);
const header = Buffer.alloc(12);
header.writeUInt32LE(0x46546c67, 0); header.writeUInt32LE(2, 4);
header.writeUInt32LE(12 + 8 + jsonChunk.length + 8 + binChunk.length, 8);
const chunkHeader = (length, type) => { const h = Buffer.alloc(8); h.writeUInt32LE(length, 0); h.writeUInt32LE(type, 4); return h; };
const glb = Buffer.concat([header, chunkHeader(jsonChunk.length, 0x4e4f534a), jsonChunk, chunkHeader(binChunk.length, 0x004e4942), binChunk]);

fs.mkdirSync(path.dirname(OUT), { recursive: true });
fs.writeFileSync(OUT, glb);
const triangles = [paint, carbon, glass, head, tail].reduce((n, m) => n + m.idx.length / 3, 0) + 4 * (tyre.idx.length + rim.idx.length + spokes.idx.length) / 3;
console.log(`wrote ${path.relative(process.cwd(), OUT)}: ${glb.length} bytes, ${triangles} triangles`);
