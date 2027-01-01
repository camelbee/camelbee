import { useCallback, useEffect } from 'react';
import { usePanelStore, type Panel } from '@/store/panelStore';

/** Lets a panel fill the page. A panel that closes gives it up, so it opens in its normal size again. */
export function useMaximize(panel: Panel, open = true) {
  const maximized = usePanelStore((s) => s.maximized === panel);
  const setMaximized = usePanelStore((s) => s.setMaximized);

  useEffect(() => {
    if (!open) return;
    return () => {
      if (usePanelStore.getState().maximized === panel) setMaximized(null);
    };
  }, [open, panel, setMaximized]);

  const toggle = useCallback(() => setMaximized(maximized ? null : panel), [maximized, panel, setMaximized]);

  return { maximized, toggle };
}
