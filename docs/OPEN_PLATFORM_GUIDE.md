# FuzzStar Open Platform & OAuth 2.1 Integration Guide

## 1. Developer Center (Self-Service)
Authenticated users can register OAuth 2.1 apps and issue scoped API keys under `/api/v1/developer`:
- `GET /api/v1/developer/oauth2/guide` — Public metadata & allowed scopes
- `POST /api/v1/developer/apps` — Register app (`PUBLIC_SPA` or `CONFIDENTIAL_SERVER`); automatically creates an OAuth 2.1 PKCE-enforced `RegisteredClient`
- `GET /api/v1/developer/apps` / `DELETE /api/v1/developer/apps/{appId}`
- `POST /api/v1/developer/apps/{appId}/keys` — Issue scoped `fs_live_...` API key (plaintext returned once)
- `DELETE /api/v1/developer/keys/{keyId}`

## 2. OAuth 2.1 + OIDC (Authorization Code + PKCE Required)
- Discovery: `/.well-known/openid-configuration`
- JWKS: `/.well-known/jwks.json`
- Authorization: `/oauth2/authorize`
- Token: `/oauth2/token`
- Allowed redirect URIs must be exact `https://` URLs (or `http://localhost` / `http://127.0.0.1` for local development). Wildcards are strictly rejected.

## 3. Open API (`/api/open/v1`)
Pass your key via `X-API-Key: fs_live_...`:
- `GET /api/open/v1/health` (public)
- `GET /api/open/v1/artworks` (scope: `read:artworks`)
- `GET /api/open/v1/fursonas/{id}` (scope: `read:fursonas`)
- `GET /api/open/v1/conventions` (scope: `read:conventions`)

## 4. oEmbed & OpenGraph Previews
- `GET /api/v1/oembed?type=artwork&id={id}`
- `GET /api/v1/share/og/fursona/{id}`
- Artworks carrying Content Warning (CW) tags are automatically masked in link previews.
