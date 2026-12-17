import { describe, expect, it } from 'vitest';
import { apiHeaders, isMaintenanceResponse } from './api';

const json = (status: number, body: string) =>
  new Response(body, { status, headers: { 'Content-Type': 'application/json' } });

describe('isMaintenanceResponse', () => {
  it("recognises Caddy's maintenance answer", async () => {
    expect(await isMaintenanceResponse(json(503, '{"maintenance":true,"retryAfterSeconds":30}'))).toBe(true);
  });

  it('treats other failures as plain errors', async () => {
    expect(await isMaintenanceResponse(json(503, 'Service Unavailable'))).toBe(false);
    expect(await isMaintenanceResponse(json(503, '{"maintenance":false}'))).toBe(false);
    expect(await isMaintenanceResponse(json(502, '{"maintenance":true}'))).toBe(false);
    expect(await isMaintenanceResponse(json(200, '{"maintenance":true}'))).toBe(false);
  });
});

describe('apiHeaders', () => {
  it('marks requests as coming from the web app and names the tab when given', () => {
    expect(apiHeaders()).toEqual({ Accept: 'application/json', 'X-Voimakiikari-Client': 'web' });
    expect(apiHeaders('market')['X-Voimakiikari-View']).toBe('market');
  });
});
