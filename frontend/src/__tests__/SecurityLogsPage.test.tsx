import { describe, it, expect, vi, beforeEach } from 'vitest';
import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { SecurityLogsPage } from '../pages/SecurityLogsPage';
import { api, ApiError } from '../api/client';

vi.mock('../api/client', async () => {
  const actual = await vi.importActual<typeof import('../api/client')>('../api/client');
  return {
    ...actual,
    api: {
      ...actual.api,
      listEvents: vi.fn(),
    },
  };
});

describe('SecurityLogsPage', () => {
  const mockedApi = vi.mocked(api);

  beforeEach(() => {
    vi.clearAllMocks();
  });

  it('renders loading state, security audit rows, empty state, and error state', async () => {
    mockedApi.listEvents
      .mockResolvedValueOnce([])
      .mockResolvedValueOnce([
        {
          eventId: 101,
          clientIp: '198.51.100.77',
          httpMethod: 'GET',
          requestPath: '/api/orders',
          eventType: 'RATE_LIMIT_EXCEEDED',
          statusCode: 429,
          ruleTriggered: 'SLIDING_WINDOW',
          detectedAt: '2026-12-13T10:20:00Z',
        },
      ])
      .mockRejectedValueOnce(new ApiError(500, 'Failed to fetch events'));

    const { rerender } = render(<SecurityLogsPage />);
    expect(screen.getByText('Loading security audit events...')).toBeInTheDocument();

    await waitFor(() => {
      expect(screen.getByText('No security audit events recorded yet.')).toBeInTheDocument();
    });

    // Reload via Refresh button
    mockedApi.listEvents.mockResolvedValueOnce([
      {
        eventId: 101,
        clientIp: '198.51.100.77',
        httpMethod: 'GET',
        requestPath: '/api/orders',
        eventType: 'RATE_LIMIT_EXCEEDED',
        statusCode: 429,
        ruleTriggered: 'SLIDING_WINDOW',
        detectedAt: '2026-12-13T10:20:00Z',
      },
    ]);
    const user = userEvent.setup();
    await user.click(screen.getByRole('button', { name: /Refresh Logs/i }));

    await waitFor(() => {
      expect(screen.getByText('RATE_LIMIT_EXCEEDED')).toBeInTheDocument();
      expect(screen.getByText('198.51.100.77')).toBeInTheDocument();
      expect(screen.getByText('429')).toBeInTheDocument();
    });

    mockedApi.listEvents.mockRejectedValueOnce(new ApiError(500, 'Failed to fetch events'));
    rerender(<SecurityLogsPage key="err" />);

    await waitFor(() => {
      expect(screen.getByText('Failed to fetch events')).toBeInTheDocument();
    });
  });
});
