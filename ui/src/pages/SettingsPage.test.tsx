import { describe, it, expect, beforeEach, vi } from 'vitest';
import { render, screen, fireEvent } from '@testing-library/react';
import { SettingsPage } from './SettingsPage';
import { initialAgentState, useAgentStore } from '@/store/agentStore';
import { useSettingsStore } from '@/store/settingsStore';
import { installFakeVoice } from '@/test/fakeVoice';

const initial = useSettingsStore.getState();

describe('SettingsPage', () => {
  beforeEach(() => {
    useSettingsStore.setState(initial, true);
    useAgentStore.setState(initialAgentState);
  });

  it('renders all settings rows', () => {
    render(<SettingsPage />);
    expect(screen.getByText('theme')).toBeInTheDocument();
    expect(screen.getByText('health url')).toBeInTheDocument();
    expect(screen.getByText('metrics url')).toBeInTheDocument();
    expect(screen.getByText('max characters in a text field')).toBeInTheDocument();
  });

  it('toggles the theme via the buttons', () => {
    render(<SettingsPage />);
    fireEvent.click(screen.getByText('Dark'));
    expect(useSettingsStore.getState().theme).toBe('dark');
    fireEvent.click(screen.getByText('Light'));
    expect(useSettingsStore.getState().theme).toBe('light');
  });

  it('updates the health and metrics URLs', () => {
    render(<SettingsPage />);
    fireEvent.change(screen.getByDisplayValue('/health'), { target: { value: '/q/health' } });
    expect(useSettingsStore.getState().healthUrl).toBe('/q/health');
    fireEvent.change(screen.getByDisplayValue('/metrics'), { target: { value: '/q/metrics' } });
    expect(useSettingsStore.getState().metricsUrl).toBe('/q/metrics');
  });

  it('offers the voice language only when voice can be used', () => {
    const { unmount } = render(<SettingsPage />);
    expect(screen.queryByLabelText('voice language')).toBeNull();
    unmount();
    useAgentStore.setState({ enabled: true, voiceEnabled: true });
    render(<SettingsPage />);
    fireEvent.change(screen.getByLabelText('voice language'), { target: { value: 'nl-NL' } });
    expect(useSettingsStore.getState().voiceLanguage).toBe('nl-NL');
  });

  it('offers the voices of the language, and lets the user hear one', () => {
    const fake = installFakeVoice([
      { voiceURI: 'a', name: 'Anna', lang: 'nl-NL', localService: true },
      { voiceURI: 'b', name: 'Bob', lang: 'nl-BE', localService: false },
      { voiceURI: 'c', name: 'Carl', lang: 'de-DE', localService: true },
    ]);
    useAgentStore.setState({ enabled: true, voiceEnabled: true });
    useSettingsStore.setState({ voiceLanguage: 'nl-NL', voice: '' });
    render(<SettingsPage />);
    const select = screen.getByLabelText('voice that reads answers');
    expect([...select.querySelectorAll('option')].map((o) => o.textContent)).toEqual(['Automatic', 'Anna [nl-NL]', 'Bob [nl-BE]']);
    fireEvent.change(select, { target: { value: 'b' } });
    fireEvent.click(screen.getByRole('button', { name: 'Try it' }));
    expect(fake.spoken[0]!.voice?.name).toBe('Bob');
    // a voice of another language is kept, but not used
    fireEvent.change(screen.getByLabelText('voice language'), { target: { value: 'de-DE' } });
    expect(screen.getByLabelText('voice that reads answers')).toHaveValue('');
    vi.unstubAllGlobals();
  });

  it('clamps numeric inputs through the store setters', () => {
    render(<SettingsPage />);
    const history = screen.getByDisplayValue('300');
    fireEvent.change(history, { target: { value: '9999' } });
    expect(useSettingsStore.getState().metricsHistory).toBe(600);
  });
});
