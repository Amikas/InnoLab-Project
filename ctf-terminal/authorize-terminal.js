const { isIPv4 } = require('node:net');

async function authorizeTerminal(request, backendUrl, signal, fetchInstance = fetch) {
    const cookie = request.headers.cookie;
    const origin = request.headers.origin;
    const instanceId = new URL(request.url, 'http://localhost').searchParams.get('instanceId');
    if (!cookie || !origin || !/^[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}$/.test(instanceId ?? '')) {
        return null;
    }

    // The backend checks the session, instance ownership, and configured CORS origins.
    const response = await fetchInstance(new URL(`/api/environment/instance/${instanceId}/terminal`, backendUrl), {
        headers: { Cookie: cookie, Origin: origin },
        redirect: 'error',
        signal: AbortSignal.any([signal, AbortSignal.timeout(5000)]),
    });
    if (!response.ok || response.headers.get('access-control-allow-origin') !== origin) {
        return null;
    }

    const instance = await response.json();
    const expiresAt = Date.parse(instance.expiresAt);
    const containerName = instance.containerName;
    // The backend already authenticated ownership and derived the name from its
    // configured resource prefix (ctf-, ctf-test-, …). Only require that the
    // name is a safe single Docker segment ending in this instance id, instead
    // of re-deriving a fixed "ctf-" prefix that breaks prefixed deployments.
    const safeContainerName = typeof containerName === 'string' &&
        /^[a-z0-9][a-z0-9_.-]{0,62}$/.test(containerName) &&
        containerName.endsWith(`-${instanceId}`);
    if (instance.instanceId !== instanceId ||
        !(expiresAt > Date.now()) ||
        !safeContainerName ||
        !(instance.host === containerName || isIPv4(instance.host))) {
        return null;
    }

    return {
        instanceId,
        containerName: instance.containerName,
        sshHost: instance.host,
        sshPortNum: 22,
        expiresAt,
    };
}

module.exports = authorizeTerminal;
