import { beforeEach, describe, expect, it, vi } from 'vitest'
import { fireEvent, render, screen } from '@testing-library/react'
import { OnboardingWizard } from '../onboarding/onboarding-wizard'
import { completeOnboardingStep, getOnboardingState, getStarterContent } from '@/lib/api/onboarding'
import { useAuth } from '@/lib/hooks/use-auth'
import { getDictionary } from '@/lib/i18n/dictionaries'

vi.mock('@/lib/api/onboarding', async (importOriginal) => ({
  ...(await importOriginal<typeof import('@/lib/api/onboarding')>()),
  getOnboardingState: vi.fn(),
  getStarterContent: vi.fn(),
  completeOnboardingStep: vi.fn(),
}))

const push = vi.fn()
vi.mock('@/lib/hooks/use-auth', () => ({ useAuth: vi.fn() }))
vi.mock('next/navigation', () => ({
  useRouter: () => ({ push, replace: vi.fn(), prefetch: vi.fn() }),
  usePathname: () => '/en/onboarding',
}))

const labels = getDictionary('en').onboarding
const starter = { courseSlug: 'web-basics', lessonId: 7, challengeId: 'chal-1' }

function setAuth(isAuthenticated: boolean) {
  vi.mocked(useAuth).mockReturnValue({ auth: { isAuthenticated } } as never)
}

function mockState(state: { completedSteps: string[]; currentStep: string | null; allDone: boolean }) {
  vi.mocked(getOnboardingState).mockResolvedValue({ success: true, data: state } as never)
}

beforeEach(() => {
  vi.clearAllMocks()
  setAuth(true)
  vi.mocked(getStarterContent).mockResolvedValue({ success: true, data: starter } as never)
})

describe('OnboardingWizard', () => {
  it('shows the welcome step first with one active button', async () => {
    mockState({ completedSteps: [], currentStep: 'welcome', allDone: false })
    render(<OnboardingWizard labels={labels} />)

    expect(await screen.findByRole('heading', { name: labels.steps.welcome.title })).toBeInTheDocument()
    expect(screen.getByRole('button', { name: new RegExp(labels.steps.welcome.action) })).toBeEnabled()
    // every step of the tour is listed in the rail
    for (const key of ['courses', 'lesson', 'challenge', 'hints', 'flag', 'profile'] as const) {
      expect(screen.getByText(labels.steps[key].title)).toBeInTheDocument()
    }
    expect(screen.getByRole('link', { name: labels.skip })).toHaveAttribute('href', '/en')
  })

  it('advances in place when the welcome step is acknowledged', async () => {
    mockState({ completedSteps: [], currentStep: 'welcome', allDone: false })
    vi.mocked(completeOnboardingStep).mockResolvedValue({
      success: true,
      data: { completedSteps: ['welcome'], currentStep: 'courses', allDone: false },
    } as never)

    render(<OnboardingWizard labels={labels} />)
    fireEvent.click(await screen.findByRole('button', { name: new RegExp(labels.steps.welcome.action) }))

    expect(completeOnboardingStep).toHaveBeenCalledWith('welcome')
    expect(await screen.findByRole('heading', { name: labels.steps.courses.title })).toBeInTheDocument()
  })

  it('sends the student to the real page for later steps', async () => {
    mockState({ completedSteps: ['welcome'], currentStep: 'courses', allDone: false })
    render(<OnboardingWizard labels={labels} />)

    fireEvent.click(await screen.findByRole('button', { name: new RegExp(labels.steps.courses.action) }))
    expect(push).toHaveBeenCalledWith('/courses')
  })

  it('routes the lesson and challenge steps to the starter content', async () => {
    mockState({ completedSteps: ['welcome', 'courses'], currentStep: 'lesson', allDone: false })
    render(<OnboardingWizard labels={labels} />)
    fireEvent.click(await screen.findByRole('button', { name: new RegExp(labels.steps.lesson.action) }))
    expect(push).toHaveBeenCalledWith('/courses/web-basics/lesson/7')

    vi.mocked(getOnboardingState).mockResolvedValue({
      success: true,
      data: { completedSteps: ['welcome', 'courses', 'lesson'], currentStep: 'challenge', allDone: false },
    } as never)
    render(<OnboardingWizard labels={labels} />)
    fireEvent.click(await screen.findAllByRole('button', { name: new RegExp(labels.steps.challenge.action) }).then((els) => els[els.length - 1]))
    expect(push).toHaveBeenCalledWith('/challenges/chal-1')
  })

  it('shows the finish panel when the tour is complete', async () => {
    mockState({ completedSteps: [], currentStep: null, allDone: true })
    render(<OnboardingWizard labels={labels} />)
    expect(await screen.findByRole('heading', { name: labels.finish.title })).toBeInTheDocument()
  })
})
