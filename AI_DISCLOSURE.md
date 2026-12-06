# AI Disclosure

**StageDeck was developed with heavy use of AI** (Anthropic's Claude, via Claude Code). Most of the
source code, tests, build configuration and documentation was drafted by an AI assistant.

That does not change who is responsible: **the maintainer is.** AI output is treated as an
untrusted draft. Before anything is released, a human has to

- read all of the code (not just skim the diff),
- run the tests and try the app against a real console,
- check the protocol behaviour against the reference implementation,
- and take responsibility for what ships.

The protocol layer was written by reading the community project (its `package.json` declares the MIT license; no separate LICENSE file was found when this was written – verify before relying on this)
[`featherbear/presonus-studiolive-api`](https://github.com/featherbear/presonus-studiolive-api).
It is **not** verified against official PreSonus documentation (none is public). The maintainer
tested the basic connection and muting on a StudioLive 32SC; newer features (fader levels, fades,
steps, scene recall) have **not yet been verified on hardware** unless a release says so. Treat every
release accordingly: test before you rely on it in a live show, and keep the mixer's own surface and
Universal Control as a fallback.

If you contribute AI-assisted code, please say so in the pull request and make sure you have
understood and tested every line you submit.
