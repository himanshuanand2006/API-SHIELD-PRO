import React, { useCallback, useEffect, useState } from 'react';
import { api } from '../api/client';
import type { IpRule } from '../types/api';

export const IpRulesPage: React.FC = () => {
  const [rules, setRules] = useState<IpRule[]>([]);
  const [loading, setLoading] = useState<boolean>(true);
  const [submitting, setSubmitting] = useState<boolean>(false);
  const [deletingId, setDeletingId] = useState<string>('');

  const [cidrOrIp, setCidrOrIp] = useState('');
  const [ruleType, setRuleType] = useState<'BLOCK' | 'ALLOW'>('BLOCK');
  const [reason, setReason] = useState('');
  const [errorMsg, setErrorMsg] = useState<string>('');
  const [successMsg, setSuccessMsg] = useState<string>('');

  const load = useCallback(async () => {
    try {
      const list = await api.listIpRules();
      setRules(list);
      setErrorMsg('');
    } catch (err) {
      setErrorMsg(err instanceof Error ? err.message : 'Failed to load IP rules.');
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    load();
  }, [load]);

  const handleAdd = async (e: React.FormEvent) => {
    e.preventDefault();
    if (submitting) return;
    setErrorMsg('');
    setSuccessMsg('');

    const trimmed = cidrOrIp.trim();
    if (!trimmed) {
      setErrorMsg('Please enter an IP address or CIDR range.');
      return;
    }

    setSubmitting(true);
    try {
      const created = await api.addIpRule({ cidrOrIp: trimmed, ruleType, reason: reason.trim() });
      setCidrOrIp('');
      setReason('');
      setSuccessMsg(`Added ${created.ruleType} rule for ${created.cidrOrIp}.`);
      await load();
    } catch (err) {
      setErrorMsg(err instanceof Error ? err.message : 'Failed to add IP rule.');
    } finally {
      setSubmitting(false);
    }
  };

  const handleDelete = async (ruleId: string, target: string) => {
    if (deletingId) return;
    setErrorMsg('');
    setSuccessMsg('');
    setDeletingId(ruleId);
    try {
      await api.deleteIpRule(ruleId);
      setSuccessMsg(`Removed IP rule for ${target}.`);
      await load();
    } catch (err) {
      setErrorMsg(err instanceof Error ? err.message : 'Failed to delete IP rule.');
    } finally {
      setDeletingId('');
    }
  };

  return (
    <div className="space-y-6">
      <div className="flex items-center justify-between">
        <h2 className="text-2xl font-bold text-slate-900">IP Allow / Block Rules</h2>
        <button
          type="button"
          disabled={loading}
          onClick={load}
          className="px-3 py-1.5 rounded bg-slate-900 text-white text-xs font-semibold hover:bg-slate-800 disabled:opacity-50"
        >
          {loading ? 'Loading...' : 'Refresh'}
        </button>
      </div>

      <form onSubmit={handleAdd} className="bg-white p-5 rounded-lg border border-slate-200 flex flex-wrap gap-3 items-end">
        <div>
          <label className="block text-xs font-semibold text-slate-600 mb-1">IP or CIDR</label>
          <input
            type="text"
            value={cidrOrIp}
            onChange={(e) => setCidrOrIp(e.target.value)}
            placeholder="e.g., 203.0.113.0/24"
            className="border rounded px-3 py-2 text-sm"
          />
        </div>
        <div>
          <label className="block text-xs font-semibold text-slate-600 mb-1">Rule Type</label>
          <select
            value={ruleType}
            onChange={(e) => setRuleType(e.target.value as 'BLOCK' | 'ALLOW')}
            className="border rounded px-3 py-2 text-sm"
          >
            <option value="BLOCK">BLOCK</option>
            <option value="ALLOW">ALLOW</option>
          </select>
        </div>
        <div className="flex-1 min-w-[200px]">
          <label className="block text-xs font-semibold text-slate-600 mb-1">Reason</label>
          <input
            type="text"
            value={reason}
            onChange={(e) => setReason(e.target.value)}
            placeholder="Reason (e.g., Known scraper subnet)"
            className="w-full border rounded px-3 py-2 text-sm"
          />
        </div>
        <button
          type="submit"
          disabled={submitting}
          className="bg-blue-900 hover:bg-blue-950 text-white px-4 py-2 rounded text-sm font-semibold disabled:opacity-50"
        >
          {submitting ? 'Adding...' : 'Add Rule'}
        </button>
      </form>

      {errorMsg && (
        <div className="p-3 rounded-lg bg-red-50 border border-red-200 text-red-800 text-xs">
          {errorMsg}
        </div>
      )}

      {successMsg && (
        <div className="p-3 rounded-lg bg-emerald-50 border border-emerald-200 text-emerald-800 text-xs font-medium">
          {successMsg}
        </div>
      )}

      <div className="bg-white rounded-lg border border-slate-200 p-5">
        {loading ? (
          <p className="text-sm text-slate-500">Loading IP rules...</p>
        ) : !rules.length ? (
          <p className="text-sm text-slate-500">No IP allow or block rules configured yet.</p>
        ) : (
          <table className="w-full text-left border-collapse text-sm">
            <thead>
              <tr className="bg-slate-100 border-b">
                <th className="py-2 px-3">IP / CIDR</th>
                <th className="py-2 px-3">Type</th>
                <th className="py-2 px-3">Reason</th>
                <th className="py-2 px-3">Action</th>
              </tr>
            </thead>
            <tbody>
              {rules.map((r) => (
                <tr key={r.ruleId} className="border-b border-slate-100">
                  <td className="py-2 px-3 font-mono text-xs">{r.cidrOrIp}</td>
                  <td className="py-2 px-3 text-xs font-bold">
                    <span className={r.ruleType === 'BLOCK' ? 'text-red-700' : 'text-emerald-700'}>{r.ruleType}</span>
                  </td>
                  <td className="py-2 px-3 text-slate-600">{r.reason || '-'}</td>
                  <td className="py-2 px-3">
                    <button
                      type="button"
                      disabled={deletingId === r.ruleId}
                      onClick={() => handleDelete(r.ruleId, r.cidrOrIp)}
                      className="text-xs font-semibold text-red-700 hover:underline disabled:opacity-50"
                    >
                      {deletingId === r.ruleId ? 'Deleting...' : 'Delete'}
                    </button>
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        )}
      </div>
    </div>
  );
};
