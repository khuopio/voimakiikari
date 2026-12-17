import { fetchSnapshot, MaintenanceError } from './api';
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
  /** The server is being updated (Caddy's 503 maintenance answer); error is true too. */
  maintenance: false,
  now: new Date(),
});

export const SNAPSHOT_MS = 60_000;
/** After a failed fetch the snapshot is tried again this soon, not after a full minute. */
export const RETRY_MS = 15_000;

let retryTimer: ReturnType<typeof setTimeout> | undefined;

export async function refreshSnapshot() {
  clearTimeout(retryTimer);
  retryTimer = undefined;
  try {
    live.snapshot = await fetchSnapshot();
    live.fetchedAt = new Date();
    live.error = false;
    live.maintenance = false;
  } catch (e) {
    live.error = true;
    live.maintenance = e instanceof MaintenanceError;
  }
  live.now = new Date();
  if (live.error && !retryTimer) {
    retryTimer = setTimeout(() => {
      retryTimer = undefined;
      // A hidden page waits for the visibility poll instead.
      if (document.visibilityState === 'visible') void refreshSnapshot();
    }, RETRY_MS);
  }
}

export function startLive(): () => void {
  return pollWhileVisible(refreshSnapshot, SNAPSHOT_MS);
}
