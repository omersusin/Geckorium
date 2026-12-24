# omersusin/support

Static support hub for projects by Ömer Süsin, published at
`https://omersusin.github.io/support` from the `main` branch with GitHub Pages.

## Files

- `index.html`: semantic shell with static CSP meta.
- `config.json`: single content source for site metadata, developer socials,
  project contexts, payment links and exact crypto addresses.
- `assets/styles.css`: system-font light/dark styles using the Geckorium
  Mineral palette; no external fonts or images.
- `assets/app.js`: context routing (`?from=geckorium` or
  `?project=geckorium`), EN/TR and theme toggles, copy actions and local QR
  rendering. Unknown context falls back to the general support view; query
  values are never used as redirect targets.
- `assets/qr.js`: vendored `kazuhikoarase/qrcode-generator` (MIT), pinned at
  commit `83b7e8fe3fddd3b0368dbafd6ce56995bd25e3c8`, with license at
  `assets/LICENSE-qr.txt`.
- `.nojekyll`: serve files as plain static assets on GitHub Pages.

## Behavior and privacy

- No analytics, ads, accounts, cookies, external fonts, third-party scripts or
  remote QR APIs.
- `fetch('config.json')` is same-origin only; CSP restricts scripts, styles,
  images and connections to self (plus `data:` for images).
- QR codes are drawn locally on a canvas from the exact address in
  `config.json`.
- Crypto cards show per-network badges, wrong-chain warnings and local copy
  controls. EVM networks are listed explicitly on the shared EVM card.
- Developer socials are separated from project community links. Bugs and logs
  are routed to GitHub Issues or the project Telegram group, not personal DMs.
- GitHub Pages itself receives standard web request data under GitHub's
  privacy statement.

## Local preview

```sh
python3 -m http.server 8000
```

Open `http://localhost:8000/` for general support and
`http://localhost:8000/?from=geckorium` for the Geckorium context. Use
`?from=unknown` to verify the general fallback.

## Pre-publish check

Run the repository check before publishing:

```sh
python3 scripts/verify_support_hub.py
```

It verifies the file set, the six locked crypto addresses, absence of
forbidden payment channels, the static CSP, same-origin asset policy and the
vendored QR attribution. Never edit the locked addresses without owner
approval.

## Publishing checklist

1. Create `omersusin/support` and copy this directory to the repository root.
2. Enable GitHub Pages from `main` with the `/ (root)` folder.
3. Confirm `https://omersusin.github.io/support/` works in light/dark and
   EN/TR, and with `?from=geckorium`.
4. Verify all six addresses match the locked values character-for-character.
5. Confirm the browser network panel shows only same-origin requests.

## License

MIT, copyright `Ömer Süsin, 2026`. The vendored QR library keeps its own MIT
license in `assets/LICENSE-qr.txt`.
