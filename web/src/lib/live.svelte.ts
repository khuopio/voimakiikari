import { fetchSnapshot } from './api';
import type { Snapshot } from './model';
import { pollWhileVisible } from './poll';

/**
 * The latest snapshot, shared by every view. App starts the polling once, so switching
 * views does not refetch it.
 */
export const live = $state({
  snapshot: null as Snapshot | null,
  fetchedAt: null as Date | null,
  error: false,
  now: new Date(),
});

export async function refreshSnapshot() {
  try {
    live.snapshot = await fetchSnapshot();
    live.fetchedAt = new Date();
    live.error = false;
  } catch {
    live.error = true;
  }
  live.now = new Date();
}

export const SNAPSHOT_MS = 60_000;

export function startLive(): () => void {
  return pollWhileVisible(refreshSnapshot, SNAPSHOT_MS);
}
