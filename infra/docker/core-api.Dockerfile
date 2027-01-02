# syntax=docker/dockerfile:1.7.1@sha256:a57df69d0ea827fb7266491f2813635de6f17269be881f696fbfdf2d83dda33e

ARG NODE_IMAGE=node:24-bookworm-slim@sha256:6f7b03f7c2c8e2e784dcf9295400527b9b1270fd37b7e9a7285cf83b6951452d

FROM ${NODE_IMAGE} AS admin-build
WORKDIR /build/apps/core-admin
COPY packages/platform-browser-runtime/package.json /build/packages/platform-browser-runtime/
COPY packages/pearl-tokens/package.json /build/packages/pearl-tokens/
COPY apps/core-admin/package*.json ./
RUN --mount=type=cache,target=/root/.npm npm ci --prefer-offline --no-audit --no-fund
COPY packages/platform-browser-runtime/ /build/packages/platform-browser-runtime/
COPY packages/pearl-tokens/ /build/packages/pearl-tokens/
COPY apps/core-admin/ ./
RUN npm run build

FROM ${NODE_IMAGE} AS api-deps
WORKDIR /build/services/core-api
COPY packages/platform-auth/package.json /build/packages/platform-auth/
COPY packages/api-contract/package.json /build/packages/api-contract/
COPY services/core-api/package*.json ./
RUN --mount=type=cache,target=/root/.npm npm ci --prefer-offline --omit=dev --no-audit --no-fund

FROM ${NODE_IMAGE} AS runtime
ENV NODE_ENV=production \
    CORE_PORT=3045 \
    CORE_ADMIN_DIST=/app/apps/core-admin/dist

WORKDIR /app
COPY --chown=node:node packages/platform-auth/ ./packages/platform-auth/
COPY --chown=node:node packages/api-contract/ ./packages/api-contract/
COPY --chown=node:node packages/notification-email/ ./packages/notification-email/
COPY --chown=node:node services/core-api/ ./services/core-api/
COPY --from=api-deps --chown=node:node /build/services/core-api/node_modules ./services/core-api/node_modules
COPY --from=admin-build --chown=node:node /build/apps/core-admin/dist ./apps/core-admin/dist

RUN mkdir -p /app/services/core-api/uploads /app/services/core-api/logs \
    && chown node:node /app/services/core-api/uploads /app/services/core-api/logs

USER node
WORKDIR /app/services/core-api
EXPOSE 3045

HEALTHCHECK --interval=30s --timeout=5s --start-period=30s --retries=3 \
  CMD ["node", "-e", "fetch('http://127.0.0.1:3045/readyz').then((res) => process.exit(res.ok ? 0 : 1)).catch(() => process.exit(1))"]

CMD ["node", "server.js"]
