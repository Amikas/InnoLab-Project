import type { ComponentProps } from 'react'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { cleanup, render, screen, waitFor } from '@testing-library/react'
import KaliTerminal from '../KaliTerminal'

const { connectedUrls } = vi.hoisted(() => ({ connectedUrls: [] as string[] }))

vi.mock('xterm', () => ({
  Terminal: class {
    loadAddon = vi.fn()
    open = vi.fn()
    writeln = vi.fn()
    write = vi.fn()
    focus = vi.fn()
    dispose = vi.fn()
    getSelection = vi.fn(() => '')
    onData = vi.fn(() => ({ dispose: vi.fn() }))
  },
}))

vi.mock('@xterm/addon-fit', () => ({
  FitAddon: class {
    fit = vi.fn()
  },
}))

vi.mock('@xterm/addon-web-links', () => ({
  WebLinksAddon: class {},
}))

vi.mock('sonner', () => ({
  toast: Object.assign(vi.fn(), { success: vi.fn(), error: vi.fn() }),
}))

class MockWebSocket {
  static readonly CONNECTING = 0
  static readonly OPEN = 1
  static readonly CLOSING = 2
  static readonly CLOSED = 3

  readyState = MockWebSocket.CONNECTING
  binaryType = 'blob'
  onopen = null
  onmessage = null
  onerror = null
  onclose = null
  send = vi.fn()
  close = vi.fn()

  constructor(url: string) {
    connectedUrls.push(url)
  }
}

beforeEach(() => {
  connectedUrls.length = 0
  vi.stubGlobal('WebSocket', MockWebSocket)
})

afterEach(() => {
  cleanup()
  vi.unstubAllEnvs()
  vi.unstubAllGlobals()
})

function renderTerminal(overrides: Partial<ComponentProps<typeof KaliTerminal>> = {}) {
  return render(
    <KaliTerminal
      instanceId="instance-12345678"
      containerName="ctf-test-instance"
      sshPort={31000}
      onClose={vi.fn()}
      {...overrides}
    />,
  )
}

describe('KaliTerminal connection target', () => {
  it('keeps the configured terminal path without adding a double slash', async () => {
    vi.stubEnv('NEXT_PUBLIC_TERMINAL_URL', 'ws://ctf.example/terminal/')

    renderTerminal()

    await waitFor(() => expect(connectedUrls).toHaveLength(1))
    const url = new URL(connectedUrls[0])
    expect(url.origin).toBe('ws://ctf.example')
    expect(url.pathname).toBe('/terminal/')
    expect(url.searchParams.get('instanceId')).toBe('instance-12345678')
    expect(url.searchParams.get('containerName')).toBe('ctf-test-instance')
    expect(url.searchParams.get('sshPort')).toBe('31000')
  })

  it('preserves the native localhost default', async () => {
    renderTerminal()

    await waitFor(() => expect(connectedUrls).toHaveLength(1))
    const url = new URL(connectedUrls[0])
    expect(url.origin).toBe('ws://localhost:3001')
    expect(url.pathname).toBe('/')
    expect(url.searchParams.get('containerName')).toBe('ctf-test-instance')
  })

  it('does not fabricate a container name or connect without it', () => {
    renderTerminal({ containerName: undefined })

    expect(screen.getByText('Missing instance data.')).toBeInTheDocument()
    expect(connectedUrls).toHaveLength(0)
  })

  it('requires a positive SSH port', () => {
    renderTerminal({ sshPort: 0 })

    expect(screen.getByText('Missing instance data.')).toBeInTheDocument()
    expect(connectedUrls).toHaveLength(0)
  })
})
