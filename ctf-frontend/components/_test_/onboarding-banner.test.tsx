import { beforeEach, describe, expect, it, vi } from 'vitest'
import { render, screen, waitFor } from '@testing-library/react'
import { OnboardingBanner } from '../onboarding/onboarding-banner'
import { completeOnboardingStep, getOnboardingState, getStarterContent } from '@/lib/api/onboarding'
import { useAuth } from '@/lib/hooks/use-auth'
import { getDictionary } from '@/lib/i18n/dictionaries'

vi.mock('@/lib/api/onboarding', async (importOriginal) => ({
  ...(await importOriginal<typeof import('@/lib/api/onboarding')>()),
  getOnboardingState: vi.fn(),
  getStarterContent: vi.fn(),
  completeOnboardingStep: vi.fn(),
}))

let currentPath = '/en/courses'
vi.mock('@/lib/hooks/use-auth', () => ({ useAuth: vi.fn() }))
vi.mock('next/navigation', () => ({
  usePathname: () => currentPath,
  useRouter: () => ({ push: vi.fn(), replace: vi.fn(), prefetch: vi.fn() }),
}))

const labels = getDictionary('en').onboarding
const bannerLabels = {
  stepCounter: labels.banner.stepCounter,
  continueAction: labels.banner.continueAction,
  steps: labels.steps,
}
const starter = { courseSlug: 'web-basics', lessonId: 7, challengeId: 'chal-1' }

function mockState(state: { completedSteps: string[]; currentStep: string | null; allDone: boolean }) {
  vi.mocked(getOnboardingState).mockResolvedValue({ success: true, data: state } as never)
}

beforeEach(() => {
  vi.clearAllMocks()
  currentPath = '/en/courses'
  vi.mocked(useAuth).mockReturnValue({ auth: { isAuthenticated: true } } as never)
  vi.mocked(getStarterContent).mockResolvedValue({ success: true, data: starter } as never)
  vi.mocked(completeOnboardingStep).mockResolvedValue({
    success: true,
    data: { completedSteps: ['courses'], currentStep: 'lesson', allDone: false },
  } as never)
})

describe('OnboardingBanner', () => {
  it('completes the step when the student visits its page', async () => {
    mockState({ completedSteps: ['welcome'], currentStep: 'courses', allDone: false })
    render(<OnboardingBanner labels={bannerLabels} />)

    expect(await screen.findByText(labels.steps.courses.title)).toBeInTheDocument()
    await waitFor(() => expect(completeOnboardingStep).toHaveBeenCalledWith('courses'))
  })

  it('shows the hint while the step is not done yet', async () => {
    currentPath = '/en/challenges/chal-1'
    mockState({ completedSteps: ['welcome', 'courses', 'lesson', 'challenge'], currentStep: 'hints', allDone: false })
    render(<OnboardingBanner labels={bannerLabels} />)

    expect(await screen.findByText(labels.steps.hints.hint)).toBeInTheDocument()
    expect(completeOnboardingStep).not.toHaveBeenCalled()
    expect(screen.getByRole('link', { name: new RegExp(bannerLabels.continueAction) })).toHaveAttribute('href', '/en/onboarding')
  })

  it('stays hidden on the wizard route and when the tour is done', async () => {
    currentPath = '/en/onboarding'
    mockState({ completedSteps: [], currentStep: 'welcome', allDone: false })
    const { unmount } = render(<OnboardingBanner labels={bannerLabels} />)
    await waitFor(() => expect(getOnboardingState).toHaveBeenCalled())
    expect(screen.queryByText(labels.steps.welcome.title)).not.toBeInTheDocument()
    unmount()

    currentPath = '/en/courses'
    mockState({ completedSteps: [], currentStep: null, allDone: true })
    render(<OnboardingBanner labels={bannerLabels} />)
    await waitFor(() => expect(getOnboardingState).toHaveBeenCalledTimes(2))
    expect(screen.queryByRole('link')).not.toBeInTheDocument()
  })
})
