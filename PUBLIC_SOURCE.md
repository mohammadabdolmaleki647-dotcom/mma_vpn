# Public source snapshot

This repository is a new public snapshot; it does not expose the history of the separate private working repository. The application update feed for this snapshot is `mohammadabdolmaleki647-dotcom/mma_vpn`. The signed engine store remains `mahdima7999/mma-releases`; its existing catalog and embedded signing key are unchanged.

Reproducing an APK from this snapshot requires the external inputs pinned in `.github/workflows/build.yml`, and some historical native binaries still have unresolved provenance/corresponding-source questions. See `docs/SOURCE_DISTRIBUTION_AUDIT.md` before distributing binary releases. Several features are restricted experimental integrations, not full implementations of their named upstream products; see `docs/REQUESTED_INTEGRATIONS.md`.

Known credentials, signing keys and private Git history are not deliberately included. A static scan was performed, but this is not a guarantee that every sensitive item has been found. Upstream source assets may include deliberately public example or shared credentials; consult upstream before operating them as secrets.

## Pool dashboard security

The bundled pool Worker no longer contains a shared dashboard password. To enable its `/stats` and `/crashes` endpoints, set a unique `STATS_PASSWORD` as a Cloudflare Worker secret; without it the endpoints reject access. Existing deployments must configure the secret when updating. Do not place production credentials in this repository.

## PowerTunnel release builds

The Android release retains Netty classes for reflection but excludes several optional desktop/native Netty dependencies. The narrowly scoped R8 warning rules document those absent integrations; the rules do not implement them or demonstrate runtime compatibility. The PowerTunnel integration remains experimental and has not been device-tested in this release.
