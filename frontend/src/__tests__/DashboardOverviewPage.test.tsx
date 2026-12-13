import { describe, it, expect, vi, beforeEach } from 'vitest';
import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { DashboardOverviewPage } from '../pages/DashboardOverviewPage';
import { api, ApiError } from '../api/client';

vi.mock('../api/client', async () => {
  const actual = await vi.importActual<typeof import('../api/client')>('../api/client');
  return {
    ...actual,
    api: {
      ...actual.api,
      getOverview: vi.fn(),
      sendGatewayTraffic: vi.fn(),
      resetDemo: vi.fn(),
    },
  };
});

describe('DashboardOverviewPage', () => {
  const mockedApi = vi.mocked(api);

  beforeEach(() => {
    vi.clearAllMocks();
  });

  it('shows loading indicator then renders real telemetry stats and empty states', async () => {
    mockedApi.getOverview.mockResolvedValue({
      totalRequests: 48,
      allowedRequests: 40,
      blockedRequests: 8,
      activeApiKeys: 3,
      activePolicies: 2,
      recentEvents: [],
      recentLogs: [],
    });

    render(<DashboardOverviewPage />);
    expect(screen.getByText(/Loading real-time telemetry/i)).toBeInTheDocument();

    await waitFor(() => {
      expect(screen.getByText('48')).toBeInTheDocument();
      expect(screen.getByText('40')).toBeInTheDocument();
      expect(screen.getByText('8')).toBeInTheDocument();
      expect(screen.getByText('No blocked or anomalous events recorded yet.')).toBeInTheDocument();
      expect(screen.getByText('No proxied traffic logs recorded yet.')).toBeInTheDocument();
    });
  });

  it('displays error banner when telemetry request fails', async () => {
    mockedApi.getOverview.mockRejectedValue(new ApiError(503, 'Gateway unreachable'));

    render(<DashboardOverviewPage />);

    await waitFor(() => {
      expect(screen.getByText(/Unable to load gateway telemetry: Gateway unreachable/i)).toBeInTheDocument();
    });
  });

  it('executes valid gateway request, invalid key request, burst, and reset demo flow', async () => {
    mockedApi.getOverview.mockResolvedValue({
      totalRequests: 15,
      allowedRequests: 12,
      blockedRequests: 3,
      activeApiKeys: 2,
      activePolicies: 1,
      recentEvents: [],
      recentLogs: [],
    });

    mockedApi.sendGatewayTraffic
      .mockResolvedValueOnce({
        status: 200,
        remainingTokens: '19',
        retryAfter: null,
        contentType: 'application/json',
        body: '{"items":["Laptop"]}',
      })
      .mockResolvedValueOnce({
        status: 401,
        remainingTokens: null,
        retryAfter: null,
        contentType: 'application/json',
        body: '{"status":401,"error":"Missing, expired, or invalid API key."}',
      });
    mockedApi.resetDemo.mockResolvedValue({ reset: true, clearedKeys: 4 });

    render(<DashboardOverviewPage />);
    await waitFor(() => expect(screen.getByText('15')).toBeInTheDocument());

    const user = userEvent.setup();

    // Burst without key shows validation error
    await user.click(screen.getByRole('button', { name: 'Send Burst (25x)' }));
    expect(screen.getByText(/Enter a valid X-API-Key first/i)).toBeInTheDocument();

    // Valid request renders 200 and remaining header
    await user.type(screen.getByPlaceholderText(/Paste X-API-Key/i), 'asp_live_sample_key');
    await user.click(screen.getByRole('button', { name: 'Send Request' }));

    await waitFor(() => {
      expect(screen.getByText(/HTTP 200 \| X-RateLimit-Remaining: 19/i)).toBeInTheDocument();
      expect(screen.getByText(/\{"items":\["Laptop"\]\}/)).toBeInTheDocument();
    });

    // Invalid key test renders 401
    await user.click(screen.getByRole('button', { name: 'Test Invalid Key (401)' }));
    await waitFor(() => {
      expect(screen.getByText(/HTTP 401/)).toBeInTheDocument();
    });

    // Reset demo requires confirmation
    await user.click(screen.getByRole('button', { name: 'Reset Demo State' }));
    await user.click(screen.getByRole('button', { name: 'Confirm Reset' }));
    await waitFor(() => {
      expect(screen.getByText(/4 keys removed/i)).toBeInTheDocument();
    });
  });
});
