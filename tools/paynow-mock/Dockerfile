# PayPulse — paynow-mock (dependency-free Node.js service).
FROM node:22-alpine

WORKDIR /app

# No dependencies to install: the server uses only the Node standard library.
COPY package.json ./
COPY server.js ./

ENV NODE_ENV=production
ENV PORT=8090
EXPOSE 8090

# Run as the unprivileged user that ships with the node image.
USER node

HEALTHCHECK --interval=10s --timeout=3s --retries=10 \
  CMD wget -qO- http://localhost:8090/health || exit 1

CMD ["node", "server.js"]
