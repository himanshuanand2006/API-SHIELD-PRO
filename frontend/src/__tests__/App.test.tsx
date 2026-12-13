import { describe, it, expect, vi, beforeEach, afterEach } from 'vitest';
import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { App } from '../App';
import { api, ApiError } from '../api/client';

vi.mock('../api/client', async () => {
  const actual = await vi.importActual<typeof import('../api/client')>('../api/client');
  return {
    ...actual,
    api: {
      ...actual.api,
      hasAdminToken: vi.fn(() => false),
      clearAdminToken: vi.fn(),
      subscribeUnauthorized: vi.fn(() => () => {}),
      checkHealth: vi.fn(),
      verifyAndLoginAdmin: vi.fn(),
      getOverview: vi.fn(),
    },
  };
});

describe('App Authentication and Backend Health', () => {
  const mockedApi = vi.mocked(api);

  beforeEach(() => {
    vi.clearAllMocks();
    mockedApi.hasAdminToken.mockReturnValue(false);
    mockedApi.subscribeUnauthorized.mockReturnValue(() => {});
  });

  afterEach(() => {
    vi.restoreAllMocks();
  });

  it('displays backend disconnected banner and allows retry', async () => {
    mockedApi.checkHealth
      .mockResolvedValueOnce({ connected: false, detail: 'Backend unreachable' })
      .mockResolvedValueOnce({ connected: true });

    render(<App />);

    await waitFor(() => {
      expect(screen.getByText('Disconnected')).toBeInTheDocument();
      expect(screen.getByText(/Backend Disconnected:/)).toBeInTheDocument();
    });

    const user = userEvent.setup();
    await user.click(screen.getByRole('button', { name: 'Retry Connection' }));

    await waitFor(() => {
      expect(screen.getByText('Connected')).toBeInTheDocument();
      expect(screen.queryByText(/Backend Disconnected:/)).not.toBeInTheDocument();
    });
  });

  it('rejects invalid admin token and authenticates with valid token then logs out', async () => {
    mockedApi.checkHealth.mockResolvedValue({ connected: true });
    mockedApi.verifyAndLoginAdmin
      .mockRejectedValueOnce(new ApiError(401, 'Missing or invalid admin token.'))
      .mockResolvedValueOnce({ authenticated: true, role: 'ADMIN' });
    mockedApi.getOverview.mockResolvedValue({
      totalRequests: 12,
      allowedRequests: 10,
      blockedRequests: 2,
      activeApiKeys: 3,
      activePolicies: 2,
      recentEvents: [],
      recentLogs: [],
    });

    render(<App />);

    const user = userEvent.setup();
    const tokenInput = screen.getByLabelText(/Admin Token/i);

    await user.type(tokenInput, 'wrong-token');
    await user.click(screen.getByRole('button', { name: /Sign In to Control Plane/i }));

    await waitFor(() => {
      expect(screen.getByText('Missing or invalid admin token.')).toBeInTheDocument();
    });

    await user.clear(tokenInput);
    await user.type(tokenInput, 'valid-admin-token');
    await user.click(screen.getByRole('button', { name: /Sign In to Control Plane/i }));

    await waitFor(() => {
      expect(screen.getByText('Traffic & Security Overview')).toBeInTheDocument();
      expect(screen.getByRole('button', { name: 'Sign Out' })).toBeInTheDocument();
    });

    await user.click(screen.getByRole('button', { name: 'Sign Out' }));

    expect(mockedApi.clearAdminToken).toHaveBeenCalledTimes(1);
    expect(screen.getByText('Administrator Sign In')).toBeInTheDocument();
  });
});
