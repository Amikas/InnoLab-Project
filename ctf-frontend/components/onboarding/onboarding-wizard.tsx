"use client"

import { useCallback, useEffect, useState } from "react"
import { AnimatePresence, motion, useReducedMotion } from "framer-motion"
import Link from "@/components/localized-link"
import { useRouter } from "next/navigation"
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
import {
  BookOpen,
  Check,
  ChevronRight,
  Flag,
  GraduationCap,
  Lightbulb,
  PartyPopper,
  Rocket,
  Trophy,
  UserRound,
} from "lucide-react"

export interface OnboardingLabels {
  title: string
  subtitle: string
  stepCounter: string
  skip: string
  steps: Record<OnboardingStep, { title: string; body: string; action: string; hint: string }>
  finish: { title: string; message: string; action: string }
}

const STEP_ICONS: Record<OnboardingStep, typeof Rocket> = {
  welcome: Rocket,
  courses: GraduationCap,
  lesson: BookOpen,
  challenge: Flag,
  hints: Lightbulb,
  flag: Trophy,
  profile: UserRound,
}

const spring = { type: "spring" as const, stiffness: 320, damping: 24 }
const softSpring = { type: "spring" as const, stiffness: 210, damping: 20 }

function stepTarget(step: OnboardingStep, starter: StarterContent | null): string | null {
  switch (step) {
    case "courses":
      // Browsing courses never depends on starter content.
      return "/courses"
    case "lesson":
      return starter
        ? `/courses/${starter.courseSlug}/lesson/${starter.lessonId}`
        : "/courses"
    case "challenge":
    case "hints":
    case "flag":
      return starter ? `/challenges/${starter.challengeId}` : "/challenges"
    case "profile":
      return "/profile"
    default:
      return null
  }
}

function Confetti({ active }: { active: boolean }) {
  const reduceMotion = useReducedMotion()
  if (reduceMotion || !active) return null
  return (
    <div aria-hidden className="pointer-events-none absolute inset-0 overflow-hidden">
      {Array.from({ length: 20 }).map((_, index) => {
        const angle = (index / 20) * Math.PI * 2
        const distance = 110 + (index % 6) * 26
        const colors = ["#22c55e", "#3b82f6", "#f59e0b", "#ec4899", "#a855f7"]
        return (
          <motion.span
            key={index}
            className="absolute left-1/2 top-1/3 h-3 w-2 rounded-sm"
            style={{ backgroundColor: colors[index % colors.length] }}
            initial={{ x: 0, y: 0, opacity: 1, scale: 1, rotate: 0 }}
            animate={{
              x: Math.cos(angle) * distance,
              y: Math.sin(angle) * distance + 60,
              opacity: 0,
              scale: 0.5,
              rotate: 200 + index * 30,
            }}
            transition={{ duration: 1.4, ease: "easeOut" }}
          />
        )
      })}
    </div>
  )
}

export function OnboardingWizard({ labels }: { labels: OnboardingLabels }) {
  const { auth } = useAuth()
  const reduceMotion = useReducedMotion()
  const router = useRouter()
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

  if (!auth.isAuthenticated || !state) return null

  const allDone = state.allDone
  const currentStep = state.currentStep ?? "welcome"
  const currentIndex = ONBOARDING_STEPS.indexOf(currentStep)
  const stepLabels = labels.steps[currentStep]
  const target = stepTarget(currentStep, starter)

  const handlePrimary = async () => {
    if (currentStep === "welcome" || !target) {
      const result = await completeOnboardingStep(currentStep)
      if (result.success && result.data) setState(result.data)
      return
    }
    router.push(target)
  }

  return (
    <section className="relative min-h-[70vh] px-4 py-12 sm:px-6 lg:px-8">
      <Confetti active={allDone} />
      <div className="mx-auto max-w-5xl">
        <div className="flex items-start justify-between gap-4">
          <div>
            <h1 className="text-3xl font-bold sm:text-4xl">{labels.title}</h1>
            <p className="mt-2 text-muted-foreground">{labels.subtitle}</p>
          </div>
          {!allDone && (
            <Link href="/" className="text-sm text-muted-foreground underline-offset-4 hover:underline">
              {labels.skip}
            </Link>
          )}
        </div>

        <div className="mt-8 grid gap-8 lg:grid-cols-[260px_1fr]">
          {/* Step rail: one active step, the rest greyed out */}
          <ol className="space-y-1">
            {ONBOARDING_STEPS.map((step, index) => {
              const done = state.completedSteps.includes(step)
              const active = step === currentStep && !allDone
              const Icon = STEP_ICONS[step]
              return (
                <motion.li
                  key={step}
                  initial={reduceMotion ? { opacity: 0 } : { opacity: 0, x: -12 }}
                  animate={{ opacity: 1, x: 0 }}
                  transition={{ ...softSpring, delay: reduceMotion ? 0 : index * 0.05 }}
                  className={`flex items-center gap-3 rounded-lg px-3 py-2 ${
                    active ? "bg-primary/10 text-foreground" : done ? "text-foreground/80" : "text-muted-foreground/50"
                  }`}
                >
                  <span
                    className={`flex h-8 w-8 shrink-0 items-center justify-center rounded-full text-sm ${
                      done ? "bg-primary text-primary-foreground" : active ? "bg-primary/20 text-primary" : "bg-muted text-muted-foreground/50"
                    }`}
                  >
                    {done ? <Check className="h-4 w-4" aria-hidden /> : <Icon className="h-4 w-4" aria-hidden />}
                  </span>
                  <span className={`text-sm ${active ? "font-semibold" : ""}`}>{labels.steps[step].title}</span>
                </motion.li>
              )
            })}
          </ol>

          {/* Current step panel */}
          <div className="relative rounded-2xl border border-border bg-card p-8 shadow-sm">
            <AnimatePresence mode="wait">
              {allDone ? (
                <motion.div
                  key="finish"
                  initial={reduceMotion ? { opacity: 0 } : { opacity: 0, y: 16, scale: 0.97 }}
                  animate={{ opacity: 1, y: 0, scale: 1 }}
                  exit={{ opacity: 0 }}
                  transition={spring}
                  className="text-center"
                >
                  <Trophy className="mx-auto h-14 w-14 text-primary" aria-hidden />
                  <h2 className="mt-4 text-2xl font-bold">{labels.finish.title}</h2>
                  <p className="mt-2 text-muted-foreground">{labels.finish.message}</p>
                  <Link
                    href="/"
                    className="mt-6 inline-flex items-center gap-2 rounded-lg bg-primary px-8 py-4 text-lg font-semibold text-primary-foreground transition-transform hover:scale-105"
                  >
                    {labels.finish.action}
                    <ChevronRight className="h-5 w-5" aria-hidden />
                  </Link>
                </motion.div>
              ) : (
                <motion.div
                  key={currentStep}
                  initial={reduceMotion ? { opacity: 0 } : { opacity: 0, y: 20, scale: 0.98 }}
                  animate={{ opacity: 1, y: 0, scale: 1 }}
                  exit={reduceMotion ? { opacity: 0 } : { opacity: 0, y: -12, scale: 0.98 }}
                  transition={softSpring}
                >
                  <p className="text-sm font-medium text-muted-foreground">
                    {labels.stepCounter
                      .replace("{current}", String(currentIndex + 1))
                      .replace("{total}", String(ONBOARDING_STEPS.length))}
                  </p>
                  <h2 className="mt-2 text-2xl font-bold">{stepLabels.title}</h2>
                  <p className="mt-3 text-muted-foreground">{stepLabels.body}</p>

                  <button
                    type="button"
                    onClick={handlePrimary}
                    disabled={!target && currentStep !== "welcome"}
                    className="mt-8 inline-flex items-center gap-2 rounded-lg bg-primary px-8 py-4 text-lg font-semibold text-primary-foreground transition-transform hover:scale-105 disabled:cursor-not-allowed disabled:opacity-50"
                  >
                    {stepLabels.action}
                    <ChevronRight className="h-5 w-5" aria-hidden />
                  </button>

                  <div className="mt-6 h-2 rounded-full bg-muted overflow-hidden" aria-hidden>
                    <motion.div
                      className="h-full rounded-full bg-primary"
                      initial={false}
                      animate={{ width: `${((currentIndex + 1) / ONBOARDING_STEPS.length) * 100}%` }}
                      transition={softSpring}
                    />
                  </div>
                  <span className="sr-only" aria-live="polite">
                    {stepLabels.title}
                  </span>
                </motion.div>
              )}
            </AnimatePresence>
          </div>
        </div>
      </div>
    </section>
  )
}

export function OnboardingResume({ labels }: { labels: { title: string; body: string; action: string } }) {
  const { auth } = useAuth()
  const [state, setState] = useState<OnboardingState | null>(null)

  useEffect(() => {
    if (!auth.isAuthenticated) return
    void getOnboardingState().then((result) => {
      if (result.success && result.data) setState(result.data)
    })
  }, [auth.isAuthenticated])

  if (!auth.isAuthenticated || !state || state.allDone) return null

  return (
    <div className="mx-auto flex w-[calc(100%-2rem)] max-w-3xl flex-col items-center gap-2 rounded-xl border border-primary/30 bg-primary/5 px-6 py-4 sm:flex-row sm:justify-center sm:gap-4">
      <PartyPopper className="h-5 w-5 shrink-0 text-primary" aria-hidden />
      <div className="text-center sm:text-left">
        <p className="font-semibold">{labels.title}</p>
        <p className="text-sm text-muted-foreground">{labels.body}</p>
      </div>
      <Link
        href="/onboarding"
        className="shrink-0 rounded-lg bg-primary px-5 py-2 text-center font-semibold text-primary-foreground transition-transform hover:scale-105"
      >
        {labels.action}
      </Link>
    </div>
  )
}

export default OnboardingWizard
