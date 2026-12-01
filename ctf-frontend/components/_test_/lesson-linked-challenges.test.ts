import { describe, expect, it } from 'vitest'
import { resolveLinkedChallenges } from '@/lib/lesson-utils'
import type { Challenge } from '@/lib/types'

function challenge(id: string): Challenge {
  return {
    id,
    title: `Challenge ${id}`,
    description: 'Description',
    category: 'cryptography',
    difficulty: 'easy',
    points: 100,
    solved: false,
  }
}

describe('resolveLinkedChallenges', () => {
  it('skips ids that no longer resolve and keeps the configured order', () => {
    const resolved = resolveLinkedChallenges(
      ['web-1', 'deleted-1', 'crypto-1'],
      [challenge('crypto-1'), challenge('web-1')]
    )

    expect(resolved.map((item) => item.id)).toEqual(['web-1', 'crypto-1'])
  })

  it('returns nothing when no ids are linked', () => {
    expect(resolveLinkedChallenges([], [challenge('crypto-1')])).toEqual([])
    expect(resolveLinkedChallenges(undefined, [challenge('crypto-1')])).toEqual([])
  })
})
