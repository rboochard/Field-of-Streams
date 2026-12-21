// Builds the full-bleed Field of Streams icon artwork as an SVG.
// Run: node artifacts/streamfinder/icon/build-icon.mjs
// Then render the SVG to 1024x1024 PNG with headless Chrome (see icon/README notes in build steps).
import fs from "node:fs";
import path from "node:path";
import { fileURLToPath } from "node:url";

const here = path.dirname(fileURLToPath(import.meta.url));
const n = (v) => Number(v.toFixed(1));

function leaf(x, y, side, length, fill, opacity = 1) {
  const tipX = x + side * length;
  const tipY = y - length * 0.60;
  const vein = `<path d="M${n(x)},${n(y)} Q${n(x + side * length * 0.38)},${n(y - length * 0.46)} ${n(x + side * length * 0.92)},${n(y - length * 0.60)}" fill="none" stroke="#FFF1BC" stroke-width="${n(Math.max(2, length * 0.013))}" stroke-linecap="round" opacity="0.27"/>`;
  const shape = `<path d="M${n(x)},${n(y)} C${n(x + side * length * 0.24)},${n(y - length * 0.38)} ${n(x + side * length * 0.62)},${n(y - length * 0.88)} ${n(tipX)},${n(tipY)} C${n(x + side * length * 0.76)},${n(y - length * 0.42)} ${n(x + side * length * 0.36)},${n(y - length * 0.10)} ${n(x)},${n(y)} Z" fill="${fill}" opacity="${opacity}"/>`;
  return shape + vein;
}

function stalk(spec) {
  const {
    x, baseY, topY: explicitTopY, top, scale = 1, lean = 0, stem, leaves,
    tassel = "#FFD36B", cobs = [], opacity = 1, leafOpacity = 0.98,
  } = spec;
  const topY = explicitTopY ?? top;
  const height = (baseY - topY) / scale;
  const stemX = (f) => lean * Math.pow(f, 1.4);

  let out = `<g transform="translate(${x} ${baseY}) scale(${scale})" opacity="${opacity}">`;

  const leafSpecs = [
    { f: 0.33, side: -1, len: 148, tilt: 0 },
    { f: 0.47, side: 1, len: 156, tilt: 0 },
    { f: 0.60, side: -1, len: 134, tilt: 0 },
    { f: 0.73, side: 1, len: 118, tilt: 0 },
  ];
  leafSpecs.forEach((specLeaf, i) => {
    const h = height * specLeaf.f;
    out += leaf(stemX(specLeaf.f), -h, specLeaf.side, specLeaf.len, leaves[i % leaves.length], leafOpacity);
  });

  out += `<path d="M0,0 Q${n(lean * 0.35)},${n(-height * 0.55)} ${lean},${n(-height)}" fill="none" stroke="${stem}" stroke-width="10" stroke-linecap="round"/>`;

  cobs.forEach((cob) => {
    const f = cob.f;
    const sx = stemX(f);
    const sy = -height * f;
    const dir = cob.side;
    const cx = sx + dir * 22;
    const cy = sy - 22;
    out += `<g transform="translate(${n(cx)} ${n(cy)}) rotate(${dir * 26})">`;
    out += `<path d="M -6,34 C -26,22 -30,2 -22,-18 C -4,-4 4,14 4,34 Z" fill="#8EA635"/>`;
    out += `<path d="M 6,34 C 26,24 32,6 26,-14 C 10,-2 2,14 2,34 Z" fill="#D3A028"/>`;
    out += `<ellipse cx="0" cy="0" rx="16" ry="38" fill="#FFD05A" stroke="#B8751B" stroke-width="2.5"/>`;
    out += `<path d="M -7,-22 V22 M 0,-28 V28 M 7,-22 V22" stroke="#E8A82E" stroke-width="2" opacity="0.7"/>`;
    out += `</g>`;
  });

  const tx = lean;
  const ty = -height;
  out += `<g fill="none" stroke="${tassel}" stroke-width="6" stroke-linecap="round">`;
  out += `<path d="M${n(tx)},${n(ty)} Q${n(tx - 12)},${n(ty - 20)} ${n(tx - 28)},${n(ty - 44)}"/>`;
  out += `<path d="M${n(tx)},${n(ty)} Q${n(tx - 4)},${n(ty - 26)} ${n(tx - 10)},${n(ty - 58)}"/>`;
  out += `<path d="M${n(tx)},${n(ty)} Q${n(tx + 2)},${n(ty - 28)} ${n(tx + 6)},${n(ty - 64)}"/>`;
  out += `<path d="M${n(tx)},${n(ty)} Q${n(tx + 12)},${n(ty - 24)} ${n(tx + 24)},${n(ty - 50)}"/>`;
  out += `<path d="M${n(tx)},${n(ty)} Q${n(tx + 18)},${n(ty - 12)} ${n(tx + 36)},${n(ty - 30)}"/>`;
  out += `</g>`;

  out += `</g>`;
  return out;
}

function makeTv(t) {
  const {
    cx, baseY, w, h, tilt = 0, screen, play = "#082B38",
    mode = "play", tri = 1, hero = false,
  } = t;

  const panelW = Math.max(22, w * 0.16);
  const frameX = -w / 2 + 10;
  const frameY = -h + 12;
  const frameW = w - 24 - panelW;
  const frameH = h - 34;
  const fcx = frameX + frameW / 2;
  const fcy = frameY + frameH / 2;
  const panelCx = w / 2 - 10 - panelW / 2;
  const ant = Math.max(48, h * 0.34);

  let s = `<g transform="translate(${cx} ${baseY}) rotate(${tilt})">`;

  // Ground shadow.
  s += `<ellipse cx="0" cy="3" rx="${n(w * 0.56)}" ry="${n(Math.max(9, w * 0.075))}" fill="#1C0C07" opacity="0.45"/>`;

  // Feet.
  s += `<rect x="${n(-w * 0.34)}" y="-11" width="${n(w * 0.13)}" height="13" rx="5" fill="#0A202A"/>`;
  s += `<rect x="${n(w * 0.21)}" y="-11" width="${n(w * 0.13)}" height="13" rx="5" fill="#0A202A"/>`;

  // Rabbit-ear antennas.
  s += `<g fill="none" stroke="#D6A34B" stroke-width="${hero ? 5 : 4.2}" stroke-linecap="round">`;
  s += `<path d="M${n(-w * 0.10)},${n(-h + 6)} L${n(-w * 0.30)},${n(-h - ant)}"/>`;
  s += `<path d="M${n(w * 0.05)},${n(-h + 6)} L${n(w * 0.26)},${n(-h - ant * 1.12)}"/>`;
  s += `</g>`;
  s += `<circle cx="${n(-w * 0.30)}" cy="${n(-h - ant)}" r="${hero ? 5.5 : 4.5}" fill="#FFD36B"/>`;
  s += `<circle cx="${n(w * 0.26)}" cy="${n(-h - ant * 1.12)}" r="${hero ? 5.5 : 4.5}" fill="#FFD36B"/>`;

  // Cabinet.
  s += `<rect x="${n(-w / 2)}" y="${n(-h)}" width="${n(w)}" height="${n(h - 10)}" rx="18" fill="url(#tvBody)" stroke="#3C8190" stroke-width="3.5"/>`;
  s += `<path d="M${n(-w / 2 + 16)},${n(-h + 8)} H${n(w / 2 - 16)}" fill="none" stroke="#8AD0D8" stroke-width="3" stroke-linecap="round" opacity="0.35"/>`;

  // Screen bezel and screen.
  s += `<rect x="${n(frameX)}" y="${n(frameY)}" width="${n(frameW)}" height="${n(frameH)}" rx="11" fill="#06161E" stroke="#2E6B79" stroke-width="2.5"/>`;
  const sx = frameX + 6;
  const sy = frameY + 6;
  const sw = frameW - 12;
  const sh = frameH - 12;
  s += `<rect x="${n(sx)}" y="${n(sy)}" width="${n(sw)}" height="${n(sh)}" rx="7" fill="url(#${screen})"/>`;
  s += `<path d="M${n(sx + sw * 0.12)},${n(sy + sh * 0.58)} Q${n(sx + sw * 0.18)},${n(sy + sh * 0.18)} ${n(sx + sw * 0.50)},${n(sy + sh * 0.12)}" fill="none" stroke="#FFFFFF" stroke-width="${n(Math.max(2.5, sw * 0.025))}" stroke-linecap="round" opacity="0.32"/>`;
  s += `<rect x="${n(sx)}" y="${n(sy)}" width="${n(sw)}" height="${n(sh)}" rx="7" fill="none" stroke="#031017" stroke-width="2" opacity="0.55"/>`;

  if (mode === "bars") {
    const totalW = sw * 0.62;
    const barW = totalW / 5 - sw * 0.028;
    const gap = sw * 0.035;
    const startX = fcx - totalW / 2;
    const top = fcy - sh * 0.27;
    const height = sh * 0.54;
    const colors = ["#FFB020", "#4CD6C6", "#FF6B6B", "#F8E7B9", "#7FCF5A"];
    for (let i = 0; i < 5; i++) {
      s += `<rect x="${n(startX + i * (barW + gap))}" y="${n(top)}" width="${n(barW)}" height="${n(height)}" rx="3" fill="${colors[i]}"/>`;
    }
  } else {
    const size = Math.min(sw, sh) * 0.30 * tri;
    const points = `${n(fcx - size * 0.55)},${n(fcy - size)} ${n(fcx + size * 0.95)},${n(fcy)} ${n(fcx - size * 0.55)},${n(fcy + size)}`;
    if (hero) {
      s += `<polygon points="${points}" fill="#04222E" opacity="0.30" transform="translate(4 5)"/>`;
    }
    s += `<polygon points="${points}" fill="${play}" stroke="${play}" stroke-width="${n(Math.max(5, size * 0.28))}" stroke-linejoin="round"/>`;
  }

  // Knobs and speaker slots.
  const kr = Math.max(4.6, w * 0.037);
  const k1y = frameY + frameH * 0.27;
  const k2y = frameY + frameH * 0.57;
  s += `<circle cx="${n(panelCx)}" cy="${n(k1y)}" r="${n(kr)}" fill="#F2B84B" stroke="#071A22" stroke-width="2.2"/>`;
  s += `<circle cx="${n(panelCx)}" cy="${n(k1y)}" r="${n(kr * 0.36)}" fill="#071A22" opacity="0.7"/>`;
  s += `<circle cx="${n(panelCx)}" cy="${n(k2y)}" r="${n(kr)}" fill="#F2B84B" stroke="#071A22" stroke-width="2.2"/>`;
  s += `<circle cx="${n(panelCx)}" cy="${n(k2y)}" r="${n(kr * 0.36)}" fill="#071A22" opacity="0.7"/>`;

  const slotW = Math.max(9, panelW * 0.5);
  const slotsY = frameY + frameH * 0.78;
  for (let i = 0; i < 3; i++) {
    s += `<path d="M${n(panelCx - slotW / 2)},${n(slotsY + i * 6)} H${n(panelCx + slotW / 2)}" stroke="#4E93A1" stroke-width="2.4" stroke-linecap="round" opacity="0.85"/>`;
  }

  s += `</g>`;
  return s;
}

// ---------------------------------------------------------------------------
// Scene layout
// ---------------------------------------------------------------------------

const stars = [
  [168, 176, 3.4, 0.8], [306, 128, 2.6, 0.65], [422, 196, 2.2, 0.55],
  [560, 142, 2.9, 0.7], [642, 214, 2.2, 0.55], [688, 112, 2.4, 0.6],
  [842, 318, 2.7, 0.65], [236, 314, 2.3, 0.55], [104, 408, 2.1, 0.45],
  [910, 208, 2.4, 0.55], [374, 338, 2.0, 0.45],
].map(([x, y, r, o]) => `<circle cx="${x}" cy="${y}" r="${r}" fill="#D9ECFF" opacity="${o}"/>`).join("");

const backStalks = [
  { x: 130, top: 366, lean: 16, stem: "#A45B1B", leaves: ["#9A561C", "#B16620", "#8B4D19"], tassel: "#D8872B" },
  { x: 238, top: 332, lean: -16, stem: "#B16620", leaves: ["#B16620", "#9A561C", "#A65D1D"], tassel: "#DC8D30" },
  { x: 344, top: 350, lean: 14, stem: "#9A561C", leaves: ["#8B4D19", "#B16620", "#9A561C"], tassel: "#D8872B" },
  { x: 450, top: 318, lean: -14, stem: "#B16620", leaves: ["#A65D1D", "#9A561C", "#B16620"], tassel: "#DC8D30" },
  { x: 562, top: 342, lean: 16, stem: "#A45B1B", leaves: ["#9A561C", "#B16620", "#8B4D19"], tassel: "#D8872B" },
  { x: 668, top: 322, lean: -14, stem: "#B16620", leaves: ["#B16620", "#9A561C", "#A65D1D"], tassel: "#DC8D30" },
  { x: 774, top: 352, lean: 16, stem: "#9A561C", leaves: ["#8B4D19", "#B16620", "#9A561C"], tassel: "#D8872B" },
  { x: 884, top: 368, lean: -16, stem: "#A45B1B", leaves: ["#9A561C", "#B16620", "#8B4D19"], tassel: "#D8872B" },
].map((s) => stalk({
  ...s, baseY: 770, scale: 0.94, opacity: 0.9, leafOpacity: 0.92,
})).join("");

const midStalks = [
  { x: 176, top: 306, scale: 0.98, lean: 20, stem: "#C47A1F", leaves: ["#7F9A31", "#D3A028", "#FFC44A"], tassel: "#FFD36B" },
  { x: 300, top: 238, scale: 1.06, lean: -20, stem: "#D08A22", leaves: ["#6F8D2C", "#FFC044", "#8FA634", "#E3AC2C"], tassel: "#FFD36B", cobs: [{ f: 0.52, side: 1 }] },
  { x: 420, top: 292, scale: 1.0, lean: 16, stem: "#CC8322", leaves: ["#D9A428", "#7E9A2E", "#FFC84F"], tassel: "#FFD36B" },
  { x: 604, top: 246, scale: 1.04, lean: -16, stem: "#D08A22", leaves: ["#FFC044", "#6F8D2C", "#D9A428"], tassel: "#FFD36B", cobs: [{ f: 0.56, side: -1 }] },
  { x: 724, top: 300, scale: 0.98, lean: 18, stem: "#CC8322", leaves: ["#84A032", "#D9A428", "#FFC84F"], tassel: "#FFD36B" },
  { x: 848, top: 272, scale: 1.02, lean: -20, stem: "#C47A1F", leaves: ["#6F8D2C", "#FFC044", "#8FA634", "#E3AC2C"], tassel: "#FFD36B", cobs: [{ f: 0.5, side: 1 }] },
].map((s) => stalk({ ...s, baseY: 778 })).join("");

const tvSpecs = [
  { cx: 242, baseY: 756, w: 126, h: 124, tilt: -5, screen: "screenTeal", play: "#082B38", tri: 0.9 },
  { cx: 778, baseY: 758, w: 128, h: 124, tilt: 5, screen: "screenCream", play: "#0B3742", tri: 0.9 },
  { cx: 366, baseY: 778, w: 148, h: 148, tilt: 2.5, screen: "screenAmber", play: "#08303A", tri: 1.0 },
  { cx: 654, baseY: 777, w: 150, h: 146, tilt: -2.5, screen: "screenNavy", mode: "bars" },
  { cx: 512, baseY: 792, w: 190, h: 178, tilt: 0, screen: "screenTealHero", play: "#FFB020", tri: 1.15, hero: true },
];
const tvs = tvSpecs.map(makeTv).join("");

const svg = `<?xml version="1.0" encoding="UTF-8"?>
<svg xmlns="http://www.w3.org/2000/svg" width="1024" height="1024" viewBox="0 0 1024 1024">
  <defs>
    <linearGradient id="sky" x1="0" y1="0" x2="0" y2="1">
      <stop offset="0" stop-color="#040B19"/>
      <stop offset="0.40" stop-color="#0B1C36"/>
      <stop offset="0.60" stop-color="#1B335A"/>
      <stop offset="0.73" stop-color="#33496B"/>
      <stop offset="1" stop-color="#33496B"/>
    </linearGradient>
    <radialGradient id="horizonGlow" cx="50%" cy="50%" r="50%">
      <stop offset="0" stop-color="#FFB347" stop-opacity="0.72"/>
      <stop offset="0.55" stop-color="#FF9A3D" stop-opacity="0.28"/>
      <stop offset="1" stop-color="#FF9A3D" stop-opacity="0"/>
    </radialGradient>
    <linearGradient id="ground" x1="0" y1="0" x2="0" y2="1">
      <stop offset="0" stop-color="#C97D2B"/>
      <stop offset="0.22" stop-color="#A25C22"/>
      <stop offset="0.62" stop-color="#5F3116"/>
      <stop offset="1" stop-color="#2B140B"/>
    </linearGradient>
    <linearGradient id="tvBody" x1="0" y1="0" x2="0" y2="1">
      <stop offset="0" stop-color="#23596B"/>
      <stop offset="0.50" stop-color="#123B4B"/>
      <stop offset="1" stop-color="#081F2A"/>
    </linearGradient>
    <linearGradient id="screenTeal" x1="0" y1="0" x2="0.8" y2="1">
      <stop offset="0" stop-color="#A8F8EE"/>
      <stop offset="0.55" stop-color="#3CD0C7"/>
      <stop offset="1" stop-color="#109E9A"/>
    </linearGradient>
    <linearGradient id="screenTealHero" x1="0.1" y1="0" x2="0.9" y2="1">
      <stop offset="0" stop-color="#E3FFF8"/>
      <stop offset="0.36" stop-color="#85EDE2"/>
      <stop offset="0.72" stop-color="#32C8C0"/>
      <stop offset="1" stop-color="#0F9E9A"/>
    </linearGradient>
    <linearGradient id="screenAmber" x1="0" y1="0" x2="0.8" y2="1">
      <stop offset="0" stop-color="#FFEDB0"/>
      <stop offset="0.48" stop-color="#FFC54D"/>
      <stop offset="1" stop-color="#F09A1D"/>
    </linearGradient>
    <linearGradient id="screenCream" x1="0" y1="0" x2="0.8" y2="1">
      <stop offset="0" stop-color="#FFF7DA"/>
      <stop offset="0.55" stop-color="#FFD56F"/>
      <stop offset="1" stop-color="#FFAE33"/>
    </linearGradient>
    <linearGradient id="screenNavy" x1="0" y1="0" x2="0" y2="1">
      <stop offset="0" stop-color="#274E6C"/>
      <stop offset="1" stop-color="#102B43"/>
    </linearGradient>
    <mask id="moonCut">
      <rect width="1024" height="1024" fill="white"/>
      <circle cx="739" cy="222" r="33" fill="black"/>
    </mask>
  </defs>

  <!-- Twilight sky -->
  <rect width="1024" height="1024" fill="url(#sky)"/>
  ${stars}
  <circle cx="720" cy="238" r="38" fill="#FFE3A6" mask="url(#moonCut)" opacity="0.95"/>
  <ellipse cx="512" cy="692" rx="560" ry="265" fill="url(#horizonGlow)"/>

  <!-- Layered corn field -->
  ${backStalks}
  ${midStalks}

  <!-- Soil in front of the field -->
  <rect x="0" y="744" width="1024" height="280" fill="url(#ground)"/>
  <path d="M0 744 H1024" stroke="#FFD27A" stroke-width="4" opacity="0.28"/>
  <path d="M-40 892 Q512 828 1064 892" fill="none" stroke="#E7A04A" stroke-width="11" opacity="0.22"/>
  <path d="M-40 966 Q512 904 1064 966" fill="none" stroke="#E7A04A" stroke-width="12" opacity="0.14"/>

  <!-- Five TVs in front -->
  ${tvs}
</svg>
`;

const outPath = path.join(here, "field-of-streams-icon.svg");
fs.writeFileSync(outPath, svg, "utf8");
console.log(`Wrote ${outPath} (${svg.length} bytes)`);
