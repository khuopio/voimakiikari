import { describe, expect, it } from 'vitest';
import { frequencyLevel, inertiaLevel } from './system';

describe('inertiaLevel', () => {
  it('is yellow below 150 GWs and red below 120 GWs', () => {
    expect(inertiaLevel(null)).toBeNull();
    expect(inertiaLevel(150)).toBe('normal');
    expect(inertiaLevel(149.9)).toBe('low');
    expect(inertiaLevel(120)).toBe('low');
    expect(inertiaLevel(119.9)).toBe('veryLow');
  });
});

describe('frequencyLevel', () => {
  it('is normal from 49.9 to 50.1 Hz, edges included', () => {
    expect(frequencyLevel(null)).toBeNull();
    expect(frequencyLevel(49.899)).toBe('low');
    expect(frequencyLevel(49.9)).toBe('normal');
    expect(frequencyLevel(50.1)).toBe('normal');
    expect(frequencyLevel(50.101)).toBe('high');
  });
});
