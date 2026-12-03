async function authorizeTerminal(request, backendUrl, useDockerDns, signal, fetchInstance = fetch) {
    const cookie = request.headers.cookie;
    const origin = request.headers.origin;
    const instanceId = new URL(request.url, 'http://localhost').searchParams.get('instanceId');
    if (!cookie || !origin || !/^[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}$/.test(instanceId ?? '')) {
        return null;
    }

    // The backend checks the session, instance ownership, and configured CORS origins.
    const response = await fetchInstance(new URL(`/api/environment/instance/${instanceId}`, backendUrl), {
        headers: { Cookie: cookie, Origin: origin },
        redirect: 'error',
        signal: AbortSignal.any([signal, AbortSignal.timeout(5000)]),
    });
    if (!response.ok || response.headers.get('access-control-allow-origin') !== origin) {
        return null;
    }

    const instance = await response.json();
    const expiresAt = Date.parse(instance.expiresAt);
    if (instance.instanceId !== instanceId || instance.status !== 'RUNNING' ||
        !(expiresAt > Date.now()) || instance.containerName !== `ctf-${instanceId}` ||
        !Number.isInteger(instance.sshPort) || instance.sshPort < 30000 || instance.sshPort > 31999) {
        return null;
    }

    return {
        instanceId,
        containerName: instance.containerName,
        sshHost: useDockerDns ? instance.containerName : '127.0.0.1',
        sshPortNum: useDockerDns ? 22 : instance.sshPort,
        expiresAt,
    };
}

module.exports = authorizeTerminal;
