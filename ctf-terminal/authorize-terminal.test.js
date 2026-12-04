const assert = require('node:assert/strict');
const test = require('node:test');
const authorizeTerminal = require('./authorize-terminal');

const instanceId = 'c0d26fd9-ebba-4d35-ac8a-e3863c02337c';
const origin = 'http://localhost:3000';
const request = {
    url: `/?instanceId=${instanceId}&sshPort=30001&containerName=ignored`,
    headers: { cookie: 'auth_token=test-session', origin },
};
const backend = 'http://127.0.0.1:8080';
const signal = new AbortController().signal;
const instance = {
    instanceId,
    containerName: `ctf-${instanceId}`,
    host: '172.20.0.2',
    expiresAt: '2099-01-01T00:00:00Z',
};

function instanceResponse(body = instance, allowedOrigin = origin) {
    return Response.json(body, { headers: { 'Access-Control-Allow-Origin': allowedOrigin } });
}

test('requires a browser origin and session before contacting the backend', async () => {
    for (const headers of [{ cookie: request.headers.cookie }, { origin }]) {
        assert.equal(await authorizeTerminal({ ...request, headers }, backend, signal, () => {
            assert.fail('backend should not be contacted');
        }), null);
    }
});

test('resolves both kinds of SSH target from the authorized instance', async () => {
    const fetchInstance = async (url, options) => {
        assert.equal(url.href, `${backend}/api/environment/instance/${instanceId}/terminal`);
        assert.deepEqual(options.headers, { Cookie: request.headers.cookie, Origin: origin });
        assert.equal(options.redirect, 'error');
        return instanceResponse();
    };
    const native = await authorizeTerminal(request, backend, signal, fetchInstance);
    assert.equal(native.sshHost, instance.host);
    assert.equal(native.sshPortNum, 22);
    const compose = await authorizeTerminal(request, backend, signal, async () =>
        instanceResponse({ ...instance, host: instance.containerName }));
    assert.equal(compose.sshHost, instance.containerName);
    assert.equal(compose.sshPortNum, 22);
});

test('accepts project-prefixed container names', async () => {
    const prefixedName = `ctf-test-${instanceId}`;
    const target = await authorizeTerminal(request, backend, signal, async () =>
        instanceResponse({ ...instance, containerName: prefixedName, host: prefixedName }));
    assert.equal(target.containerName, prefixedName);
});

test('rejects unauthorized, expired, inactive and mismatched instances', async () => {
    const denied = [
        new Response(null, { status: 404 }),
        instanceResponse(instance, 'http://localhost:3002'),
        instanceResponse({ ...instance, expiresAt: '2020-01-01T00:00:00Z' }),
        instanceResponse({ ...instance, containerName: 'ctf-legacy' }),
        instanceResponse({ ...instance, containerName: `${instanceId}-suffix` }),
        instanceResponse({ ...instance, host: 'not-the-instance' }),
    ];
    for (const response of denied) {
        assert.equal(await authorizeTerminal(request, backend, signal, async () => response), null);
    }
});
