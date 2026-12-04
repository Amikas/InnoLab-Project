// User profile data, loaded server-side from the authenticated backend API.
import { cookies } from 'next/headers'

export interface RecentSolve {
  id: number
  username: string
  challengeId: string
  challengeTitle: string
  pointsEarned: number
  solvedAt: string
  category: string
}

export interface UserProfile {
  username: string
  email: string
  createdAt: string
  memberSince: string
  rank: string
  totalPoints: number
  challengesSolved: number
  streak: number
  timeSpent: string
  recentSolves: RecentSolve[]
}

interface AccountInfo {
  username?: string
  email?: string | null
  createdAt?: string
}

interface SolveResponse {
  id: number
  username: string
  challengeId: string
  challengeTitle: string
  pointsEarned: number | null
  solvedAt: string
}

const MAX_RECENT_SOLVES = 4

function apiBaseUrl(): string {
  const publicUrl = process.env.NEXT_PUBLIC_API_URL
  if (process.env.API_URL) return process.env.API_URL
  // A relative NEXT_PUBLIC_API_URL is for the browser proxy, not usable in Node.
  if (publicUrl && /^https?:\/\//i.test(publicUrl)) return publicUrl
  return 'http://localhost:8080'
}

/**
 * Server components do not send browser cookies automatically, and the session
 * lives in an HttpOnly cookie, so forward it to the API. Outside a request scope
 * (e.g. build time) there is nothing to forward; the request fails closed.
 */
async function sessionHeaders(): Promise<HeadersInit | undefined> {
  try {
    const cookie = (await cookies()).toString()
    return cookie ? { Cookie: cookie } : undefined
  } catch {
    return undefined
  }
}

async function loadCategories(base: string, headers: HeadersInit | undefined): Promise<Map<string, string>> {
  try {
    const response = await fetch(`${base}/api/challenges`, { headers, cache: 'no-store' })
    if (!response.ok) return new Map()
    const challenges = (await response.json()) as Array<{ id?: string; category?: string }>
    return new Map(
      challenges.filter((challenge) => challenge?.id).map((challenge) => [challenge.id as string, challenge.category ?? 'Unknown'])
    )
  } catch (error) {
    console.warn('Could not load challenges for solve category enrichment:', error)
    return new Map()
  }
}

/**
 * Get the signed-in user's profile with real data from the backend.
 * Returns null when the session or the solves request cannot be read; the page
 * must not invent a profile in that case.
 */
export async function getUserProfile(): Promise<UserProfile | null> {
  const base = apiBaseUrl()
  const headers = await sessionHeaders()

  try {
    const accountResponse = await fetch(`${base}/api/auth/me`, { headers, cache: 'no-store' })
    if (!accountResponse.ok) throw new Error(`Account request failed (${accountResponse.status})`)
    const account = (await accountResponse.json()) as AccountInfo
    if (!account.username) throw new Error('Account response has no username')

    const solvesResponse = await fetch(`${base}/api/solves/me`, { headers, cache: 'no-store' })
    if (!solvesResponse.ok) throw new Error(`Solves request failed (${solvesResponse.status})`)
    const allSolves = (await solvesResponse.json()) as SolveResponse[]

    const totalPoints = allSolves.reduce((sum, solve) => sum + (Number(solve.pointsEarned) || 0), 0)
    const recent = [...allSolves]
      .sort((a, b) => Date.parse(b.solvedAt) - Date.parse(a.solvedAt))
      .slice(0, MAX_RECENT_SOLVES)
    const categoryById = recent.length > 0 ? await loadCategories(base, headers) : new Map<string, string>()

    const recentSolves: RecentSolve[] = recent.map((solve) => ({
      id: solve.id,
      username: solve.username,
      challengeId: solve.challengeId,
      challengeTitle: solve.challengeTitle,
      pointsEarned: Number(solve.pointsEarned) || 0,
      solvedAt: solve.solvedAt,
      category: categoryById.get(solve.challengeId) ?? 'Unknown',
    }))

    const createdAt = account.createdAt ?? ''
    return {
      username: account.username,
      email: account.email ?? '',
      createdAt,
      memberSince: createdAt ? formatDate(createdAt) : 'Recently',
      rank: calculateRank(totalPoints),
      totalPoints,
      challengesSolved: allSolves.length,
      streak: calculateStreak(recentSolves),
      timeSpent: 'N/A',
      recentSolves,
    }
  } catch (error) {
    console.error('Error fetching user profile:', error)
    return null
  }
}

// Helper function to format date
function formatDate(dateString: string): string {
  try {
    const date = new Date(dateString)
    return date.toLocaleDateString('en-US', { year: 'numeric', month: 'long' })
  } catch {
    return 'Recently'
  }
}

// Helper function to format time ago
export function formatTimeAgo(dateString: string): string {
  try {
    const date = new Date(dateString)
    const now = new Date()
    const seconds = Math.floor((now.getTime() - date.getTime()) / 1000)

    if (seconds < 60) return `${seconds} seconds ago`
    const minutes = Math.floor(seconds / 60)
    if (minutes < 60) return `${minutes} minutes ago`
    const hours = Math.floor(minutes / 60)
    if (hours < 24) return `${hours} hours ago`
    const days = Math.floor(hours / 24)
    return `${days} days ago`
  } catch {
    return 'Recently'
  }
}

// Helper function to calculate rank
function calculateRank(points: number): string {
  if (points >= 5000) return 'Elite Hacker'
  if (points >= 2500) return 'Advanced Hacker'
  if (points >= 1000) return 'Skilled Hacker'
  if (points >= 500) return 'Novice Hacker'
  return 'Beginner'
}

// Count consecutive days with solves, ending today. Uses the recent solves we
// already fetched, so it can undercount long streaks.
function calculateStreak(solves: RecentSolve[]): number {
  if (solves.length === 0) return 0

  const days = new Set(solves.map((solve) => new Date(solve.solvedAt).toDateString()))
  const cursor = new Date()
  let streak = 0
  while (days.has(cursor.toDateString())) {
    streak++
    cursor.setDate(cursor.getDate() - 1)
  }
  return streak
}
