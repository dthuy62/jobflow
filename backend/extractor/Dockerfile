# Build from the repo root: docker build -t jobflow-extractor:dev backend/extractor
# The same base as the backend image, pinned by digest.
FROM node:22-slim@sha256:4b150b48b4116e2a22f2c39cc27025fbf4f153e2078fd3b14d159fdb5c7279da
ENV NODE_ENV=production
# poppler-utils is pdftotext. Debian's security fixes are taken at build time, as in the backend image. Nothing is
# installed at run time, so npm and apt go: they would only add their own vulnerabilities.
RUN apt-get update \
  && apt-get upgrade -y --no-install-recommends \
  && apt-get install -y --no-install-recommends poppler-utils \
  && rm -rf /var/lib/apt/lists/* \
  && rm -rf /usr/local/lib/node_modules/npm /usr/local/lib/node_modules/corepack /usr/local/bin/npm /usr/local/bin/npx /usr/local/bin/corepack \
  && dpkg --purge apt libapt-pkg6.0 \
  # The socket's volume takes this directory's owner and mode when Docker first creates it: root's, so that no
  # parser can remove or replace the socket.
  && mkdir -m 0755 /run/extractor
WORKDIR /app
# Named one by one: nothing else in the folder, such as the tests, enters the image.
COPY server.mjs main.mjs ./
# Root on purpose: main.mjs runs each file's parser as a user of its own, which only root can arrange. Compose drops
# every capability but the two that takes.
USER root
CMD ["node", "main.mjs"]
