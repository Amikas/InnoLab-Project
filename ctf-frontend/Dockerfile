FROM node:22-alpine AS base
WORKDIR /app
COPY package*.json ./
RUN --mount=type=cache,target=/app/.npm \
    npm ci --prefer-offline --cache /app/.npm

FROM base AS builder
# Public browser configuration, frozen into the bundle at build time.
# Never pass secret runtime values as build arguments.
ARG NEXT_PUBLIC_API_URL=""
ARG NEXT_PUBLIC_TERMINAL_URL=""
ENV NEXT_PUBLIC_API_URL=$NEXT_PUBLIC_API_URL
ENV NEXT_PUBLIC_TERMINAL_URL=$NEXT_PUBLIC_TERMINAL_URL
COPY . .
RUN --mount=type=cache,target=/app/.next/cache \
    npm run build

FROM node:22-alpine AS runner
WORKDIR /app
ENV NODE_ENV=production
ENV NEXT_TELEMETRY_DISABLED=1
COPY --from=builder /app/.next/standalone ./
COPY --from=builder /app/.next/static ./.next/static

EXPOSE 3000
ENV PORT=3000
ENV HOSTNAME=0.0.0.0
CMD ["node", "server.js"]
