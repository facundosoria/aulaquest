# Editor gateway of a session (IDE-016): the only container that publishes the editor to the host.
#
# Base image pinned by digest (same as the egress proxy). To bump it:
#   docker pull node:24-alpine
#   docker inspect --format '{{index .RepoDigests 0}}' node:24-alpine
# and replace the digest below. The gateway has no npm dependencies: Node built-ins only.
FROM node:24-alpine@sha256:ebfe2f90462722a7a4de65e91990e97fe0d401c70e0e762c5b53302f905ec1c1

COPY --chown=root:root gateway.mjs policy.mjs /opt/gateway/

# Unprivileged user of the base image (uid 1000). The app also starts it with --user 1000:1000,
# a read-only root filesystem, no capabilities and no-new-privileges.
USER node
EXPOSE 8080

ENTRYPOINT ["/usr/local/bin/node", "/opt/gateway/gateway.mjs"]
