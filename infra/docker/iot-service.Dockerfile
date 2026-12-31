# syntax=docker/dockerfile:1.7.1@sha256:a57df69d0ea827fb7266491f2813635de6f17269be881f696fbfdf2d83dda33e

ARG NODE_IMAGE=node:24-bookworm-slim@sha256:6f7b03f7c2c8e2e784dcf9295400527b9b1270fd37b7e9a7285cf83b6951452d

FROM ${NODE_IMAGE} AS deps

WORKDIR /build/services/iot-service
COPY packages/platform-auth/package.json /build/packages/platform-auth/
COPY services/iot-service/package*.json ./
RUN --mount=type=cache,target=/root/.npm npm ci --prefer-offline --omit=dev --no-audit --no-fund

FROM ${NODE_IMAGE} AS runtime

ENV NODE_ENV=production \
    IOT_PORT=22102

WORKDIR /app
COPY --chown=node:node packages/platform-auth/ ./packages/platform-auth/
COPY --chown=node:node packages/api-contract/ ./packages/api-contract/
WORKDIR /app/services/iot-service
COPY --from=deps --chown=node:node /build/services/iot-service/node_modules ./node_modules
COPY --chown=node:node services/iot-service/src ./src
COPY --chown=node:node services/iot-service/public ./public
COPY --chown=node:node services/iot-service/package.json ./package.json

USER node
EXPOSE 22102
HEALTHCHECK --interval=30s --timeout=5s --start-period=20s --retries=3 \
  CMD ["node", "-e", "fetch(`http://127.0.0.1:${process.env.IOT_PORT || process.env.API_PORT || 22102}/readyz`).then((res) => process.exit(res.ok ? 0 : 1)).catch(() => process.exit(1));"]

CMD ["node", "src/index.js"]
