import { beforeEach, describe, expect, it, vi } from 'vitest'
import { fireEvent, render, screen } from '@testing-library/react'
import { StartHereCard } from '../onboarding/start-here-card'
import { completeOnboardingStep, getOnboardingProgress } from '@/lib/api/onboarding'
import { useAuth } from '@/lib/hooks/use-auth'
import { getDictionary } from '@/lib/i18n/dictionaries'

vi.mock('@/lib/api/onboarding', () => ({
  getOnboardingProgress: vi.fn(),
  completeOnboardingStep: vi.fn(),
}))
vi.mock('@/lib/hooks/use-auth', () => ({ useAuth: vi.fn() }))
vi.mock('next/navigation', () => ({
  useRouter: () => ({ push: vi.fn(), replace: vi.fn(), prefetch: vi.fn() }),
  usePathname: () => '/en',
}))

const labels = getDictionary('en').onboarding

function setAuth(isAuthenticated: boolean) {
  vi.mocked(useAuth).mockReturnValue({ auth: { isAuthenticated } } as never)
}

beforeEach(() => {
  vi.clearAllMocks()
  setAuth(true)
})

describe('StartHereCard', () => {
  it('renders nothing when the user is not logged in', async () => {
    setAuth(false)
    const { container } = render(<StartHereCard labels={labels} />)
    expect(container).toBeEmptyDOMElement()
    expect(getOnboardingProgress).not.toHaveBeenCalled()
  })

  it('lists all three steps and ticks one off on click', async () => {
    vi.mocked(getOnboardingProgress).mockResolvedValue({
      success: true,
      data: { profileDone: false, firstFlagDone: false, firstLessonDone: false },
    })
    vi.mocked(completeOnboardingStep).mockResolvedValue({
      success: true,
      data: { profileDone: true, firstFlagDone: false, firstLessonDone: false },
    })

    render(<StartHereCard labels={labels} />)

    expect(await screen.findByText(labels.steps.profile.title)).toBeInTheDocument()
    expect(screen.getByText(labels.steps.firstFlag.title)).toBeInTheDocument()
    expect(screen.getByText(labels.steps.firstLesson.title)).toBeInTheDocument()
    expect(screen.getByText(labels.progress.replace('{done}', '0').replace('{total}', '3'))).toBeInTheDocument()

    fireEvent.click(screen.getByText(labels.steps.profile.action))
    expect(completeOnboardingStep).toHaveBeenCalledWith('profile')
    expect(await screen.findByText(labels.progress.replace('{done}', '1').replace('{total}', '3'))).toBeInTheDocument()
  })

  it('does not tick the flag step from a click, it completes through the backend', async () => {
    vi.mocked(getOnboardingProgress).mockResolvedValue({
      success: true,
      data: { profileDone: false, firstFlagDone: false, firstLessonDone: false },
    })

    render(<StartHereCard labels={labels} />)
    fireEvent.click(await screen.findByText(labels.steps.firstFlag.action))
    expect(completeOnboardingStep).not.toHaveBeenCalled()
  })

  it('shows the completion badge when every step is done', async () => {
    vi.mocked(getOnboardingProgress).mockResolvedValue({
      success: true,
      data: { profileDone: true, firstFlagDone: true, firstLessonDone: true },
    })

    render(<StartHereCard labels={labels} />)
    expect(await screen.findByText(labels.complete.badge)).toBeInTheDocument()
    expect(screen.getByText(labels.complete.message)).toBeInTheDocument()
  })
})
