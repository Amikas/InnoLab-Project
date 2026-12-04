import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { cookies } from 'next/headers'
import { getUserProfile } from '../profile'

vi.mock('next/headers', () => ({ cookies: vi.fn() }))

const session = 'auth_token=profile-session'
const account = { username: 'alice', email: 'alice@example.test', createdAt: '2026-01-01T10:00:00' }
const fetchMock = vi.fn<typeof fetch>()

beforeEach(() => {
  vi.mocked(cookies).mockResolvedValue({ toString: () => session } as Awaited<ReturnType<typeof cookies>>)
  fetchMock.mockReset()
  vi.stubGlobal('fetch', fetchMock)
})

afterEach(() => vi.unstubAllGlobals())

describe('profile data', () => {
  it('uses the request session for personal solves and shows the latest four', async () => {
    const solves = [2, 5, 1, 4, 3].map(id => ({
      id,
      username: 'alice',
      challengeId: `challenge-${id}`,
      challengeTitle: `Challenge ${id}`,
      pointsEarned: id * 10,
      solvedAt: `2026-01-0${id}T12:00:00`,
    }))
    fetchMock
      .mockResolvedValueOnce(Response.json(account))
      .mockResolvedValueOnce(Response.json(solves))
      .mockResolvedValueOnce(Response.json([{ id: 'challenge-5', category: 'forensics' }]))

    const profile = await getUserProfile()

    expect(profile).toMatchObject({ ...account, totalPoints: 150, challengesSolved: 5 })
    expect(profile?.recentSolves.map(solve => solve.id)).toEqual([5, 4, 3, 2])
    expect(profile?.recentSolves[0].category).toBe('forensics')
    expect(fetchMock.mock.calls.map(([url]) => url)).toEqual([
      expect.stringMatching(/\/api\/auth\/me$/),
      expect.stringMatching(/\/api\/solves\/me$/),
      expect.stringMatching(/\/api\/challenges$/),
    ])
    for (const [, request] of fetchMock.mock.calls) {
      expect(new Headers(request?.headers).get('Cookie')).toBe(session)
      expect(request?.cache).toBe('no-store')
    }
  })

  it('keeps real zero stats when the user has no solves', async () => {
    fetchMock.mockResolvedValueOnce(Response.json(account)).mockResolvedValueOnce(Response.json([]))

    expect(await getUserProfile()).toMatchObject({ totalPoints: 0, challengesSolved: 0, recentSolves: [] })
    expect(fetchMock).toHaveBeenCalledTimes(2)
  })

  it('does not invent a profile when the solves request fails', async () => {
    fetchMock
      .mockResolvedValueOnce(Response.json(account))
      .mockResolvedValueOnce(Response.json({ error: 'Unavailable' }, { status: 503 }))
    const log = vi.spyOn(console, 'error').mockImplementation(() => {})
    try {
      expect(await getUserProfile()).toBeNull()
    } finally {
      log.mockRestore()
    }
  })
})
