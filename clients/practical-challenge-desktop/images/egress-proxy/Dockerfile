# Allowlist forward proxy for the toolchain containers of a session (RUN-015).
#
# Base image pinned by digest. To bump it:
#   docker pull node:24-alpine
#   docker inspect --format '{{index .RepoDigests 0}}' node:24-alpine
# and replace the digest below. The proxy has no npm dependencies: Node built-ins only.
FROM node:24-alpine@sha256:ebfe2f90462722a7a4de65e91990e97fe0d401c70e0e762c5b53302f905ec1c1

# /etc/egress is the mount point of the (per-session, read-only for the proxy) policy volume. It is
# owned by the unprivileged user so Docker hands that ownership to the fresh volume.
RUN mkdir -p /opt/egress /etc/egress && chown node:node /etc/egress

COPY --chown=root:root proxy.mjs policy.mjs write-config.mjs forward.mjs /opt/egress/

USER node
EXPOSE 3128

ENTRYPOINT ["/usr/local/bin/node", "/opt/egress/proxy.mjs"]
CMD ["/etc/egress/policy.json"]
