/**
 * Runs [task] now and then every [intervalMs] while the page is visible, and again as soon as
 * it becomes visible after being hidden. Returns a stop function.
 */
export function pollWhileVisible(task: () => void, intervalMs: number): () => void {
  let timer: ReturnType<typeof setInterval> | undefined;
  const start = () => {
    if (timer) return;
    task();
    timer = setInterval(task, intervalMs);
  };
  const stop = () => {
    clearInterval(timer);
    timer = undefined;
  };
  const onVisibility = () => (document.visibilityState === 'visible' ? start() : stop());
  document.addEventListener('visibilitychange', onVisibility);
  onVisibility();
  return () => {
    stop();
    document.removeEventListener('visibilitychange', onVisibility);
  };
}
