/**
 * Helpers for the control room view: one screen with no scrolling, sized for a wall display.
 */

/** Below this width the control room stacks its panels and scrolls like the other views. */
export const WALL_MIN_WIDTH = 1000;

/**
 * Root font size for the control room. The layout is drawn for 1920 × 1080 at 16 px and
 * grows or shrinks with the screen, so a 4K TV shows the same page at 32 px. The smaller of
 * the width and height ratios wins, so an ultra-wide screen does not push panels off the bottom.
 */
export function wallFontPx(width: number, height: number): number {
  if (width < WALL_MIN_WIDTH) return 16;
  const px = Math.min(width / 120, height / 67.5);
  return Math.max(11, Math.min(48, Math.round(px * 10) / 10));
}

/** The largest box with [aspect] (width / height) that fits in width × height. */
export function fitBox(width: number, height: number, aspect: number): { width: number; height: number } {
  if (width <= 0 || height <= 0 || aspect <= 0) return { width: 0, height: 0 };
  return width / height > aspect ? { width: height * aspect, height } : { width, height: width / aspect };
}

export type WallTheme = 'dark' | 'light';
const THEME_KEY = 'voimakiikari.wallTheme';

/** Control rooms are usually dim, so the view starts dark; the choice is kept. */
export function loadWallTheme(): WallTheme {
  try {
    return localStorage.getItem(THEME_KEY) === 'light' ? 'light' : 'dark';
  } catch {
    return 'dark';
  }
}

export function saveWallTheme(theme: WallTheme) {
  try {
    localStorage.setItem(THEME_KEY, theme);
  } catch {
    // Private mode: kept for this visit only.
  }
}
