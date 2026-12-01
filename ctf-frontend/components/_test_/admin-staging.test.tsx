import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { act, cleanup, fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import StagingEnvironmentCard from '@/components/admin/staging-environment-card'
import AdminDashboardPage from '@/app/[locale]/admin/page'
import {
  finishStagingEnvironment,
  getAdminStats,
  getStagingStatus,
  startStagingEnvironment,
} from '@/lib/api/admin'

const { authState, router } = vi.hoisted(() => ({
  authState: {
    auth: { isAuthenticated: true, isAdmin: true, user: 'admin' },
    isLoading: false,
  },
  router: { push: vi.fn() },
}))

vi.mock('next/navigation', () => ({
  useRouter: () => router,
  usePathname: () => '/en/admin',
}))
vi.mock('@/lib/hooks/use-auth', () => ({ useAuth: () => authState }))
vi.mock('react-i18next', () => ({ useTranslation: () => ({ t: (key: string) => key }) }))
vi.mock('@/components/admin/content-transfer', () => ({ default: () => null }))
vi.mock('@/lib/api/admin', () => ({
  getAdminStats: vi.fn(),
  getStagingStatus: vi.fn(),
  startStagingEnvironment: vi.fn(),
  finishStagingEnvironment: vi.fn(),
}))

const RELEASE = 'abcdef0123456789abcdef0123456789abcdef01'
const STAGING_URL = 'https://staging.example'

beforeEach(() => {
  vi.clearAllMocks()
  vi.mocked(getStagingStatus).mockResolvedValue({ state: 'disabled' })
})

afterEach(() => {
  cleanup()
  vi.useRealTimers()
  vi.restoreAllMocks()
})

describe('Staging environment card', () => {
  it('shows a running session with its deadline, release and staging link', async () => {
    vi.mocked(getStagingStatus).mockResolvedValue({
      state: 'running',
      expiresAt: '2026-12-01T12:00:00Z',
      release: RELEASE,
      url: STAGING_URL,
    })

    render(<StagingEnvironmentCard />)

    expect(await screen.findByText('admin.staging.state.running')).toBeInTheDocument()
    expect(screen.getByText('admin.staging.expires')).toBeInTheDocument()
    expect(screen.getByText('admin.staging.release')).toBeInTheDocument()

    const link = screen.getByRole('link', { name: /admin\.staging\.open/ })
    expect(link).toHaveAttribute('href', STAGING_URL)
    expect(screen.getByRole('button', { name: /admin\.staging\.finish/ })).toBeInTheDocument()
  })

  it('starts a stopped session and applies the returned status', async () => {
    vi.mocked(getStagingStatus).mockResolvedValue({ state: 'stopped', url: STAGING_URL })
    vi.mocked(startStagingEnvironment).mockResolvedValue({ state: 'starting', url: STAGING_URL })

    render(<StagingEnvironmentCard />)

    fireEvent.click(await screen.findByRole('button', { name: /admin\.staging\.start/ }))

    expect(startStagingEnvironment).toHaveBeenCalledTimes(1)
    expect(
      await screen.findByRole('button', { name: /admin\.staging\.state\.starting/ }),
    ).toBeDisabled()
  })

  it('updates when a session expires or CI starts a new session', async () => {
    vi.useFakeTimers()
    vi.mocked(getStagingStatus)
      .mockResolvedValueOnce({ state: 'running' })
      .mockResolvedValueOnce({ state: 'stopped' })
      .mockResolvedValueOnce({ state: 'running' })

    await act(async () => { render(<StagingEnvironmentCard />) })
    expect(screen.getByText('admin.staging.state.running')).toBeInTheDocument()

    await act(() => vi.advanceTimersByTimeAsync(15_000))
    expect(screen.getByText('admin.staging.state.stopped')).toBeInTheDocument()

    await act(() => vi.advanceTimersByTimeAsync(15_000))
    expect(screen.getByText('admin.staging.state.running')).toBeInTheDocument()
  })

  it('confirms before finishing and resetting a running session', async () => {
    vi.mocked(getStagingStatus).mockResolvedValue({
      state: 'running',
      expiresAt: '2026-12-01T12:00:00Z',
      url: STAGING_URL,
    })
    vi.mocked(finishStagingEnvironment).mockResolvedValue({ state: 'stopped', url: STAGING_URL })

    render(<StagingEnvironmentCard />)

    fireEvent.click(await screen.findByRole('button', { name: /admin\.staging\.finish/ }))

    const dialog = await screen.findByRole('alertdialog')
    expect(within(dialog).getByText('admin.staging.finishDescription')).toBeInTheDocument()
    expect(finishStagingEnvironment).not.toHaveBeenCalled()

    fireEvent.click(within(dialog).getByRole('button', { name: 'admin.staging.finish' }))

    await waitFor(() => expect(finishStagingEnvironment).toHaveBeenCalledTimes(1))
    expect(await screen.findByText('admin.staging.state.stopped')).toBeInTheDocument()
  })

  it('shows the card but disables Start when the feature is not configured', async () => {
    render(<StagingEnvironmentCard />)

    expect(await screen.findByText('admin.staging.state.disabled')).toBeInTheDocument()
    expect(screen.getByText('admin.staging.title')).toBeInTheDocument()
    expect(screen.getByText('admin.staging.notConfigured')).toBeInTheDocument()
    const start = screen.getByRole('button', { name: 'admin.staging.start' })
    expect(start).toBeDisabled()
    fireEvent.click(start)
    expect(startStagingEnvironment).not.toHaveBeenCalled()
  })

  it('shows a safe error with retry when the status cannot be loaded', async () => {
    vi.mocked(getStagingStatus)
      .mockRejectedValueOnce(new Error('Test environment control is unavailable'))
      .mockResolvedValueOnce({ state: 'stopped', url: STAGING_URL })

    render(<StagingEnvironmentCard />)

    expect(await screen.findByRole('alert')).toHaveTextContent(
      'Test environment control is unavailable',
    )
    fireEvent.click(screen.getByRole('button', { name: 'admin.staging.retry' }))

    expect(await screen.findByText('admin.staging.state.stopped')).toBeInTheDocument()
  })

  it('stays visible on the dashboard when statistics fail to load', async () => {
    vi.mocked(getAdminStats).mockRejectedValue(new Error('stats unavailable'))
    vi.mocked(getStagingStatus).mockResolvedValue({
      state: 'running',
      expiresAt: '2026-12-01T12:00:00Z',
      url: STAGING_URL,
    })

    render(<AdminDashboardPage />)

    expect(await screen.findByText('admin.staging.state.running')).toBeInTheDocument()
    expect(screen.getByText('stats unavailable')).toBeInTheDocument()
    expect(screen.queryByText('admin.byCategory')).not.toBeInTheDocument()
  })
})
