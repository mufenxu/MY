# syntax=docker/dockerfile:1.7.1@sha256:a57df69d0ea827fb7266491f2813635de6f17269be881f696fbfdf2d83dda33e

ARG NODE_IMAGE=node:24-bookworm-slim@sha256:6f7b03f7c2c8e2e784dcf9295400527b9b1270fd37b7e9a7285cf83b6951452d

FROM ${NODE_IMAGE} AS admin-build
WORKDIR /build/apps/exam-admin
COPY packages/platform-browser-runtime/package.json /build/packages/platform-browser-runtime/
COPY packages/pearl-tokens/package.json /build/packages/pearl-tokens/
COPY apps/exam-admin/package*.json ./
RUN --mount=type=cache,target=/root/.npm npm ci --prefer-offline --no-audit --no-fund
COPY packages/platform-browser-runtime/ /build/packages/platform-browser-runtime/
COPY packages/pearl-tokens/ /build/packages/pearl-tokens/
COPY apps/exam-admin/ ./
RUN npm run build

FROM ${NODE_IMAGE} AS api-deps
WORKDIR /build/services/exam-api
COPY packages/platform-auth/package.json /build/packages/platform-auth/
COPY packages/api-contract/package.json /build/packages/api-contract/
COPY services/exam-api/package*.json ./
RUN --mount=type=cache,target=/root/.npm npm ci --prefer-offline --omit=dev --no-audit --no-fund

FROM ${NODE_IMAGE} AS runtime
ENV NODE_ENV=production \
    PORT=3110

WORKDIR /app
COPY --chown=node:node packages/platform-auth/ ./packages/platform-auth/
COPY --chown=node:node packages/api-contract/ ./packages/api-contract/
COPY --chown=node:node services/exam-api/ ./services/exam-api/
COPY --from=api-deps --chown=node:node /build/services/exam-api/node_modules ./services/exam-api/node_modules
COPY --from=admin-build --chown=node:node /build/apps/exam-admin/dist ./services/exam-api/frontend/dist

USER node
WORKDIR /app/services/exam-api
EXPOSE 3110

HEALTHCHECK --interval=30s --timeout=5s --start-period=30s --retries=3 \
  CMD ["node", "-e", "fetch('http://127.0.0.1:3110/readyz').then((res) => process.exit(res.ok ? 0 : 1)).catch(() => process.exit(1))"]

CMD ["node", "src/server.js"]
