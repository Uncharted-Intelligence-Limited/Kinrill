FROM node:24-bookworm-slim

WORKDIR /kinrill
COPY server/.npmrc server/package.json server/package-lock.json ./server/
RUN npm ci --prefix server --omit=dev --no-audit --no-fund \
    && install -d -o node -g node /var/lib/kinrill

COPY server/*.mjs ./server/
COPY server/chain ./server/chain/
COPY app/src/main/res/mipmap-xhdpi/ic_launcher.webp ./app/src/main/res/mipmap-xhdpi/

ENV NODE_ENV=production \
    HOST=0.0.0.0 \
    PORT=47918 \
    KINRILL_APPROVAL_DB=/var/lib/kinrill/approvals.sqlite
EXPOSE 47918
VOLUME ["/var/lib/kinrill"]
USER node
HEALTHCHECK --interval=30s --timeout=5s --start-period=10s \
    CMD ["node", "-e", "fetch('http://127.0.0.1:' + process.env.PORT + '/health').then(r => { if (!r.ok) process.exitCode = 1 }).catch(() => { process.exitCode = 1 })"]
CMD ["node", "server/index.mjs"]
