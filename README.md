# [Vantage](https://vantage.tsx.lt)

Modern calendar application.

Vantage allows you to manage your events from a variety of sources in a variety of different data formats.

Uses [Open Evnt](https://evnt.directory) and [smallsync](https://github.com/deniz-blue/smallsync).

## For developers

Open an event: `https://eventsl.ink/event?url=<link>`

Let someone edit an event and get it back: `https://eventsl.ink/edit?url=<link>&return=<your page>`. Vantage goes to your page with `#event=<json>`, or `#cancelled=true`.

For an event that isn't online, use `data=<json>` in place of `url`. For one on AT Protocol, use `at=<at:// address>`.

On Android, apps can read and change events through the content provider `content://lt.tsx.vantage.v1.events/events`:

- Permissions: `lt.tsx.vantage.permission.READ_EVENTS` and `lt.tsx.vantage.permission.WRITE_EVENTS`
- Columns: `id` and `json`
- Filters: `?after=`, `?before=` and `?search=`
- To add an event, insert `json`, or `url` for a link

Events are [Open Evnt](https://evnt.directory) JSON.

### Followed Stores

To bring events from your own service into Vantage, serve them as a [smallsync](https://github.com/deniz-blue/smallsync) store that people can follow: `https://vantage.tsx.lt/smallsync/follow-store?url=<store>`.

Vantage only reads from it, with `GET /pull` and no token. It asks for the type `lt.tsx.vantage.event#0`, which looks like this:

```json
{
  "source": { "type": "http", "url": "https://example.com/party.json" },
  "format": "directory.evnt.event",
  "createdAt": "2026-12-29T12:00:00Z"
}
```

If the event has no address, use `{ "type": "local" }` as the source and put its JSON in `document`.

### Sync Store Provider

A [smallsync](https://github.com/deniz-blue/smallsync) server that keeps people's own Vantage data and syncs it between their devices. Anyone can make and host one, for themselves or for everybody. The default is [smallsync.tsx.lt](https://smallsync.tsx.lt).

People add yours in Settings → Sync → Custom. It needs `GET /`, `/pull` and `/push`, over `https`, and one of these:

- **Tokens** that people copy into Vantage.
- **Sign-in** with OAuth 2 and PKCE. Vantage finds it through `/.well-known/oauth-protected-resource` and `/.well-known/oauth-authorization-server`. Its client id is `vantage`, its scopes are `read:* write:*`, and its redirects are `https://vantage.tsx.lt/smallsync/signed-in` and `lt.tsx.vantage:/smallsync/signed-in`.
