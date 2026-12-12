/**
 * Outline map of Finland and its neighbours. The shapes are the Android app's
 * assets/map_base.txt (Natural Earth, public domain, built by android/tools/make_map.py):
 * one shape per line, "KIND lon,lat lon,lat ..." in hundredths of a degree.
 */

export interface MapShape {
  kind: string;
  points: [number, number][];
}

export function parseMap(text: string): MapShape[] {
  const shapes: MapShape[] = [];
  for (const line of text.split('\n')) {
    const parts = line.trim().split(' ');
    if (parts.length < 4) continue;
    const points = parts.slice(1).map((p) => {
      const [lon, lat] = p.split(',');
      return [Number(lon) / 100, Number(lat) / 100] as [number, number];
    });
    shapes.push({ kind: parts[0], points });
  }
  return shapes;
}

/** Equirectangular projection centred on Finland, as in the app (MapBase.kt). */
export const LON_MIN = 15.5;
export const LON_MAX = 32.5;
export const LAT_MIN = 58.5;
export const LAT_MAX = 70.3;
const K = Math.cos((64 * Math.PI) / 180);

/** The SVG viewBox is 1000 units high; the width follows the aspect ratio. */
export const MAP_H = 1000;
export const MAP_W = Math.round((((LON_MAX - LON_MIN) * K) / (LAT_MAX - LAT_MIN)) * MAP_H);

export const px = (lon: number) => ((lon - LON_MIN) / (LON_MAX - LON_MIN)) * MAP_W;
export const py = (lat: number) => ((LAT_MAX - lat) / (LAT_MAX - LAT_MIN)) * MAP_H;

export function shapePath(shape: MapShape): string {
  return shape.points.map(([lon, lat], i) => `${i ? 'L' : 'M'}${px(lon).toFixed(1)} ${py(lat).toFixed(1)}`).join('') + 'Z';
}

/**
 * Where each interconnector is drawn: [from] is the Finnish end (Åland for the Åland cable),
 * [to] the neighbour's, [label] where the value chip sits. (longitude, latitude)
 */
export interface LinkGeo {
  from: [number, number];
  to: [number, number];
  label: [number, number];
}

export const linkGeography: Record<string, LinkGeo> = {
  SE1: { from: [24.6, 65.95], to: [22.3, 66.1], label: [19.4, 67.4] },
  SE3: { from: [21.45, 61.13], to: [18.35, 60.45], label: [17.6, 62.5] },
  AX_SE: { from: [19.9, 60.2], to: [18.75, 60.05], label: [17.5, 59.2] },
  EE: { from: [25.0, 60.3], to: [25.6, 59.45], label: [29.0, 59.1] },
  NO: { from: [27.5, 68.7], to: [28.6, 69.95], label: [24.4, 69.8] },
};

/** Russia has carried no power since 2022; it stays in the history chart only. */
export const hiddenOnMap = new Set(['RU']);
