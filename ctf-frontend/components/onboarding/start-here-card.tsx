"use client"

import { useCallback, useEffect, useState } from "react"
import { AnimatePresence, motion, useReducedMotion } from "framer-motion"
import Link from "@/components/localized-link"
import { useAuth } from "@/lib/hooks/use-auth"
import {
  completeOnboardingStep,
  getOnboardingProgress,
  type OnboardingProgress,
  type OnboardingStep,
} from "@/lib/api/onboarding"
import { BookOpen, Check, Flag, Sparkles, Trophy, UserRound } from "lucide-react"

export interface OnboardingLabels {
  title: string
  subtitle: string
  progress: string
  steps: Record<OnboardingStep, { title: string; description: string; action: string }>
  complete: { badge: string; message: string }
}

interface StepDefinition {
  key: OnboardingStep
  href: string
  Icon: typeof UserRound
  /** Clicking navigates and ticks the step off; steps without it tick off elsewhere. */
  markOnClick: boolean
}

const STEPS: StepDefinition[] = [
  { key: "profile", href: "/profile", Icon: UserRound, markOnClick: true },
  { key: "firstFlag", href: "/challenges", Icon: Flag, markOnClick: false },
  { key: "firstLesson", href: "/courses", Icon: BookOpen, markOnClick: true },
]

const EMPTY_PROGRESS: OnboardingProgress = {
  profileDone: false,
  firstFlagDone: false,
  firstLessonDone: false,
}

const spring = { type: "spring" as const, stiffness: 320, damping: 22 }
const softSpring = { type: "spring" as const, stiffness: 200, damping: 18 }

function doneCount(progress: OnboardingProgress): number {
  return STEPS.filter((step) => progress[stepKeyToField(step.key)]).length
}

function stepKeyToField(key: OnboardingStep): keyof OnboardingProgress {
  return key === "profile" ? "profileDone" : key === "firstFlag" ? "firstFlagDone" : "firstLessonDone"
}

function Confetti({ active }: { active: boolean }) {
  const reduceMotion = useReducedMotion()
  if (reduceMotion || !active) return null
  return (
    <div aria-hidden className="pointer-events-none absolute inset-0 overflow-hidden">
      {Array.from({ length: 16 }).map((_, index) => {
        const angle = (index / 16) * Math.PI * 2
        const distance = 70 + (index % 5) * 18
        const colors = ["#22c55e", "#3b82f6", "#f59e0b", "#ec4899", "#a855f7"]
        return (
          <motion.span
            key={index}
            className="absolute left-1/2 top-1/2 h-2.5 w-2.5 rounded-sm"
            style={{ backgroundColor: colors[index % colors.length] }}
            initial={{ x: 0, y: 0, opacity: 1, scale: 1, rotate: 0 }}
            animate={{
              x: Math.cos(angle) * distance,
              y: Math.sin(angle) * distance - 20,
              opacity: 0,
              scale: 0.4,
              rotate: 180 + index * 25,
            }}
            transition={{ duration: 1.1, ease: "easeOut" }}
          />
        )
      })}
    </div>
  )
}

export function StartHereCard({ labels }: { labels: OnboardingLabels }) {
  const { auth } = useAuth()
  const reduceMotion = useReducedMotion()
  const [progress, setProgress] = useState<OnboardingProgress>(EMPTY_PROGRESS)
  const [loaded, setLoaded] = useState(false)
  const [celebrated, setCelebrated] = useState(false)

  const load = useCallback(async () => {
    const result = await getOnboardingProgress()
    if (result.success && result.data) {
      setProgress(result.data)
      if (doneCount(result.data) === STEPS.length) setCelebrated(true)
    }
    setLoaded(true)
  }, [])

  useEffect(() => {
    if (!auth.isAuthenticated) return
    void load()
    // The flag step ticks off in the backend when a flag is submitted, so pick
    // up changes whenever the student comes back to the page.
    window.addEventListener("focus", load)
    return () => window.removeEventListener("focus", load)
  }, [auth.isAuthenticated, load])

  if (!auth.isAuthenticated || !loaded) return null

  const done = doneCount(progress)
  const allDone = done === STEPS.length

  const handleClick = async (step: StepDefinition) => {
    if (!step.markOnClick || progress[stepKeyToField(step.key)]) return
    const optimistic = { ...progress, [stepKeyToField(step.key)]: true }
    setProgress(optimistic)
    if (doneCount(optimistic) === STEPS.length) setCelebrated(true)
    const result = await completeOnboardingStep(step.key)
    if (result.success && result.data) setProgress(result.data)
  }

  return (
    <section aria-label={labels.title} className="relative py-10 px-4 sm:px-6 lg:px-8">
      <motion.div
        initial={reduceMotion ? { opacity: 0 } : { opacity: 0, y: 24, scale: 0.97 }}
        animate={{ opacity: 1, y: 0, scale: 1 }}
        transition={softSpring}
        className="relative max-w-3xl mx-auto rounded-2xl border border-border bg-card p-6 shadow-sm overflow-hidden"
      >
        <Confetti active={celebrated && allDone} />

        <div className="flex items-start justify-between gap-4">
          <div>
            <h2 className="text-2xl font-bold flex items-center gap-2">
              <Sparkles className="h-6 w-6 text-primary" aria-hidden />
              {labels.title}
            </h2>
            <p className="text-muted-foreground mt-1">{labels.subtitle}</p>
          </div>
          {allDone ? (
            <motion.div
              initial={reduceMotion ? { opacity: 0 } : { scale: 0, rotate: -20 }}
              animate={{ opacity: 1, scale: 1, rotate: 0 }}
              transition={spring}
              className="flex items-center gap-2 rounded-full bg-primary/10 px-3 py-1.5 text-primary font-semibold whitespace-nowrap"
            >
              <Trophy className="h-5 w-5" aria-hidden />
              {labels.complete.badge}
            </motion.div>
          ) : (
            <p className="text-sm text-muted-foreground whitespace-nowrap">
              {labels.progress.replace("{done}", String(done)).replace("{total}", String(STEPS.length))}
            </p>
          )}
        </div>

        <div className="mt-4 h-2 rounded-full bg-muted overflow-hidden" aria-hidden>
          <motion.div
            className="h-full rounded-full bg-primary"
            initial={false}
            animate={{ width: `${(done / STEPS.length) * 100}%` }}
            transition={softSpring}
          />
        </div>

        <ol className="mt-6 space-y-3">
          {STEPS.map((step, index) => {
            const isDone = progress[stepKeyToField(step.key)]
            const label = labels.steps[step.key]
            return (
              <motion.li
                key={step.key}
                initial={reduceMotion ? { opacity: 0 } : { opacity: 0, y: 14, scale: 0.96 }}
                animate={{ opacity: 1, y: 0, scale: 1 }}
                transition={{ ...softSpring, delay: reduceMotion ? 0 : index * 0.09 }}
              >
                <Link
                  href={step.href}
                  onClick={() => handleClick(step)}
                  className={`flex items-center gap-4 rounded-xl border p-4 transition-colors ${
                    isDone ? "border-primary/40 bg-primary/10" : "border-border bg-background hover:border-primary/50"
                  }`}
                >
                  <span
                    className={`flex h-10 w-10 shrink-0 items-center justify-center rounded-full ${
                      isDone ? "bg-primary text-primary-foreground" : "bg-muted text-muted-foreground"
                    }`}
                  >
                    {isDone ? (
                      <motion.span
                        initial={reduceMotion ? { opacity: 0 } : { scale: 0 }}
                        animate={{ opacity: 1, scale: 1 }}
                        transition={spring}
                      >
                        <Check className="h-5 w-5" aria-hidden />
                      </motion.span>
                    ) : (
                      <step.Icon className="h-5 w-5" aria-hidden />
                    )}
                  </span>
                  <span className="flex-1">
                    <span className="font-semibold block">{label.title}</span>
                    <span className="text-sm text-muted-foreground">{label.description}</span>
                  </span>
                  <span className="text-sm font-medium text-primary">{label.action}</span>
                </Link>
              </motion.li>
            )
          })}
        </ol>

        <AnimatePresence>
          {allDone && (
            <motion.p
              initial={reduceMotion ? { opacity: 0 } : { opacity: 0, y: 8 }}
              animate={{ opacity: 1, y: 0 }}
              exit={{ opacity: 0 }}
              transition={spring}
              className="mt-4 text-center text-sm text-muted-foreground"
            >
              {labels.complete.message}
            </motion.p>
          )}
        </AnimatePresence>
      </motion.div>
    </section>
  )
}

export default StartHereCard
