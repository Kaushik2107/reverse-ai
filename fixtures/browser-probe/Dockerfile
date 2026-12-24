# syntax=docker/dockerfile:1
FROM node@sha256:57701ab7c5e907b8a28c043c4ae5dad66156fc2016bc05602f07d688cf2c0202
ENV PLAYWRIGHT_BROWSERS_PATH=/opt/browsers
WORKDIR /probe
COPY package.json package-lock.json ./
RUN npm ci --ignore-scripts && npx playwright install --with-deps --only-shell chromium
COPY scope.mjs scope.test.mjs probe.mjs web-contract.json ./
RUN npm test
LABEL ai.reverse.fixture="booking-browser-v1" ai.reverse.policy="trusted-fixture-v1"
USER 10001:10001
ENTRYPOINT ["node","/probe/probe.mjs"]
