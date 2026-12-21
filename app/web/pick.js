// Which boxes to score, and which two to offer. No browser or phone needed: tools/test-web.mjs runs it.

// Zoom is digital (soft) once it goes well past the nearest real lens: 0.6x, 1x or 3x.
export const isSoft = (z) => z / (z >= 2.95 ? 3 : z >= 0.97 ? 1 : 0.6) > 1.35;
const isLens = (z) => [0.6, 1, 3].some((l) => Math.abs(z / l - 1) < 0.03);

// Boxes are the same shape as the picture, k times smaller. Zoom targets: the buttons plus a few in between.
export function boxes(W, H, zoom) {
  const targets = [zoom * 1.25, zoom * 1.5, zoom * 1.9, 1, 2, 3, 6];
  const seen = [];
  const out = [];
  for (const t of targets.sort((a, b) => a - b)) {
    const k = t / zoom;
    if (k < 1.15 || k > 3.5 || seen.some((s) => Math.abs(s / t - 1) < 0.08 && !isLens(t))) continue;
    seen.push(t);
    const w = W / k, h = H / k;
    for (let i = 0; i <= 8; i++)
      for (let j = 0; j <= 8; j++) out.push({ x: ((W - w) * i) / 8, y: ((H - h) * j) / 8, width: w, height: h });
  }
  return out;
}

const overlap = (a, b) => {
  const w = Math.max(0, Math.min(a.x + a.width, b.x + b.width) - Math.max(a.x, b.x));
  const h = Math.max(0, Math.min(a.y + a.height, b.y + b.height) - Math.max(a.y, b.y));
  return (w * h) / (a.width * a.height + b.width * b.height - w * h);
};

// scored: [{x, y, width, height, score:{total}}]. Real lenses get a lift, soft zooms a push down.
export function pickTwo(scored, W, H, zoom) {
  const n = scored.length;
  const mean = scored.reduce((s, c) => s + c.score.total, 0) / n;
  const sd = Math.sqrt(scored.reduce((s, c) => s + (c.score.total - mean) ** 2, 0) / n) || 1;
  const ranked = scored
    .map((c) => {
      const z = zoom * (W / c.width);
      return { c, z, v: (c.score.total - mean) / sd + (isLens(z) ? 0.35 : isSoft(z) ? -0.35 : 0) };
    })
    .sort((a, b) => b.v - a.v);
  if (!ranked.length) return [];
  const first = ranked[0];
  const second = ranked.find((r) => overlap(r.c, first.c) < 0.35);
  return (second ? [first, second] : [first]).map(({ c, z }) => ({
    cx: (c.x + c.width / 2) / W,
    cy: (c.y + c.height / 2) / H,
    k: W / c.width,
    zoom: Math.round(z * 10) / 10,
    soft: isSoft(z),
  }));
}
