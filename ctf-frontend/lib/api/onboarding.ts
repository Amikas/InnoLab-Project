// API functions for onboarding progress
import { apiClient } from './client'
import type { ApiResult } from '@/lib/types'

export type OnboardingStep = 'profile' | 'firstFlag' | 'firstLesson'

export interface OnboardingProgress {
    profileDone: boolean
    firstFlagDone: boolean
    firstLessonDone: boolean
}

function normalize(value: Partial<OnboardingProgress> | null | undefined): OnboardingProgress {
    return {
        profileDone: value?.profileDone === true,
        firstFlagDone: value?.firstFlagDone === true,
        firstLessonDone: value?.firstLessonDone === true,
    }
}

export async function getOnboardingProgress(): Promise<ApiResult<OnboardingProgress>> {
    try {
        const progress = await apiClient.get<Partial<OnboardingProgress>>('/api/onboarding')
        return { success: true, data: normalize(progress) }
    } catch (error) {
        console.error('Error fetching onboarding progress:', error)
        return { success: false, error: error instanceof Error ? error.message : 'Failed to fetch onboarding progress' }
    }
}

export async function completeOnboardingStep(step: OnboardingStep): Promise<ApiResult<OnboardingProgress>> {
    try {
        const progress = await apiClient.post<Partial<OnboardingProgress>>(`/api/onboarding/steps/${step}`)
        return { success: true, data: normalize(progress) }
    } catch (error) {
        console.error('Error completing onboarding step:', error)
        return { success: false, error: error instanceof Error ? error.message : 'Failed to complete onboarding step' }
    }
}
