import { afterEach, describe, expect, it } from 'vitest'
import { NextRequest } from 'next/server'
import { config, middleware } from './middleware'

function request(path: string, cookie?: string, acceptLanguage?: string) {
  const headers = new Headers()
  if (cookie) headers.set('cookie', cookie)
  if (acceptLanguage) headers.set('accept-language', acceptLanguage)
  return new NextRequest(`http://localhost${path}`, { headers })
}

function location(response: Response) {
  return response.headers.get('location')
}

afterEach(() => {
  delete process.env.AUTH_COOKIE_NAME
})

describe('auth cookie selection', () => {
  it('uses auth_token by default and rejects the test cookie', () => {
    expect(middleware(request('/en/courses', 'auth_token=session')).status).toBe(200)
    expect(location(middleware(request('/en/courses', 'auth_token_test=session')))).toBe(
      'http://localhost/en/login',
    )
  })

  it('reads AUTH_COOKIE_NAME per request and rejects the default cookie', () => {
    process.env.AUTH_COOKIE_NAME = 'auth_token_test'

    expect(middleware(request('/en/courses', 'auth_token_test=session')).status).toBe(200)
    expect(location(middleware(request('/en/courses', 'auth_token=session')))).toBe(
      'http://localhost/en/login',
    )

    process.env.AUTH_COOKIE_NAME = 'another_cookie'
    expect(middleware(request('/en/courses', 'auth_token_test=session')).status).toBe(307)
    expect(middleware(request('/en/courses', 'another_cookie=session')).status).toBe(200)
  })

  it('sends logged-out visitors of onboarding and profile to login', () => {
    expect(location(middleware(request('/en/onboarding')))).toBe('http://localhost/en/login')
    expect(location(middleware(request('/de/profile')))).toBe('http://localhost/de/login')
    expect(middleware(request('/en/onboarding', 'auth_token=session')).status).toBe(200)
    expect(middleware(request('/en/profile', 'auth_token=session')).status).toBe(200)
  })

  it('runs on the Node.js runtime so environment variables are read at request time', () => {
    expect(config.runtime).toBe('nodejs')
  })
})

describe('locale handling', () => {
  it('redirects unprefixed paths to the preferred locale and remembers it', () => {
    const response = middleware(request('/courses', undefined, 'de-AT,de;q=0.9,en;q=0.8'))

    expect(response.status).toBe(308)
    expect(location(response)).toBe('http://localhost/de/courses')
    expect(response.cookies.get('NEXT_LOCALE')?.value).toBe('de')
  })

  it('preserves prefixed locale paths and sets the locale cookie', () => {
    const response = middleware(request('/en/about'))

    expect(response.status).toBe(200)
    expect(response.cookies.get('NEXT_LOCALE')?.value).toBe('en')
  })
})
