# Lesson ↔ Challenge Links — Design

Date: 2026-12-01 · Status: approved (2026-12-01) · Size: small change (short design)

## Intent and why

The platform teaches (Course → Module → Lesson) and lets students practice (Challenges), but the
two worlds don't connect. We want the loop in both directions:

1. **Learn → apply:** a lesson shows the challenges that practice its concepts.
2. **Stuck → study:** a challenge shows the lesson to review when the student is stuck.

Half of this already exists: `lesson_challenges` (lesson_id, challenge_id, plain strings, N:N via
`LessonEntity.challengeIds`), `LessonDto.challengeIds`, lesson create/update accepting
`challengeIds`, `PUT /api/admin/lessons/{id}/challenges`, and a "Practice Challenges" block on the
lesson page that renders raw `Challenge #id` links. What's missing is the reverse direction, real
titles on the lesson page, a sidebar on the challenge page, and any admin UI to maintain the links
(the docs reference a "Challenge IDs field" that does not exist in the UI).

## Goals

- Challenge detail page shows a **"Stuck? Review this lesson" sidebar** beside the challenge card
  (right column on desktop, stacked below on mobile), linking to the relevant lesson(s) with a
  course → module → lesson breadcrumb. Only rendered when linked lessons exist.
- Lesson page "Practice Challenges" block shows real cards: challenge title, category, difficulty,
  points — resolved from the existing challenge list. Unknown/deleted IDs are silently skipped.
- Admin lesson editor gets a **challenge multi-select picker** (checkbox list with titles), saved
  through the existing lesson create/update `challengeIds` payload.
- EN + DE i18n strings for all new UI text.
- **Curated starter links:** link a few straightforward lesson↔challenge pairs — only where a
  lesson clearly teaches what a challenge practices. Not exhaustive: most lessons have no matching
  challenge and most challenges have no matching lesson, and forced links are noise. The inventory
  (lessons + challenges) is read from the deployed environment; proposed pairs are listed for
  confirmation before linking, via the admin picker or the existing
  `PUT /api/admin/lessons/{id}/challenges`.

## Non-goals

- No schema changes, no migrations, no new tables.
- No per-link metadata (labels, ordering, "practice vs assessment").
- No hint-level lesson pointers ("revealing hint 2 shows lesson X").
- No auto-linking by category/difficulty.
- No solved-state badges on the lesson page challenge cards.
- No challenge-side editing of links (authoring happens on the lesson side only).

## Anti-goals

- Don't add a second link table or duplicate the mapping anywhere.
- Don't fetch every course's detail to resolve the reverse direction (no N+1 client-side joins).
- Don't break content transfer: links must keep importing/exporting as they do today.

## Constraints

- `lesson_challenges` stores plain-string challenge IDs with no FK — deliberately, like
  `Solve.challengeId`, so history survives challenge deletion. Dangling IDs are expected; we render
  past them, we don't clean them up.
- Backend: Java 21, Spring Boot, JPA/Hibernate (`ddl-auto=update`). Frontend: Next.js App Router
  with `[locale]`, `@/*` → package root. Tests: `./mvnw test` (ctf-backend), `npx vitest run`
  (ctf-frontend). Working tree is dirty on branch `test`; only the files of this feature plus this
  doc get committed.

## Approaches considered

- **A. Reuse the existing link table (chosen).** No schema change; add a reverse lookup endpoint,
  upgrade the lesson-page block, add the challenge-page sidebar, add the admin picker. Smallest
  change that delivers both flows; reuses `LessonDto.challengeIds` and the existing save path.
- **B. New link entity with metadata.** Per-link label/order/role. Rejected: entity + migration +
  DTO churn for flexibility nobody asked for.
- **C. Auto-link by category.** No authoring. Rejected: noisy, wrong, not a real per-challenge
  connection.

## How (decided parts)

- **Reverse lookup:** new `GET /api/challenges/{id}/lessons` returning published lessons that list
  this challenge ID: `{ lessonId, lessonTitle, moduleId, moduleTitle, courseId, courseSlug,
  courseTitle }`. One JPQL join over the `LessonEntity.challengeIds` element collection, scoped to
  published courses. Small DTO + one controller method on the challenge side.
- **Challenge sidebar:** in `components/challenge-detail.tsx`, wrap the card in a
  `lg:grid-cols-[1fr,320px]` layout; the sidebar panel ("Stuck? Review this lesson") lists lesson
  links (`/courses/{slug}/lesson/{id}`) and renders nothing when the lookup returns empty.
- **Lesson page cards:** `app/[locale]/courses/[slug]/lesson/[id]/page.tsx` resolves titles by
  joining `lesson.challengeIds` against the already-available challenge list client-side
  (`GET /api/challenges`); skips IDs with no match.
- **Admin picker:** checkbox multi-select of challenges (title + id) inside the lesson modal of
  `app/[locale]/admin/courses/page.tsx`, state kept in `editingItem.challengeIds`, saved via the
  existing `createLesson`/`updateLesson` payloads. No new save endpoint.
- **i18n:** new keys in `lib/i18n/locales/en.json` and `de.json`.

## Left to the builder

- Exact JPQL/entity-graph shape for the reverse lookup and where its controller lives
  (extend `ChallengeController` vs new small controller).
- Visual details of the sidebar panel and picker within the existing dark theme components.
- Test placement following existing patterns (`DockerServiceTest`-style unit tests in backend;
  vitest component tests in frontend).

## Verification

- `./mvnw test` in `ctf-backend/` (add a focused test for the reverse lookup).
- `npx vitest run` in `ctf-frontend/` (picker save payload + lesson card skip-unknown behavior).
- Manual: link a lesson to a challenge in admin, see the card on the lesson page and the sidebar on
  the challenge page; unlink and see both disappear; export/import a course package and confirm
  links survive.
