import React, { useEffect, useState } from 'react';
import { api } from '../api/client';
import type { IpRule } from '../types/api';

export const IpRulesPage: React.FC = () => {
  const [rules, setRules] = useState<IpRule[]>([]);
  const [cidrOrIp, setCidrOrIp] = useState('');
  const [ruleType, setRuleType] = useState<'BLOCK' | 'ALLOW'>('BLOCK');
  const [reason, setReason] = useState('');

  const load = async () => setRules(await api.listIpRules());
  useEffect(() => {
    load().catch(() => undefined);
  }, []);

  const handleAdd = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!cidrOrIp.trim()) return;
    await api.addIpRule({ cidrOrIp: cidrOrIp.trim(), ruleType, reason: reason.trim() });
    setCidrOrIp('');
    setReason('');
    await load();
  };

  return (
    <div className="space-y-6">
      <h2 className="text-2xl font-bold text-slate-900">IP Allow / Block Rules</h2>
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
        <button type="submit" className="bg-blue-900 text-white px-4 py-2 rounded text-sm font-semibold">
          Add Rule
        </button>
      </form>

      <div className="bg-white rounded-lg border border-slate-200 p-5">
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
                    onClick={() => api.deleteIpRule(r.ruleId).then(load)}
                    className="text-xs font-semibold text-red-700 hover:underline"
                  >
                    Delete
                  </button>
                </td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
    </div>
  );
};
