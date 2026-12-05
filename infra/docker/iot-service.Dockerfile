FROM node:26-bookworm-slim@sha256:c54438ba7af5c051f986abcbd084d07111a0c442343f3c27941806a4dddcb57c AS deps

WORKDIR /app
COPY packages/platform-auth/ ./packages/platform-auth/
WORKDIR /app/services/iot-service
COPY services/iot-service/package*.json ./
RUN npm ci --omit=dev --no-audit --no-fund \
  && npm cache clean --force

FROM node:26-bookworm-slim@sha256:c54438ba7af5c051f986abcbd084d07111a0c442343f3c27941806a4dddcb57c

ENV NODE_ENV=production \
    API_PORT=22102

WORKDIR /app
COPY --chown=node:node packages/platform-auth/ ./packages/platform-auth/
COPY --chown=node:node packages/api-contract/ ./packages/api-contract/
WORKDIR /app/services/iot-service
COPY --from=deps /app/services/iot-service/node_modules ./node_modules
COPY --chown=node:node services/iot-service/src ./src
COPY --chown=node:node services/iot-service/public ./public
COPY --chown=node:node services/iot-service/package.json ./package.json

USER node
EXPOSE 22102
HEALTHCHECK --interval=30s --timeout=5s --start-period=20s --retries=3 \
  CMD ["node", "-e", "fetch(`http://127.0.0.1:${process.env.API_PORT || 22102}/readyz`).then((res) => process.exit(res.ok ? 0 : 1)).catch(() => process.exit(1));"]

CMD ["node", "src/index.js"]
