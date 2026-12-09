# Rex for Kompakt

A calm, E Ink client for [Rex](https://www.superlogical.com/rex/), Superlogical's terminal
multiplexer, on the Mudita Kompakt. It is a "check on my sessions" app, not a live shell:

- **Sessions**: every session on the server, each summarised by what its programs report
  through Rex's program status (for example "Claude · Has a question"), so the one that needs
  you stands out.
- **Session**: a text snapshot of a pane (scrollback and screen), taken on open, on Refresh,
  and once just after you send something. Never streamed, so the panel redraws only when you act.
  Volume up and down page the text. Long-press selects text to copy; URLs are underlined and open on tap. A monospace field sends a line with Enter; ⋮ > Keys sends single keys (1, 2, 3, y, n, Enter, Ctrl-C,
  Esc, Tab, Up, Down). ⋮ also picks the pane and the text size.
- **Prompts**: when a Rex script asks connected apps for text or a pick
  (`client_prompt_requested`), the question opens as a bottom sheet; the first app to answer wins.

The UI follows the `kompakt-eink-ui` skill (`.claude/skills/kompakt-eink-ui`); `KompaktUi.kt` is
that skill's reference file.

## Connecting

Rex has no passwords or tokens: it identifies the caller by its transport. This app uses the
server's built-in Tailscale node, so the phone must be on the same tailnet and signed in as the
server's owner (or as a member, if the server allows tailnet members).

1. On the computer, check the node's name: `rex server status` (for example
   `my-mac-rex.example.ts.net`).
2. In the app, open Settings, enter that name, Test, then Save. Or set it over adb:
   `adb shell am start -n com.mudita.mmd.samples.rex/.MainActivity --es server my-mac-rex.example.ts.net`

## Protocol notes (Rex 1.0.1, control API revision 31)

- Control: WebSocket `wss://<node>/api/control`, subprotocol `rex.control.v1`, one JSON object
  per text frame. The client sends `hello` (`api_revision: 31`) within 5 s; the server answers
  `welcome`. Requests are `{type: "request", id, method, payload}`; responses carry `payload`
  or `error {code, message, status}`. The server pings every 120 s (WebSocket ping frames).
- Methods that name a `session_id` need `session.attach` on the connection first (409 otherwise).
- Screen text: block method `com.superlogical.terminal.format` with
  `{format: "text", trim: true, unwrap: true, max_bytes}`; when the reply has an `id`, read the
  rest with `com.superlogical.terminal.blob_read`.
- Input: `com.superlogical.terminal.write {data}` for text, `client.key` for named keys.
- Program status: `com.superlogical.terminal.program_status` → `records[] {state, kind, app, title, msg}`
  where `state` is idle, working, done, blocked or error.
- A WebSocket upgrade with a foreign `Origin` header is refused (403); OkHttp sends none.

Rex is closed source and its API may change; check `GET /api/help` on the server when a call fails.
