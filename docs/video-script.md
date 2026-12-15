# 90-second demo video: script

Screen recording of the web build at 1440×900, night theme. Voice-over in plain words. Timings are targets.

| Time | On screen | Voice-over |
| --- | --- | --- |
| 0:00–0:08 | Console at rest, "SIMULATION" label visible. Cursor rests on the banner. | "This is Link Lost, a simulated console for one operator supervising four drones. It's a portfolio piece; nothing here is real." |
| 0:08–0:18 | Point at the map: filled arrowheads with a line ahead of each; Plover's boxed label says "needs decision". Hover the map; the legend shows pointer coordinates. | "Every drone here is verified: a filled arrow, and a line showing where it will be in 30 seconds. Healthy drones stay quiet; Plover is low on battery, so its label speaks up." |
| 0:18–0:30 | Click **Run 50-second scenario**. At 3 s the link drops; the arrows become open chevrons inside dotted rings, every label boxes up, the top bar shows an outlined *Link down*. | "The scenario drops the link. Nothing pretends to be live: the shapes change, the positions become estimates, and the rings show how far off they could be." |
| 0:30–0:42 | At 10 s GNSS jams; rings grow. Point at "Last seen 00:09". | "Now GNSS is jammed too. The rings keep growing, and every value says when it was last seen." |
| 0:42–0:55 | Press `1`, `Space`, `Shift+Enter`. Status shows *Queued · waiting for link*. | "I tell Kestrel to hold. With no link, the command queues. It doesn't pretend to have worked." |
| 0:55–1:05 | Wait; status flips to *Timed out · outcome unknown*; a Retry card appears in Decisions. | "After 20 seconds it times out instead of firing late, and a Retry card joins the decision queue." |
| 1:05–1:15 | Link returns. Point at the *While you were disconnected* card: per-drone drift and battery badges, the expired Hold. Click **Retry**; *Sent* → *Acknowledged by drone*. | "When the link comes back, one card says what changed while I was blind, from what the drones report now. I retry, and success only shows once the drone acknowledges." |
| 1:15–1:25 | Toggle Glove mode; drag a slide-to-commit; toggle Day theme. | "Glove mode uses 56-dp targets and slide-to-commit; day and night themes come from the same design tokens." |
| 1:25–1:30 | README in the browser, the ADR links visible. | "The decisions behind this are in the repo. Thanks for watching." |

Recording notes: record the web build (`wasmJsBrowserDevelopmentRun`). Retake the 0:42–1:05 segment if the
link returns before the 20 s expiry. The scenario's link drop lasts 30 s, so issue the command early in the outage.
