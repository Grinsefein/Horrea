# Multi-arch image supporting both linux/arm64 (aarch64) and linux/amd64 (x86_64)
FROM --platform=$TARGETPLATFORM node:24-alpine

WORKDIR /app

ENV NODE_ENV=production
ENV PORT=8443
ENV DATA_DIR=/data
ENV DEFAULT_QUOTA_BYTES=10737418240

COPY package.json ./
RUN npm install --omit=dev --no-audit --no-fund

COPY server.js ./
COPY src ./src

RUN mkdir -p /data/storage /data/db /data/tmp && chown -R node:node /data /app
USER node

EXPOSE 8443

VOLUME ["/data"]

HEALTHCHECK --interval=30s --timeout=5s --start-period=10s --retries=3 \
  CMD node -e "fetch('http://127.0.0.1:' + (process.env.PORT || 8443) + '/api/health').then(r => process.exit(r.ok ? 0 : 1)).catch(() => process.exit(1))"

CMD ["node", "server.js"]
