import React, { useEffect, useState } from 'react';
import { api, type RuntimeMode } from './api/client';
import { DashboardOverviewPage } from './pages/DashboardOverviewPage';
import { RateLimitPolicyPage } from './pages/RateLimitPolicyPage';
import { ApiKeysPage } from './pages/ApiKeysPage';
import { IpRulesPage } from './pages/IpRulesPage';
import { SecurityLogsPage } from './pages/SecurityLogsPage';

type Tab = 'overview' | 'policies' | 'keys' | 'ip' | 'logs';

export const App: React.FC = () => {
  const [tab, setTab] = useState<Tab>('overview');
  const [mode, setMode] = useState<RuntimeMode>(api.getMode());

  useEffect(() => {
    return api.subscribeMode(setMode);
  }, []);

  const navItems: { id: Tab; label: string }[] = [
    { id: 'overview', label: 'Traffic Overview' },
    { id: 'policies', label: 'Rate-Limit Policies' },
    { id: 'keys', label: 'API Keys' },
    { id: 'ip', label: 'IP Rules' },
    { id: 'logs', label: 'Security Logs' },
  ];

  return (
    <div className="min-h-screen flex bg-slate-50">
      <aside className="w-64 bg-slate-900 text-slate-100 p-5 flex flex-col">
        <div className="mb-8">
          <h1 className="text-lg font-bold tracking-tight">API Shield Pro</h1>
          <p className="text-xs text-slate-400">Intelligent Gateway Console</p>
        </div>
        <nav className="space-y-1.5 flex-1">
          {navItems.map((item) => (
            <button
              key={item.id}
              onClick={() => setTab(item.id)}
              className={`w-full text-left px-3 py-2 rounded text-sm font-medium transition ${
                tab === item.id ? 'bg-blue-900 text-white' : 'text-slate-300 hover:bg-slate-800'
              }`}
            >
              {item.label}
            </button>
          ))}
        </nav>
        <div className="pt-4 border-t border-slate-800 space-y-2">
          <div className="flex items-center gap-2 text-xs">
            <span
              className={`inline-block w-2 h-2 rounded-full ${
                mode === 'live' ? 'bg-emerald-400' : 'bg-amber-400'
              }`}
            />
            <span className="text-slate-200 font-medium">
              {mode === 'live' ? 'Live Gateway Backend' : 'Interactive Web Sandbox'}
            </span>
          </div>
          {mode === 'sandbox' && (
            <button
              onClick={() => api.retryLiveBackend()}
              className="text-[11px] text-sky-300 hover:underline block"
            >
              Reconnect Live Backend
            </button>
          )}
          <div className="text-[11px] text-slate-400">
            Spring Cloud Gateway + Redis + PostgreSQL
          </div>
        </div>
      </aside>
      <main className="flex-1 p-6 max-w-6xl">
        {tab === 'overview' && <DashboardOverviewPage />}
        {tab === 'policies' && <RateLimitPolicyPage />}
        {tab === 'keys' && <ApiKeysPage />}
        {tab === 'ip' && <IpRulesPage />}
        {tab === 'logs' && <SecurityLogsPage />}
      </main>
    </div>
  );
};

export default App;
