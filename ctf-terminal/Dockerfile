FROM node:22-alpine

WORKDIR /app

COPY package*.json ./
RUN --mount=type=cache,target=/app/.npm \
    npm ci --omit=dev --prefer-offline --cache /app/.npm

COPY server.js authorize-terminal.js ./
USER node

EXPOSE 3001

# Containers must accept traffic from outside their own network namespace.
ENV TERMINAL_BIND_ADDRESS=0.0.0.0

CMD ["node", "server.js"]
