import { useVoices } from '@/hooks/useVoices';
import { useAgentStore } from '@/store/agentStore';
import { useSettingsStore } from '@/store/settingsStore';
import { readAloud, stopReading, voiceLanguage as languageOf } from '@/utils/speech';

const VOICE_LANGUAGES = ['en-US', 'en-GB', 'nl-NL', 'de-DE', 'fr-FR', 'es-ES', 'it-IT', 'pt-BR', 'pt-PT', 'pl-PL',
  'sv-SE', 'da-DK', 'nb-NO', 'fi-FI', 'cs-CZ', 'tr-TR', 'uk-UA', 'hi-IN', 'ja-JP', 'ko-KR', 'zh-CN'];
const languageNames = new Intl.DisplayNames(['en'], { type: 'language' });

export function SettingsPage() {
  const {
    theme, setTheme,
    healthUrl, setHealthUrl,
    healthRefreshRate, setHealthRefreshRate,
    metricsUrl, setMetricsUrl,
    metricsHistory, setMetricsHistory,
    metricsRefreshRate, setMetricsRefreshRate,
    maxTextFieldChars, setMaxTextFieldChars,
    voiceLanguage, setVoiceLanguage,
    voice, setVoice,
  } = useSettingsStore();
  const voiceEnabled = useAgentStore((s) => s.enabled && s.voiceEnabled);
  const voices = useVoices(languageOf(voiceLanguage));

  return (
    <div className="flex flex-1 items-center justify-center">
      <div className="w-full max-w-xl space-y-8 px-4">
        {/* Theme */}
        <Row label="theme">
          <div className="flex gap-2">
            <button
              onClick={() => setTheme('light')}
              className={`rounded px-5 py-1.5 text-sm font-medium transition ${
                theme === 'light'
                  ? 'bg-amber-500 text-white'
                  : 'bg-gray-200 text-gray-500 hover:bg-gray-300 dark:bg-gray-700 dark:text-gray-400 dark:hover:bg-gray-600'
              }`}
            >
              Light
            </button>
            <button
              onClick={() => setTheme('dark')}
              className={`rounded px-5 py-1.5 text-sm font-medium transition ${
                theme === 'dark'
                  ? 'bg-blue-600 text-white'
                  : 'bg-gray-200 text-gray-500 hover:bg-gray-300 dark:bg-gray-700 dark:text-gray-400 dark:hover:bg-gray-600'
              }`}
            >
              Dark
            </button>
          </div>
        </Row>

        <div className="border-t border-gray-300 dark:border-gray-700" />

        {/* Health URL */}
        <Row label="health url">
          <input
            type="text"
            aria-label="health url"
            value={healthUrl}
            onChange={(e) => setHealthUrl(e.target.value)}
            className="w-72 rounded border border-gray-300 bg-gray-50 px-3 py-1.5 text-sm text-gray-800 focus:border-blue-500 focus:outline-none dark:border-gray-600 dark:bg-gray-700 dark:text-gray-200"
          />
        </Row>

        {/* Health refresh rate */}
        <Row label="health refresh rate">
          <input
            type="number"
            min={2}
            max={10}
            aria-label="health refresh rate"
            value={healthRefreshRate}
            onChange={(e) => setHealthRefreshRate(Number(e.target.value))}
            className="w-20 rounded border border-gray-300 bg-gray-50 px-3 py-1.5 text-sm text-gray-800 focus:border-blue-500 focus:outline-none dark:border-gray-600 dark:bg-gray-700 dark:text-gray-200"
          />
          <span className="text-sm text-gray-500 dark:text-gray-400">secs [2 to 10]</span>
        </Row>

        {/* Metrics URL */}
        <Row label="metrics url">
          <input
            type="text"
            aria-label="metrics url"
            value={metricsUrl}
            onChange={(e) => setMetricsUrl(e.target.value)}
            className="w-72 rounded border border-gray-300 bg-gray-50 px-3 py-1.5 text-sm text-gray-800 focus:border-blue-500 focus:outline-none dark:border-gray-600 dark:bg-gray-700 dark:text-gray-200"
          />
        </Row>

        {/* Metrics history */}
        <Row label="metrics history">
          <input
            type="number"
            min={300}
            max={600}
            aria-label="metrics history"
            value={metricsHistory}
            onChange={(e) => setMetricsHistory(Number(e.target.value))}
            className="w-20 rounded border border-gray-300 bg-gray-50 px-3 py-1.5 text-sm text-gray-800 focus:border-blue-500 focus:outline-none dark:border-gray-600 dark:bg-gray-700 dark:text-gray-200"
          />
          <span className="text-sm text-gray-500 dark:text-gray-400">secs [300 to 600]</span>
        </Row>

        {/* Metrics refresh rate */}
        <Row label="metrics refresh rate">
          <input
            type="number"
            min={2}
            max={10}
            aria-label="metrics refresh rate"
            value={metricsRefreshRate}
            onChange={(e) => setMetricsRefreshRate(Number(e.target.value))}
            className="w-20 rounded border border-gray-300 bg-gray-50 px-3 py-1.5 text-sm text-gray-800 focus:border-blue-500 focus:outline-none dark:border-gray-600 dark:bg-gray-700 dark:text-gray-200"
          />
          <span className="text-sm text-gray-500 dark:text-gray-400">secs [2 to 10]</span>
        </Row>

        {/* Max chars */}
        <Row label="max characters in a text field">
          <input
            type="number"
            min={1000}
            max={30000}
            aria-label="max characters in a text field"
            value={maxTextFieldChars}
            onChange={(e) => setMaxTextFieldChars(Number(e.target.value))}
            className="w-24 rounded border border-gray-300 bg-gray-50 px-3 py-1.5 text-sm text-gray-800 focus:border-blue-500 focus:outline-none dark:border-gray-600 dark:bg-gray-700 dark:text-gray-200"
          />
          <span className="text-sm text-gray-500 dark:text-gray-400">characters [1000 to 30000]</span>
        </Row>

        {/* Language of the microphone and of reading aloud, in the chat */}
        {voiceEnabled && (
          <Row label="voice language">
            <select
              aria-label="voice language"
              value={voiceLanguage}
              onChange={(e) => setVoiceLanguage(e.target.value)}
              className="w-72 rounded border border-gray-300 bg-gray-50 px-3 py-1.5 text-sm text-gray-800 focus:border-blue-500 focus:outline-none dark:border-gray-600 dark:bg-gray-700 dark:text-gray-200"
            >
              <option value="">Same as the browser</option>
              {VOICE_LANGUAGES.map((l) => (
                <option key={l} value={l}>{languageNames.of(l)}</option>
              ))}
            </select>
          </Row>
        )}
        {voiceEnabled && voices.length > 0 && (
          <Row label="voice that reads answers">
            <select
              aria-label="voice that reads answers"
              value={voices.some((v) => v.voiceURI === voice) ? voice : ''}
              onChange={(e) => setVoice(e.target.value)}
              className="w-52 rounded border border-gray-300 bg-gray-50 px-3 py-1.5 text-sm text-gray-800 focus:border-blue-500 focus:outline-none dark:border-gray-600 dark:bg-gray-700 dark:text-gray-200"
            >
              <option value="">Automatic</option>
              {[true, false].map((local) => {
                const group = voices.filter((v) => v.localService === local);
                return group.length > 0 && (
                  <optgroup key={String(local)} label={local ? 'On this computer' : 'Online: the text goes to their maker'}>
                    {group.map((v) => (
                      <option key={v.voiceURI} value={v.voiceURI}>{v.name} [{v.lang.replace('_', '-')}]</option>
                    ))}
                  </optgroup>
                );
              })}
            </select>
            <button
              onClick={() => {
                stopReading();
                readAloud('CamelBee 1, 2, 3.', languageOf(voiceLanguage), voice, 'test', () => {});
              }}
              className="w-[72px] rounded bg-gray-200 py-1.5 text-sm text-gray-700 hover:bg-gray-300 dark:bg-gray-700 dark:text-gray-200 dark:hover:bg-gray-600"
            >
              Try it
            </button>
          </Row>
        )}

      </div>
    </div>
  );
}

function Row({ label, children }: { label: string; children: React.ReactNode }) {
  return (
    <div className="flex items-center justify-end gap-4">
      <span className="text-sm text-gray-600 text-right min-w-[200px] dark:text-gray-300">{label}</span>
      <div className="flex items-center gap-2">{children}</div>
    </div>
  );
}
