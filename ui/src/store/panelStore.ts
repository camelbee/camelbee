import { create } from 'zustand';

export type Panel = 'messages' | 'code' | 'chat' | 'waterfall';

interface PanelState {
  /** The panel that fills the page, or null. Its own size stays stored, so it returns to that. */
  maximized: Panel | null;
  setMaximized: (panel: Panel | null) => void;
}

export const usePanelStore = create<PanelState>()((set) => ({
  maximized: null,
  setMaximized: (maximized) => set({ maximized }),
}));
