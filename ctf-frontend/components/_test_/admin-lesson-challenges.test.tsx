import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react'
import AdminCoursesPage from '@/app/[locale]/admin/courses/page'
import { createLesson, getAllCoursesAdmin, getAllLessonsAdmin, getAllModulesAdmin } from '@/lib/api/admin'
import { getAllChallenges } from '@/lib/api/challenges'

const { authState, router } = vi.hoisted(() => ({
  authState: {
    auth: { isAuthenticated: true, isAdmin: true, user: 'admin' },
    isLoading: false,
  },
  router: { push: vi.fn() },
}))

vi.mock('next/navigation', () => ({
  useRouter: () => router,
  usePathname: () => '/en/admin/courses',
}))
vi.mock('@/lib/hooks/use-auth', () => ({ useAuth: () => authState }))
vi.mock('react-i18next', () => ({ useTranslation: () => ({ t: (key: string) => key }) }))
vi.mock('@/lib/api/admin', () => ({
  getAllCoursesAdmin: vi.fn(),
  createCourse: vi.fn(),
  updateCourse: vi.fn(),
  deleteCourse: vi.fn(),
  publishCourse: vi.fn(),
  getAllModulesAdmin: vi.fn(),
  createModule: vi.fn(),
  updateModule: vi.fn(),
  deleteModule: vi.fn(),
  getAllLessonsAdmin: vi.fn(),
  createLesson: vi.fn(),
  updateLesson: vi.fn(),
  deleteLesson: vi.fn(),
}))
vi.mock('@/lib/api/challenges', () => ({ getAllChallenges: vi.fn() }))
vi.mock('@/lib/actions/admin', () => ({ revalidateCourses: vi.fn() }))
vi.mock('@/components/tiptap-editor', () => ({
  default: ({
    content,
    onChange,
    placeholder,
  }: {
    content: string
    onChange: (html: string) => void
    placeholder?: string
  }) => (
    <textarea
      aria-label={placeholder || 'Content editor'}
      value={content}
      onChange={(e) => onChange(e.target.value)}
    />
  ),
}))

beforeEach(() => {
  vi.clearAllMocks()
  vi.mocked(getAllCoursesAdmin).mockResolvedValue([
    {
      id: 1,
      title: 'Web Security',
      description: 'Course',
      slug: 'web-security',
      difficulty: 'Beginner',
      estimatedMinutes: 60,
      orderIndex: 0,
      isPublished: true,
    },
  ])
  vi.mocked(getAllModulesAdmin).mockResolvedValue([
    {
      id: 10,
      courseId: 1,
      title: 'Injection',
      content: null,
      orderIndex: 0,
    },
  ])
  vi.mocked(getAllLessonsAdmin).mockResolvedValue([])
  vi.mocked(getAllChallenges).mockResolvedValue([
    {
      id: 'crypto-1',
      title: 'First challenge',
      description: 'A test challenge',
      category: 'cryptography',
      difficulty: 'easy',
      points: 100,
      solved: false,
    },
  ])
  vi.mocked(createLesson).mockResolvedValue({} as never)
})

afterEach(() => {
  cleanup()
  vi.restoreAllMocks()
})

describe('admin lesson challenge picker', () => {
  it('sends the selected challenge ids in the create payload', async () => {
    render(<AdminCoursesPage />)

    fireEvent.click(await screen.findByRole('button', { name: /Lessons/ }))
    fireEvent.click(screen.getByRole('button', { name: 'Add Lesson' }))

    const moduleSelect = screen.getByRole('combobox')
    fireEvent.change(moduleSelect, { target: { value: '10' } })
    fireEvent.click(screen.getByRole('checkbox', { name: /First challenge/ }))
    fireEvent.click(screen.getByRole('button', { name: 'Save' }))

    await waitFor(() =>
      expect(createLesson).toHaveBeenCalledWith(
        expect.objectContaining({
          moduleId: 10,
          challengeIds: ['crypto-1'],
        })
      )
    )
  })
})
