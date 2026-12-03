"use client"

import { useCallback, useEffect, useState } from "react"
import Link from "@/components/localized-link"
import { usePathname } from "next/navigation"
import { useAuth } from "@/lib/hooks/use-auth"
import {
  completeOnboardingStep,
  getOnboardingState,
  getStarterContent,
  ONBOARDING_STEPS,
  type OnboardingState,
  type OnboardingStep,
  type StarterContent,
} from "@/lib/api/onboarding"
import { motion, useReducedMotion } from "framer-motion"
import { ChevronRight, Compass } from "lucide-react"

export interface OnboardingBannerLabels {
  stepCounter: string
  continueAction: string
  steps: Record<OnboardingStep, { title: string; hint: string }>
}

/** Which step a real page visit completes. */
function stepForPath(pathname: string, starter: StarterContent | null): OnboardingStep | null {
  const path = pathname.replace(/\/+$/, "")
  if (/(^|\/)courses$/.test(path)) return "courses"
  if (/(^|\/)profile$/.test(path)) return "profile"
  if (path.includes("/lesson/")) return starter ? "lesson" : null
  if (/\/challenges\/[^/]+$/.test(path)) {
    if (!starter) return null
    return path.endsWith(starter.challengeId) ? "challenge" : null
  }
  return null
}

export function OnboardingBanner({ labels }: { labels: OnboardingBannerLabels }) {
  const { auth } = useAuth()
  const reduceMotion = useReducedMotion()
  const pathname = usePathname()
  const [state, setState] = useState<OnboardingState | null>(null)
  const [starter, setStarter] = useState<StarterContent | null>(null)

  const load = useCallback(async () => {
    const [stateResult, starterResult] = await Promise.all([getOnboardingState(), getStarterContent()])
    if (stateResult.success && stateResult.data) setState(stateResult.data)
    if (starterResult.success && starterResult.data) setStarter(starterResult.data)
  }, [])

  useEffect(() => {
    if (!auth.isAuthenticated) return
    void load()
    window.addEventListener("focus", load)
    return () => window.removeEventListener("focus", load)
  }, [auth.isAuthenticated, load])

  // The hints and flag steps complete through real backend events (hint
  // revealed, flag submitted), so poll while they are current.
  useEffect(() => {
    if (!auth.isAuthenticated || !state || state.allDone) return
    if (state.currentStep !== "hints" && state.currentStep !== "flag") return
    const timer = setInterval(() => void load(), 5000)
    return () => clearInterval(timer)
  }, [auth.isAuthenticated, state, load])

  // A real page visit completes the step it belongs to.
  useEffect(() => {
    if (!auth.isAuthenticated || !state || state.allDone) return
    const step = stepForPath(pathname, starter)
    if (!step || !state.currentStep || step !== state.currentStep) return
    if (state.completedSteps.includes(step)) return
    void completeOnboardingStep(step).then((result) => {
      if (result.success && result.data) setState(result.data)
    })
  }, [auth.isAuthenticated, state, pathname, starter])

  if (!auth.isAuthenticated || !state || state.allDone) return null
  if (pathname.includes("/onboarding")) return null

  const currentStep = state.currentStep
  if (!currentStep) return null
  const index = ONBOARDING_STEPS.indexOf(currentStep)
  const stepLabels = labels.steps[currentStep]
  const justDone = stepForPath(pathname, starter) === currentStep && state.completedSteps.includes(currentStep)

  return (
    <motion.div
      initial={reduceMotion ? { opacity: 0 } : { opacity: 0, y: 24 }}
      animate={{ opacity: 1, y: 0 }}
      transition={{ type: "spring", stiffness: 260, damping: 22 }}
      className="fixed bottom-4 left-1/2 z-50 w-[calc(100%-2rem)] max-w-xl -translate-x-1/2"
    >
      <div className="flex items-center gap-3 rounded-2xl border border-border bg-card px-4 py-3 shadow-lg">
        <span className="flex h-9 w-9 shrink-0 items-center justify-center rounded-full bg-primary/15 text-primary">
          <Compass className="h-5 w-5" aria-hidden />
        </span>
        <div className="min-w-0 flex-1">
          <p className="text-xs text-muted-foreground">
            {labels.stepCounter
              .replace("{current}", String(index + 1))
              .replace("{total}", String(ONBOARDING_STEPS.length))}
          </p>
          <p className="truncate text-sm font-semibold">{stepLabels.title}</p>
          {!justDone && <p className="truncate text-xs text-muted-foreground">{stepLabels.hint}</p>}
        </div>
        <Link
          href="/onboarding"
          className="inline-flex shrink-0 items-center gap-1 rounded-lg bg-primary px-4 py-2 text-sm font-semibold text-primary-foreground transition-transform hover:scale-105"
        >
          {labels.continueAction}
          <ChevronRight className="h-4 w-4" aria-hidden />
        </Link>
      </div>
    </motion.div>
  )
}

export default OnboardingBanner
