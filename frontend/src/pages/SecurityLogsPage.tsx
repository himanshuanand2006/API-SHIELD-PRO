import React, { useCallback, useEffect, useState } from 'react';
import { api } from '../api/client';
import type { SecurityEvent } from '../types/api';

export const SecurityLogsPage: React.FC = () => {
  const [events, setEvents] = useState<SecurityEvent[]>([]);
  const [loading, setLoading] = useState<boolean>(true);
  const [errorMsg, setErrorMsg] = useState<string>('');

  const load = useCallback(async () => {
    setLoading(true);
    try {
      const list = await api.listEvents();
      setEvents(list);
      setErrorMsg('');
    } catch (err) {
      setErrorMsg(err instanceof Error ? err.message : 'Failed to fetch security audit logs.');
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    load();
  }, [load]);

  return (
    <div className="space-y-4">
      <div className="flex items-center justify-between">
        <h2 className="text-2xl font-bold text-slate-900">Security Audit Events</h2>
        <button
          type="button"
          disabled={loading}
          onClick={load}
          className="px-3 py-1.5 rounded bg-slate-900 text-white text-xs font-semibold hover:bg-slate-800 disabled:opacity-50"
        >
          {loading ? 'Loading...' : 'Refresh Logs'}
        </button>
      </div>

      {errorMsg && (
        <div className="p-3 rounded-lg bg-red-50 border border-red-200 text-red-800 text-xs">
          {errorMsg}
        </div>
      )}

      <div className="bg-white rounded-lg border border-slate-200 p-5 overflow-x-auto">
        {loading && !events.length ? (
          <p className="text-sm text-slate-500">Loading security audit events...</p>
        ) : !events.length ? (
          <p className="text-sm text-slate-500">No security audit events recorded yet.</p>
        ) : (
          <table className="w-full text-left border-collapse text-sm">
            <thead>
              <tr className="bg-slate-100 border-b">
                <th className="py-2 px-3">Time</th>
                <th className="py-2 px-3">Client IP</th>
                <th className="py-2 px-3">Request</th>
                <th className="py-2 px-3">Event Type</th>
                <th className="py-2 px-3">Rule</th>
                <th className="py-2 px-3">Outcome (HTTP)</th>
              </tr>
            </thead>
            <tbody>
              {events.map((ev) => (
                <tr key={ev.eventId} className="border-b border-slate-100">
                  <td className="py-2 px-3 text-xs text-slate-500">{ev.detectedAt}</td>
                  <td className="py-2 px-3 font-mono text-xs">{ev.clientIp}</td>
                  <td className="py-2 px-3 font-mono text-xs">{ev.httpMethod} {ev.requestPath}</td>
                  <td className="py-2 px-3 font-semibold text-red-700">{ev.eventType}</td>
                  <td className="py-2 px-3 text-xs text-slate-600">{ev.ruleTriggered || '-'}</td>
                  <td className="py-2 px-3 font-bold">{ev.statusCode}</td>
                </tr>
              ))}
            </tbody>
          </table>
        )}
      </div>
    </div>
  );
};
