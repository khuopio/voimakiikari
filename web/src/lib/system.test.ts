import { describe, expect, it } from 'vitest';
import { inertiaLevel } from './system';

describe('inertiaLevel', () => {
  it('is yellow below 150 GWs and red below 120 GWs', () => {
    expect(inertiaLevel(null)).toBeNull();
    expect(inertiaLevel(150)).toBe('normal');
    expect(inertiaLevel(149.9)).toBe('low');
    expect(inertiaLevel(120)).toBe('low');
    expect(inertiaLevel(119.9)).toBe('veryLow');
  });
});
