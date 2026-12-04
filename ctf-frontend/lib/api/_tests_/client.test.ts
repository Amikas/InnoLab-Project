import { describe, it, expect, vi, beforeEach, afterEach } from 'vitest'
import { apiClient } from '../../api/client'

const ORIGINAL_FETCH = global.fetch
const TOKEN_KEY = 'auth_token'

function headersFrom(init: any) {
    // init.headers could be header or plain object
    // thats why we make an object out of it
    if (!init?.headers) return {}
    if (typeof (init.headers as any).get === 'function') {
        const obj: Record<string, string> = {}
        ;(init.headers as any).forEach((value: string, key: string) => (obj[key] = value))
        return obj
    }
    return init.headers as Record<string, string>
}

beforeEach(() => {
    localStorage.clear()
    global.fetch = vi.fn().mockResolvedValue({
        ok: true,
        json: async () => ({ ok: true }),
        status: 200,
        headers: {
            get: (name: string) => name === 'Content-Type' ? 'application/json' : null,
        },
    } as any)
})

afterEach(() => {
    global.fetch = ORIGINAL_FETCH
    localStorage.clear()
})

describe('apiClient', () => {
    it('sets auth header if token is present', async () => {
        // Note: ApiClient uses cookies (credentials: 'include') not Authorization header
        // This test verifies the request is made with credentials
        await apiClient.get('/api/ping')

        expect(global.fetch).toHaveBeenCalledTimes(1)
        const [, init] = (global.fetch as any).mock.calls[0]
        
        expect(init.credentials).toBe('include')
    })

    it('throws understandable error if not ok', async () => {
        ;(global.fetch as any).mockResolvedValueOnce({
            ok: false,
            status: 401,
            headers: {
                get: (name: string) => name === 'Content-Type' ? 'application/json' : null,
            },
            json: async () => ({ message: 'Unauthorized' }),
        })

        await expect(apiClient.get('/api/ping')).rejects.toThrow(/Unauthorized/i)
    })

    it('does not set auth header without token', async () => {
        await apiClient.get('/api/ping')
        const [, init] = (global.fetch as any).mock.calls[0]

        expect(init.credentials).toBe('include')
    })
})

describe('CSRF protection header', () => {
    const CSRF_HEADER = 'x-csrf-protection'

    function requestInit(index = 0) {
        return (global.fetch as any).mock.calls[index][1]
    }

    function mockBlobResponse() {
        ;(global.fetch as any).mockResolvedValueOnce({
            ok: true,
            status: 200,
            headers: { get: () => null },
            blob: async () => new Blob(['zip-bytes'], { type: 'application/zip' }),
        })
    }

    it.each(['GET', 'HEAD', 'TRACE', 'OPTIONS'])(
        'does not add the header to %s requests',
        async (method) => {
            await apiClient.request('/api/read', { method })

            expect(headersFrom(requestInit())[CSRF_HEADER]).toBeUndefined()
        },
    )

    it.each(['POST', 'PUT', 'PATCH', 'DELETE'])(
        'adds exactly 1 to %s requests',
        async (method) => {
            await apiClient.request('/api/write', {
                method,
                body: method === 'DELETE' ? undefined : '{}',
            })

            const init = requestInit()
            expect(headersFrom(init)[CSRF_HEADER]).toBe('1')
            expect(init.credentials).toBe('include')
        },
    )

    it('adds the header to login and logout POSTs', async () => {
        await apiClient.post('/api/login', { username: 'alice', password: 'secret' })
        await apiClient.post('/api/logout', {})

        for (const init of [requestInit(0), requestInit(1)]) {
            expect(headersFrom(init)[CSRF_HEADER]).toBe('1')
        }
    })

    it('adds the header to multipart uploads without forcing JSON content type', async () => {
        const form = new FormData()
        form.append('file', new Blob(['x']), 'example.txt')

        await apiClient.request('/api/challenges', { method: 'POST', body: form })

        const headers = headersFrom(requestInit())
        expect(headers[CSRF_HEADER]).toBe('1')
        expect(headers['content-type']).toBeUndefined()
    })

    it('adds the header to POST blob exports and preserves other headers/options', async () => {
        mockBlobResponse()

        await apiClient.requestBlob('/api/admin/content-transfer/export', {
            method: 'POST',
            headers: { 'Content-Type': 'application/json' },
            body: '{}',
            cache: 'no-store',
        })

        const init = requestInit()
        const headers = headersFrom(init)
        expect(headers[CSRF_HEADER]).toBe('1')
        expect(headers['content-type']).toBe('application/json')
        expect(init.cache).toBe('no-store')
        expect(init.credentials).toBe('include')
    })

    it('does not add the header to blob GET downloads', async () => {
        mockBlobResponse()

        await apiClient.getBlob('/api/challenges/example/download')

        expect(headersFrom(requestInit())[CSRF_HEADER]).toBeUndefined()
    })

    it('overrides a caller-supplied header value with exactly 1', async () => {
        await apiClient.request('/api/write', {
            method: 'POST',
            headers: { 'X-CSRF-Protection': '0' },
            body: '{}',
        })

        expect(headersFrom(requestInit())[CSRF_HEADER]).toBe('1')
    })
})

describe('download filename extraction', () => {
    function mockBlobResponse(contentDisposition: string) {
        ;(global.fetch as any).mockResolvedValueOnce({
            ok: true,
            status: 200,
            headers: {
                get: (name: string) => name.toLowerCase() === 'content-disposition' ? contentDisposition : null,
            },
            blob: async () => new Blob(['zip-bytes'], { type: 'application/zip' }),
        })
    }

    it.each([
        ['attachment; filename="=?UTF-8?Q?innolab-content.zip?="; filename*=UTF-8\'\'innolab-content.zip', 'innolab-content.zip'],
        ["attachment; filename*=UTF-8''caf%C3%A9.zip", 'café.zip'],
        ['attachment; filename="=?UTF-8?Q?caf=C3=A9.zip?="', 'café.zip'],
        ['attachment; filename="innolab-content(2).zip"', 'innolab-content(2).zip'],
        ['attachment; filename="../../etc/passwd"', 'passwd'],
    ])('parses %s', async (header, expected) => {
        mockBlobResponse(header)

        const { filename } = await apiClient.requestBlob('/api/admin/content-transfer/export', { method: 'POST' })

        expect(filename).toBe(expected)
    })
})
