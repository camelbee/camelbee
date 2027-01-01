/**
 * Whether somebody uses this browser tab. The call that keeps in touch with an AI agent runs all the
 * time, so it must not keep the login of a tab alive that nobody looks at any more.
 */
let activeUntil = Date.now();
let lastExtended = 0;

/** Tells that somebody is there, and probably still is for {@code ms}. */
export function noteActivity(ms = 0): void {
  activeUntil = Math.max(activeUntil, Date.now() + ms);
}

/** Whether the login may be extended: somebody did something since the last time. */
export function mayExtendSession(): boolean {
  if (activeUntil <= lastExtended) return false;
  lastExtended = Date.now();
  return true;
}

for (const event of ['pointerdown', 'pointermove', 'keydown', 'wheel']) {
  window.addEventListener(event, () => noteActivity(), { passive: true, capture: true });
}
