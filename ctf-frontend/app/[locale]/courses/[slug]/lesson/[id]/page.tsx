import type { Metadata } from "next"
import Link from "@/components/localized-link"
import { notFound } from "next/navigation"
import { 
  ArrowLeft, 
  Clock, 
  Play, 
  ExternalLink, 
  AlertTriangle,
  CheckCircle,
  ListChecks,
  Target,
  Bug,
  Wrench
} from "lucide-react"
import { getCourseBySlug, Lesson } from "@/lib/api/courses"
import { getAllChallenges } from "@/lib/api/challenges"
import { requireAuth } from "@/lib/actions/auth"
import { sanitizeHtml } from "@/lib/sanitize"
import { extractAllHeadings, formatDuration, resolveLinkedChallenges } from "@/lib/lesson-utils"
import LessonContent from "@/components/lesson-content"
import { ProgressIndicator } from "@/components/lesson/progress-indicator"
import { TableOfContents } from "@/components/lesson/table-of-contents"
import { LessonNav, getAdjacentLessons } from "@/components/lesson/lesson-nav"
import { cn } from "@/lib/utils"
import { getDictionary } from "@/lib/i18n/dictionaries"
import { resolveLocale } from "@/lib/i18n/config"
import { localizedAlternates } from "@/lib/i18n/metadata"
import { pickLocalized, getLocalizedArray } from "@/lib/i18n/content"

interface Props {
  params: Promise<{ locale: string; slug: string; id: string }>
}

export async function generateMetadata({ params }: Props): Promise<Metadata> {
  const { locale: raw, slug, id } = await params
  const locale = resolveLocale(raw)
  const dict = getDictionary(locale)
  const course = await getCourseBySlug(slug)

  if (!course) return { title: dict.courses.notFound }

  const lesson = findLesson(course.modules, parseInt(id))
  if (!lesson) return { title: dict.courses.lessonNotFound }

  const lessonTitle = pickLocalized(lesson.title, lesson.titleDe, locale)
  const courseTitle = pickLocalized(course.title, course.titleDe, locale)

  return {
    title: `${lessonTitle} | ${courseTitle} | ${dict.nav.platformName}`,
    description: `${lessonTitle} – ${courseTitle}`,
    alternates: localizedAlternates(locale, `/courses/${slug}/lesson/${id}`),
  }
}

export const dynamic = 'force-dynamic'

function findLesson(modules: any[], lessonId: number): Lesson | null {
  for (const mod of modules) {
    for (const lesson of mod.lessons) {
      if (lesson.id === lessonId) {
        return lesson
      }
    }
  }
  return null
}

function getDifficultyColor(difficulty: string | null): string {
  const colors: Record<string, string> = {
    'Beginner': 'text-green-400',
    'Intermediate': 'text-yellow-400',
    'Advanced': 'text-red-400',
  }
  return colors[difficulty || ''] || 'text-muted-foreground'
}

function formatChallengeCategory(category: string): string {
  return category
    .split("-")
    .map((word) => word.charAt(0).toUpperCase() + word.slice(1))
    .join(" ")
}

const CHALLENGE_DIFFICULTY_COLORS: Record<string, string> = {
  easy: "text-green-400",
  medium: "text-yellow-400",
  hard: "text-red-400",
}

// Calculate total lessons in course
function getTotalLessons(modules: any[]): number {
  return modules.reduce((total, module) => total + (module.lessons?.length || 0), 0)
}

export default async function LessonDetailPage({ params }: Props) {
  const { locale: rawLocale, slug, id } = await params
  const locale = resolveLocale(rawLocale)
  const dict = getDictionary(locale)
  await requireAuth(rawLocale)
  const course = await getCourseBySlug(slug)
  
  if (!course) {
    notFound()
  }
  
  const lesson = findLesson(course.modules, parseInt(id))
  
  if (!lesson) {
    notFound()
  }

  // Resolve linked challenges against the catalogue; deleted ids are skipped.
  const challengeIds = lesson.challengeIds ?? []
  const allChallenges = challengeIds.length > 0
    ? await getAllChallenges().catch(() => [])
    : []
  const linkedChallenges = resolveLinkedChallenges(challengeIds, allChallenges)
  
  const moduleContainingLesson = course.modules.find((mod: any) => 
    mod.lessons.some((l: Lesson) => l.id === lesson.id)
  )
  
  // Get adjacent lessons for navigation
  const { prev, next } = getAdjacentLessons(course.modules, parseInt(id))
  const totalLessons = getTotalLessons(course.modules)
  const currentLessonIndex = course.modules.reduce((idx: number, m: any) => {
    const inModule = m.lessons.findIndex((l: Lesson) => l.id === lesson.id)
    if (inModule >= 0) return idx + inModule
    return idx + m.lessons.length
  }, 0)
  
  // Extract headings for TOC
  const localizedContent = pickLocalized(lesson.content, lesson.contentDe, locale)
  const localizedExplanation = pickLocalized(lesson.detailedExplanation, lesson.detailedExplanationDe, locale)
  const localizedIncidents = getLocalizedArray(lesson.realWorldIncidents, lesson.realWorldIncidentsDe, locale)
  const localizedTakeaways = getLocalizedArray(lesson.keyTakeaways, lesson.keyTakeawaysDe, locale)
  const headings = extractAllHeadings(localizedContent || '', localizedExplanation || '')

  return (
    <div className="min-h-screen bg-background">
      {/* Hero Header */}
      <div className="border-b border-border bg-card/50">
        <div className="max-w-7xl mx-auto px-4 sm:px-6 lg:px-8 py-6">
          {/* Back navigation */}
          <Link
            href={`/courses/${slug}`}
            className="inline-flex items-center gap-2 text-sm text-muted-foreground hover:text-foreground mb-4 transition-colors"
          >
            <ArrowLeft className="w-4 h-4" />
            Back to {pickLocalized(course.title, course.titleDe, locale)}
          </Link>
          
          {/* Breadcrumb */}
          <div className="flex items-center gap-2 text-sm text-muted-foreground mb-3">
            <span>{pickLocalized(course.title, course.titleDe, locale)}</span>
            <span>/</span>
            <span>{moduleContainingLesson ? pickLocalized(moduleContainingLesson.title, moduleContainingLesson.titleDe, locale) : ''}</span>
          </div>
          
          {/* Title and meta row */}
          <div className="flex flex-col lg:flex-row lg:items-start lg:justify-between gap-4">
            <div className="flex-1">
              <h1 className="text-2xl sm:text-3xl font-bold text-foreground mb-3">
                {pickLocalized(lesson.title, lesson.titleDe, locale)}
              </h1>
              
              {/* Meta badges */}
              <div className="flex flex-wrap items-center gap-3">
                {course.difficulty && (
                  <span className={`text-base font-medium ${getDifficultyColor(course.difficulty)}`}>
                    {course.difficulty}
                  </span>
                )}
                {course.estimatedMinutes && (
                  <div className="flex items-center gap-1.5 text-sm text-muted-foreground">
                    <Clock className="w-4 h-4" />
                    <span>{formatDuration(course.estimatedMinutes)}</span>
                  </div>
                )}
                {lesson.videoUrl && (
                  <a
                    href={lesson.videoUrl}
                    target="_blank"
                    rel="noopener noreferrer"
                    className="inline-flex items-center gap-2 px-3 py-1.5 rounded-md bg-primary/10 text-primary hover:bg-primary/20 transition-colors text-sm"
                  >
                    <Play className="w-4 h-4" />
                    Watch Video
                  </a>
                )}
              </div>
            </div>
            
            {/* Progress indicator */}
            <div className="w-full lg:w-64 shrink-0">
              <ProgressIndicator
                currentLessonId={parseInt(id)}
                totalLessons={totalLessons}
                completedLessons={0} // placeholder for now
              />
            </div>
          </div>
        </div>
      </div>
      
      {/* Warning callout for security content */}
      <div className="max-w-7xl mx-auto px-4 sm:px-6 lg:px-8 py-4">
        <div className="flex flex-col gap-2 px-4 py-3 rounded-lg bg-red-500/10 border border-red-500/20">
          <div className="flex items-center gap-2">
            <span className="text-base font-semibold text-red-400">Educational Purpose Only</span>
          </div>
          <span className="text-base text-white">The code examples in this lesson demonstrate vulnerabilities for educational purposes. Never use these techniques on systems without explicit authorization.</span>
        </div>
      </div>
      
      {/* Main content area with TOC sidebar */}
      <div className="max-w-7xl mx-auto px-4 sm:px-6 lg:px-8 py-6">
        <div className="flex flex-col lg:flex-row lg:items-start gap-8">
          {/* Main content */}
          <main className="flex-1 min-w-0 lg:max-w-4xl">
            {/* Theory Section */}
            {localizedContent && (
              <section className="mb-8">
                <div className="flex items-center gap-3 mb-4">
                  <h2 className="text-xl font-semibold text-foreground">Theory</h2>
                </div>
                <div className="bg-card rounded-lg border border-border p-6">
                  <LessonContent content={sanitizeHtml(localizedContent)} />
                </div>
              </section>
            )}
            
            {/* Detailed Explanation Section */}
            {localizedExplanation && (
              <section className="mb-8">
                <div className="flex items-center gap-3 mb-4">
                  <h2 className="text-xl font-semibold text-foreground">In-Depth Analysis</h2>
                </div>
                <div className="bg-card rounded-lg border border-border p-6">
                  <LessonContent content={sanitizeHtml(localizedExplanation)} />
                </div>
              </section>
            )}
            
            {/* Real World Incidents */}
            {localizedIncidents.length > 0 && (
              <section className="mb-8">
                <h2 className="text-xl font-semibold text-foreground mb-4">Real-World Incidents</h2>
                <div className="bg-card rounded-lg border border-border p-6">
                  <ul className="space-y-2">
                    {localizedIncidents.map((incident, index) => (
                      <li key={index} className="text-muted-foreground text-sm">{incident}</li>
                    ))}
                  </ul>
                </div>
              </section>
            )}
            
            {/* Linked Challenges */}
            {linkedChallenges.length > 0 && (
              <section className="mb-8">
                <div className="flex items-center gap-3 mb-4">
                  <div className="p-2 rounded-lg bg-purple-500/10">
                    <Target className="w-5 h-5 text-purple-500" />
                  </div>
                  <h2 className="text-xl font-semibold text-foreground">{dict.courses.practice}</h2>
                </div>
                <div className="bg-card rounded-lg border border-border p-6">
                  <div className="grid gap-3">
                    {linkedChallenges.map((challenge) => {
                      const challengeTitle = pickLocalized(challenge.title, challenge.titleDe, locale)
                      const difficultyColor = CHALLENGE_DIFFICULTY_COLORS[challenge.difficulty] || "text-muted-foreground"

                      return (
                        <Link
                          key={challenge.id}
                          href={`/challenges/${challenge.id}`}
                          className="flex items-center justify-between gap-4 p-4 rounded-lg border border-border hover:border-primary/50 hover:bg-muted/30 transition-all group"
                        >
                          <div className="min-w-0">
                            <div className="mb-1 flex flex-wrap items-center gap-2">
                              <span className="text-xs px-3 py-1 bg-primary/10 text-primary rounded-full">
                                {formatChallengeCategory(challenge.category)}
                              </span>
                              <span className={`text-xs font-semibold ${difficultyColor}`}>
                                {challenge.difficulty.toUpperCase()}
                              </span>
                            </div>
                            <span className="font-medium">{challengeTitle}</span>
                          </div>
                          <div className="flex shrink-0 items-center gap-3">
                            <span className="text-sm font-semibold text-accent">
                              {challenge.points} {dict.challenges.pts}
                            </span>
                            <ExternalLink className="w-4 h-4 text-muted-foreground group-hover:text-primary transition-colors" />
                          </div>
                        </Link>
                      )
                    })}
                  </div>
                </div>
              </section>
            )}
            
            {/* External References */}
            {lesson.externalReferences && lesson.externalReferences.length > 0 && (
              <section className="mb-8">
                <div className="flex items-center gap-3 mb-4">
                  <h2 className="text-xl font-semibold text-foreground">Tools & Resources</h2>
                </div>
                <div className="bg-card rounded-lg border border-border p-6">
                  <ul className="space-y-2">
                    {lesson.externalReferences.map((ref, index) => (
                      <li key={index}>
                        <a
                          href={ref}
                          target="_blank"
                          rel="noopener noreferrer"
                          className="flex items-center gap-2 text-primary hover:underline"
                        >
                          <ExternalLink className="w-4 h-4" />
                          <span className="truncate">{ref}</span>
                        </a>
                      </li>
                    ))}
                  </ul>
                </div>
              </section>
            )}
            
            {localizedTakeaways.length > 0 && (
              <section className="mb-8">
                <div className="flex items-center gap-3 mb-4">
                  <h2 className="text-xl font-semibold text-foreground">Key Takeaways</h2>
                </div>
                <div className="bg-green-500/10 rounded-lg border border-green-500/20 p-6">
                  <ul className="space-y-3">
                    {localizedTakeaways.map((takeaway: string, i: number) => (
                      <li key={i} className="flex items-start gap-3">
                        <CheckCircle className="w-5 h-5 text-green-500 shrink-0 mt-0.5" />
                        <span className="text-foreground">{takeaway}</span>
                      </li>
                    ))}
                  </ul>
                </div>
              </section>
            )}
            
            {/* Lesson Navigation */}
            <section>
              <LessonNav
                prevLesson={prev}
                nextLesson={next}
                courseSlug={slug}
              />
            </section>
          </main>
          
          {/* TOC Sidebar - Desktop only */}
          <aside className="hidden lg:block w-56 shrink-0 sticky top-24">
            <TableOfContents headings={headings} />
          </aside>
        </div>
      </div>
    </div>
  )
}