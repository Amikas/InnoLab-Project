// API functions for the onboarding tour
import { apiClient } from './client'
import type { ApiResult } from '@/lib/types'

export type OnboardingStep =
    | 'welcome'
    | 'courses'
    | 'lesson'
    | 'challenge'
    | 'hints'
    | 'flag'
    | 'profile'

export const ONBOARDING_STEPS: OnboardingStep[] = [
    'welcome',
    'courses',
    'lesson',
    'challenge',
    'hints',
    'flag',
    'profile',
]

export interface OnboardingState {
    completedSteps: OnboardingStep[]
    currentStep: OnboardingStep | null
    allDone: boolean
}

export interface StarterContent {
    courseSlug: string
    lessonId: number
    challengeId: string
}

function normalizeState(value: Partial<OnboardingState> | null | undefined): OnboardingState {
    const completed = (value?.completedSteps ?? []).filter((step): step is OnboardingStep =>
        ONBOARDING_STEPS.includes(step as OnboardingStep),
    )
    return {
        completedSteps: ONBOARDING_STEPS.filter((step) => completed.includes(step)),
        currentStep: value?.currentStep ?? null,
        allDone: value?.allDone === true,
    }
}

export async function getOnboardingState(): Promise<ApiResult<OnboardingState>> {
    try {
        const state = await apiClient.get<Partial<OnboardingState>>('/api/onboarding')
        return { success: true, data: normalizeState(state) }
    } catch (error) {
        console.error('Error fetching onboarding state:', error)
        return { success: false, error: error instanceof Error ? error.message : 'Failed to fetch onboarding state' }
    }
}

export async function completeOnboardingStep(step: OnboardingStep): Promise<ApiResult<OnboardingState>> {
    try {
        const state = await apiClient.post<Partial<OnboardingState>>(`/api/onboarding/steps/${step}`)
        return { success: true, data: normalizeState(state) }
    } catch (error) {
        console.error('Error completing onboarding step:', error)
        return { success: false, error: error instanceof Error ? error.message : 'Failed to complete onboarding step' }
    }
}

export async function getStarterContent(): Promise<ApiResult<StarterContent>> {
    try {
        const starter = await apiClient.get<StarterContent>('/api/onboarding/starter')
        return { success: true, data: starter }
    } catch (error) {
        console.error('Error fetching starter content:', error)
        return { success: false, error: error instanceof Error ? error.message : 'Failed to fetch starter content' }
    }
}
