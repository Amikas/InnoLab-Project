// ctf-terminal/server.js
// Terminal gateway: WebSocket → SSH bridge into per-user challenge containers.
//
// Logging: pino with built-in redaction of identifier fields, so contributors
// cannot accidentally leak containerName/sshPort/instanceId/password through
// the log stream. Set LOG_LEVEL=debug in dev for verbose output.
//
// Security: CTF_SSH_PASSWORD is required from the environment. The gateway
// refuses to start without it (fail-fast) rather than booting insecure.
require("dotenv").config({ path: require("path").join(__dirname, "..", ".env") });
const WebSocket = require("ws");
const http = require("http");
const { Client } = require('ssh2');
const net = require('net');
const { createHmac } = require('node:crypto');
const pino = require('pino');
const authorizeTerminal = require('./authorize-terminal');

// SECURITY: fail-fast on missing SSH password rather than booting insecure.
const CTF_SSH_PASSWORD = process.env.CTF_SSH_PASSWORD;
if (!CTF_SSH_PASSWORD) {
    process.stderr.write(
        "FATAL: CTF_SSH_PASSWORD environment variable is required. " +
        "Set it in .env (see .env.example) or your docker-compose environment block.\n"
    );
    process.exit(1);
}

const LOG_LEVEL = (process.env.LOG_LEVEL || 'info').toLowerCase();
const logger = pino({
    level: LOG_LEVEL,
    redact: {
        // Scrub credentials and identifiers that correlate to a user's
        // session so contributors can't accidentally leak them through
        // any logger call. Defensive — default-deny.
        paths: [
            'password', 'ctfpassword', 'CTF_SSH_PASSWORD',
            '*.password', '*.ctfpassword',
            // host stays redacted because in Docker DNS mode it carries the
            // container name (a session-correlating identifier). port is safe
            // to expose (22 in Docker mode, the mapped port in native dev),
            // so the readiness/connect probes keep some debuggability.
            'host', '*.host',
            'containerName', 'sshPort', 'instanceId', 'sshHost', 'sshPortNum',
            '*.containerName', '*.sshPort', '*.instanceId', '*.sshHost', '*.sshPortNum',
            'config.password', 'config.username',
        ],
        censor: '[REDACTED]',
    },
    base: { service: 'ctf-terminal' },
    timestamp: pino.stdTimeFunctions.isoTime,
});

const BACKEND_URL = new URL(process.env.TERMINAL_BACKEND_URL || 'http://127.0.0.1:8080');

const server = http.createServer((req, res) => {
    if (req.method === 'GET' && req.url === '/health') {
        res.writeHead(200, { 'Content-Type': 'application/json' });
        res.end('{"status":"ok"}');
        return;
    }
    res.writeHead(404).end();
});
const wss = new WebSocket.Server({ server, maxPayload: 64 * 1024 });

// Helper to check if SSH port is actually responding
async function checkSSHPort(host, port, timeout = 10000) {
    return new Promise((resolve) => {
        const socket = net.createConnection({
            host, port, timeout,
            lookup: (hostname, options, callback) => {
                require('dns').lookup(hostname, options, callback);
            }
        });

        socket.setTimeout(timeout);

        socket.on('connect', () => {
            socket.destroy();
            logger.info({ host, port }, 'SSH port reachable');
            resolve(true);
        });

        socket.on('timeout', () => {
            socket.destroy();
            logger.warn({ host, port }, 'SSH port timeout');
            resolve(false);
        });

        socket.on('error', (err) => {
            logger.warn({ host, port, code: err.code }, 'SSH port error');
            resolve(false);
        });
    });
}

// Helper to wait for SSH to be ready with exponential backoff
async function waitForSSH(host, port, signal, maxAttempts = 12, baseDelay = 2000) {
    for (let attempt = 1; attempt <= maxAttempts; attempt++) {
        if (signal.aborted) return false;
        logger.info({ host, port, attempt, maxAttempts }, 'SSH readiness probe');

        const isReady = await checkSSHPort(host, port);
        if (isReady) {
            logger.info({ host, port }, 'SSH is ready');
            return true;
        }

        if (attempt < maxAttempts) {
            const delay = Math.min(baseDelay * Math.pow(1.5, attempt - 1), 10000);
            logger.debug({ delay }, 'Waiting before next attempt');
            await new Promise(resolve => setTimeout(resolve, delay));
        }
    }

    logger.error({ host, port, attempts: maxAttempts }, 'SSH failed to become ready');
    return false;
}

// Helper to connect SSH with retry
async function connectSSHWithRetry(config, maxRetries = 3) {
    for (let attempt = 1; attempt <= maxRetries; attempt++) {
        try {
            const conn = new Client();

            await new Promise((resolve, reject) => {
                const timeout = setTimeout(() => {
                    conn.removeAllListeners();
                    conn.end();
                    reject(new Error('SSH handshake timeout'));
                }, 10000);

                conn.once('ready', () => {
                    clearTimeout(timeout);
                    resolve();
                });

                conn.once('error', (err) => {
                    clearTimeout(timeout);
                    logger.error({
                        instanceId: config.instanceId,
                        message: err.message,
                        code: err.code,
                        level: err.level,
                    }, 'SSH connect error');
                    reject(err);
                });

                logger.info({
                    instanceId: config.instanceId,
                    host: config.host,
                    port: config.port,
                    username: config.username,
                    attempt,
                    maxRetries,
                }, 'SSH connect attempt');
                conn.connect(config);
            });

            return conn;

        } catch (err) {
            logger.error({
                instanceId: config.instanceId,
                attempt, maxRetries,
                message: err.message,
            }, 'SSH attempt failed');

            if (attempt === maxRetries) {
                throw err;
            }

            await new Promise(resolve => setTimeout(resolve, 2000));
        }
    }
}

// WebSocket connection handler
wss.on("connection", async (ws, req) => {
    if (wss.clients.size > 128) {
        ws.close(1013, 'Terminal gateway busy');
        return;
    }
    const abort = new AbortController();
    let conn;
    let shell = null;
    let expiryTimer;
    ws.on('error', () => ws.terminate());
    ws.on('close', () => {
        abort.abort();
        clearTimeout(expiryTimer);
        if (shell) shell.end();
        if (conn) conn.end();
    });

    let target;
    try {
        target = await authorizeTerminal(req, BACKEND_URL, abort.signal);
        if (abort.signal.aborted) return;
        if (!target) {
            ws.close(1008, 'Terminal access denied');
            return;
        }
        expiryTimer = setTimeout(() => ws.close(1008, 'Challenge instance expired'), target.expiresAt - Date.now());

        ws.send("\r\n\x1b[1;36m Waiting for SSH service to start...\x1b[0m\r\n");
        const { sshHost, sshPortNum, instanceId } = target;
        if (!await waitForSSH(sshHost, sshPortNum, abort.signal) || target.expiresAt <= Date.now()) {
            if (!abort.signal.aborted) ws.close(1011, 'SSH service unavailable');
            return;
        }
        if (abort.signal.aborted) return;
        conn = await connectSSHWithRetry({
            host: sshHost,
            port: sshPortNum,
            username: 'ctfuser',
            password: createHmac('sha256', CTF_SSH_PASSWORD)
                .update(`ctf-terminal:${target.containerName}`)
                .digest('hex'),
            readyTimeout: 10000,
            tryKeyboard: true,
            instanceId
        });
    } catch {
        logger.warn({ instanceId: target?.instanceId }, 'Terminal connection failed');
        if (ws.readyState === WebSocket.OPEN) {
            ws.close(1011, 'Terminal connection failed');
        }
        return;
    }

    if (abort.signal.aborted) {
        conn.end();
        return;
    }
    const { instanceId, containerName } = target;
    logger.info({ instanceId, containerName }, 'SSH connected');
    logger.info({ instanceId }, 'Requesting shell');

    let pendingResize = null;

    conn.shell({ term: 'xterm-256color' }, (err, stream) => {
        if (abort.signal.aborted) {
            conn.end();
            return;
        }
        if (err) {
            logger.error({ instanceId, message: err.message }, 'Failed to create shell');
            ws.send(`\r\n\x1b[1;31m Error creating shell: ${err.message}\x1b[0m\r\n`);
            conn.end();
            ws.close();
            return;
        }

        logger.info({ instanceId }, 'Shell created');
        shell = stream;
        if (pendingResize) {
            stream.setWindow(pendingResize.rows, pendingResize.cols, 0, 0);
        }

        stream.on('data', (data) => {
            if (ws.readyState === WebSocket.OPEN) {
                ws.send(data);
            }
        });

        stream.on('error', (err) => {
            logger.warn({ instanceId, message: err.message }, 'SSH channel error');
            if (ws.readyState === WebSocket.OPEN) {
                ws.close(1011, 'SSH channel error');
            }
            conn.end();
        });

        stream.on('close', () => {
            logger.info({ instanceId }, 'Shell closed');
            ws.close();
            conn.end();
        });

        if (ws.readyState === WebSocket.OPEN) {
            ws.send(`\r\n\x1b[1;32m\x1b[0m\r\n`);
            ws.send(`\x1b[1;32m    Connected to ${containerName.padEnd(18)} \x1b[0m\r\n`);
            ws.send(`\x1b[1;32m\x1b[0m\r\n`);
            ws.send(`\r\n\x1b[1;33m You are now logged in as ctfuser\x1b[0m\r\n`);
            ws.send(`\x1b[1;33m Start exploring and find the flag!\x1b[0m\r\n\r\n`);
        }
    });

    conn.on('error', (err) => {
        logger.error({ instanceId, message: err.message }, 'SSH error');
        if (ws.readyState === WebSocket.OPEN) {
            ws.send(`\r\n\x1b[1;31m SSH Connection failed: ${err.message}\x1b[0m\r\n`);
            ws.close();
        }
    });

    ws.on('message', (data) => {
        const text = data.toString();
        if (text.startsWith('{')) {
            try {
                const message = JSON.parse(text);
                if (message && message.ctf === 'resize') {
                    const cols = Number(message.cols);
                    const rows = Number(message.rows);
                    if (Number.isInteger(cols) && Number.isInteger(rows) &&
                        cols > 0 && cols <= 1000 && rows > 0 && rows <= 1000) {
                        if (shell && shell.setWindow) {
                            shell.setWindow(rows, cols, 0, 0);
                        } else {
                            pendingResize = { cols, rows };
                        }
                        return;
                    }
                }
            } catch {
                // Not a control message: fall through and treat as input.
            }
        }
        if (shell && shell.writable) {
            shell.write(data);
        } else {
            logger.debug({ instanceId }, 'Shell not ready, dropping input');
        }
    });
});

const PORT = process.env.PORT || 3001;
const HOST = process.env.TERMINAL_BIND_ADDRESS || '127.0.0.1';
server.listen(PORT, HOST, () => {
    logger.info({ port: PORT }, 'CTF Terminal Gateway listening');
});
