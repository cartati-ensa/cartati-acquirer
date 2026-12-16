# CFL-36 — image de la boutique (Angular servi par Nginx, utilisateur non root, port 8080).
# Build depuis merchant-front/ :
#   docker build -t merchant-front:local merchant-front              (image finale)
#   docker build --target test merchant-front                       (tests unitaires seulement, utilisé par Jenkins)
FROM node:22-bookworm-slim AS deps
WORKDIR /app
COPY package.json package-lock.json ./
RUN npm ci --no-audit --no-fund

# Tests Karma dans Chromium sans interface
FROM deps AS test
RUN apt-get update && apt-get install -y --no-install-recommends chromium \
    && rm -rf /var/lib/apt/lists/*
ENV CHROME_BIN=/usr/bin/chromium
COPY . .
RUN npm run test:ci

# Build de production : environment.prod.ts (API réelle, pas de simulation)
FROM deps AS build
COPY . .
RUN npm run build

FROM nginxinc/nginx-unprivileged:1.27-alpine
COPY nginx.conf /etc/nginx/conf.d/default.conf
COPY security-headers.conf /etc/nginx/snippets/security-headers.conf
COPY --from=build /app/dist/merchant-front/browser /usr/share/nginx/html
EXPOSE 8080
