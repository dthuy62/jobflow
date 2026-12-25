# Build from the repo root: docker build -t jobflow-extractor:dev backend/extractor
# Pinned by digest. Debian 13, a release ahead of the backend image: this image exists for pdftotext, the part most
# likely to be attacked through a file, and Debian 12 holds a poppler from 2022.
FROM node:22-trixie-slim@sha256:45721e27b64d8e502e2f73c1662ecc4ec1e21da6c750402cbff7b508b4e42298
ENV NODE_ENV=production
# poppler-utils is pdftotext. Debian's security fixes are taken at build time, as in the backend image. Nothing is
# installed at run time, so npm and apt go: they would only add their own vulnerabilities.
RUN apt-get update \
  && apt-get upgrade -y --no-install-recommends \
  && apt-get install -y --no-install-recommends poppler-utils \
  && rm -rf /var/lib/apt/lists/* \
  && rm -rf /usr/local/lib/node_modules/npm /usr/local/lib/node_modules/corepack /usr/local/bin/npm /usr/local/bin/npx /usr/local/bin/corepack \
  && dpkg --purge apt libapt-pkg7.0 \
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
