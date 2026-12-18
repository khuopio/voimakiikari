import { describe, expect, it } from 'vitest';
import { fitBox, wallFontPx } from './control';

describe('wallFontPx', () => {
  it('is 16 px on a full HD screen and doubles on 4K', () => {
    expect(wallFontPx(1920, 1080)).toBe(16);
    expect(wallFontPx(3840, 2160)).toBe(32);
  });

  it('follows the height on an ultra-wide screen', () => {
    expect(wallFontPx(3440, 1440)).toBeCloseTo(21.3, 1);
  });

  it('stays at 16 px on narrow screens, where the view scrolls', () => {
    expect(wallFontPx(800, 1200)).toBe(16);
  });

  it('keeps text readable on a small laptop', () => {
    expect(wallFontPx(1280, 600)).toBe(11);
    expect(wallFontPx(1024, 500)).toBe(11);
  });
});

describe('fitBox', () => {
  it('fits a tall map into a wide box by its height', () => {
    expect(fitBox(1000, 500, 0.5)).toEqual({ width: 250, height: 500 });
  });

  it('fits by width when the box is narrow', () => {
    expect(fitBox(200, 1000, 0.5)).toEqual({ width: 200, height: 400 });
  });

  it('is empty for an empty box', () => {
    expect(fitBox(0, 100, 1)).toEqual({ width: 0, height: 0 });
  });
});
