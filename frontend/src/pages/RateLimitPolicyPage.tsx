import React, { useEffect, useState } from 'react';
import { api } from '../api/client';
import type { AlgorithmType, RateLimitPolicy } from '../types/api';

export const RateLimitPolicyPage: React.FC = () => {
  const [policies, setPolicies] = useState<RateLimitPolicy[]>([]);
  const [policyName, setPolicyName] = useState('');
  const [algorithm, setAlgorithm] = useState<AlgorithmType>('TOKEN_BUCKET');
  const [maxRequests, setMaxRequests] = useState(30);
  const [windowSeconds, setWindowSeconds] = useState(60);
  const [burstCapacity, setBurstCapacity] = useState(15);
  const [refillRate, setRefillRate] = useState(5);
  const [statusMsg, setStatusMsg] = useState('');

  const loadPolicies = async () => {
    setPolicies(await api.listPolicies());
  };

  useEffect(() => {
    loadPolicies().catch(() => setStatusMsg('Failed to load policies.'));
  }, []);

  const handleSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!policyName.trim() || burstCapacity <= 0 || refillRate <= 0 || maxRequests <= 0) {
      setStatusMsg('Please enter a policy name and positive limits.');
      return;
    }
    try {
      await api.createPolicy({
        policyName: policyName.trim(),
        algorithm,
        maxRequests,
        windowSeconds,
        burstCapacity,
        refillRate,
      });
      setPolicyName('');
      setStatusMsg('Policy saved and active.');
      await loadPolicies();
    } catch (err) {
      setStatusMsg(err instanceof Error ? err.message : 'Save failed');
    }
  };

  return (
    <div className="space-y-6">
      <h2 className="text-2xl font-bold text-slate-900">Rate-Limit Policies</h2>
      <div className="grid grid-cols-1 lg:grid-cols-2 gap-6">
        <form onSubmit={handleSubmit} className="bg-white p-5 rounded-lg border border-slate-200 space-y-4">
          <h3 className="text-base font-bold text-slate-800">Create New Policy</h3>
          <div>
            <label className="block text-xs font-semibold text-slate-600 mb-1">Policy Name</label>
            <input
              type="text"
              value={policyName}
              onChange={(e) => setPolicyName(e.target.value)}
              placeholder="e.g., checkout-strict"
              className="w-full border rounded px-3 py-2 text-sm"
            />
          </div>
          <div>
            <label className="block text-xs font-semibold text-slate-600 mb-1">Algorithm Strategy</label>
            <select
              value={algorithm}
              onChange={(e) => setAlgorithm(e.target.value as AlgorithmType)}
              className="w-full border rounded px-3 py-2 text-sm"
            >
              <option value="TOKEN_BUCKET">Token Bucket (Burst + Refill)</option>
              <option value="SLIDING_WINDOW">Sliding Window (Strict Rolling Quota)</option>
            </select>
          </div>
          <div className="grid grid-cols-2 gap-3">
            <div>
              <label className="block text-xs font-semibold text-slate-600 mb-1">Burst Capacity</label>
              <input
                type="number"
                min={1}
                value={burstCapacity}
                onChange={(e) => setBurstCapacity(Number(e.target.value))}
                className="w-full border rounded px-3 py-2 text-sm"
              />
            </div>
            <div>
              <label className="block text-xs font-semibold text-slate-600 mb-1">Refill Rate (req/sec)</label>
              <input
                type="number"
                min={1}
                value={refillRate}
                onChange={(e) => setRefillRate(Number(e.target.value))}
                className="w-full border rounded px-3 py-2 text-sm"
              />
            </div>
            <div>
              <label className="block text-xs font-semibold text-slate-600 mb-1">Max Requests / Window</label>
              <input
                type="number"
                min={1}
                value={maxRequests}
                onChange={(e) => setMaxRequests(Number(e.target.value))}
                className="w-full border rounded px-3 py-2 text-sm"
              />
            </div>
            <div>
              <label className="block text-xs font-semibold text-slate-600 mb-1">Window (seconds)</label>
              <input
                type="number"
                min={1}
                value={windowSeconds}
                onChange={(e) => setWindowSeconds(Number(e.target.value))}
                className="w-full border rounded px-3 py-2 text-sm"
              />
            </div>
          </div>
          <button type="submit" className="bg-blue-900 text-white px-4 py-2 rounded text-sm font-semibold">
            Save Policy
          </button>
          {statusMsg && <p className="text-xs text-slate-600">{statusMsg}</p>}
        </form>

        <div className="bg-white p-5 rounded-lg border border-slate-200">
          <h3 className="text-base font-bold text-slate-800 mb-3">Configured Policies</h3>
          <table className="w-full text-left border-collapse text-sm">
            <thead>
              <tr className="bg-slate-100 border-b">
                <th className="py-2 px-3">Name</th>
                <th className="py-2 px-3">Algorithm</th>
                <th className="py-2 px-3">Limits</th>
                <th className="py-2 px-3">Status</th>
              </tr>
            </thead>
            <tbody>
              {policies.map((p) => (
                <tr key={p.policyId} className="border-b border-slate-100">
                  <td className="py-2 px-3 font-semibold">{p.policyName}</td>
                  <td className="py-2 px-3 text-xs">{p.algorithm}</td>
                  <td className="py-2 px-3 text-xs text-slate-600">
                    {p.algorithm === 'TOKEN_BUCKET'
                      ? `burst=${p.burstCapacity}, ${p.refillRate}/s`
                      : `${p.maxRequests} / ${p.windowSeconds}s`}
                  </td>
                  <td className="py-2 px-3 text-xs font-semibold text-emerald-700">
                    {p.active ? 'ACTIVE' : 'INACTIVE'}
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </div>
    </div>
  );
};
