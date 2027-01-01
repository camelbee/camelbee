import { Routes, Route, Navigate } from 'react-router-dom';
import { NavBar } from '@/components/NavBar';
import { ChatPanel } from '@/components/ChatPanel';
import { AgentBar } from '@/components/AgentBar';
import { ErrorBoundary } from '@/components/ErrorBoundary';
import { AuthGate } from '@/components/AuthGate';
import { DebuggerPage } from '@/pages/DebuggerPage';
import { MetricsPage } from '@/pages/MetricsPage';
import { SettingsPage } from '@/pages/SettingsPage';
import { useThemeSync } from '@/hooks/useTheme';

export default function App() {
  useThemeSync();

  return (
    <AuthGate>
    <div className="flex h-screen flex-col bg-gray-100 text-gray-800 dark:bg-gray-950 dark:text-gray-200">
      <NavBar />
      <AgentBar />
      <div className="relative flex min-h-0 flex-1">
      <main className="flex min-w-0 flex-1 flex-col">
      <ErrorBoundary>
        <Routes>
          <Route path="/debugger" element={<DebuggerPage />} />
          <Route path="/metrics" element={<MetricsPage />} />
          <Route path="/settings" element={<SettingsPage />} />
          <Route path="*" element={<Navigate to="/debugger" replace />} />
        </Routes>
      </ErrorBoundary>
      </main>
      <ChatPanel />
      </div>
    </div>
    </AuthGate>
  );
}