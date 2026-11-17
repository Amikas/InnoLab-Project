FROM node:20-alpine

# The gateway bridges WebSockets to SSH with ssh2; no Docker CLI is needed.
WORKDIR /app

COPY package*.json ./
RUN --mount=type=cache,target=/app/.npm \
    npm ci --omit=dev --prefer-offline --cache /app/.npm

COPY server.js ./

# Preserve the previous runtime user; the gateway needs no Docker socket access.
USER root

EXPOSE 3001

# Containers must accept traffic from outside their own network namespace.
ENV TERMINAL_BIND_ADDRESS=0.0.0.0

CMD ["node", "server.js"]
