# The link between two devices

Sends a parcel from one device to another in the same network. No server, no account,
no internet. Source: `core/.../core/link/`. Tests: `DeviceLinkTest`.

## 1. Finding (UDP 47771)

Only a device whose person opened "Receive" answers. Nobody announces itself.

1. The sender sends `{"geckorium":1,"ask":"receivers"}` to the multicast group
   `239.255.77.71`, to `255.255.255.255` and to the broadcast address of every
   network card, every 0.7 seconds. Many routers drop one of these.
2. The receiver answers directly: `{"geckorium":1,"name":"...","system":"Windows","port":47772}`.

The name proves nothing. The six digits do. When the search finds nothing, the person
types the address that the receiver shows.

## 2. The talk (TCP, 47772 or any free port)

Numbers are big endian. A name has one byte length and at most 200 bytes UTF-8.

| Step | From | Content |
|---|---|---|
| 1 | sender | `GEKO`, version 1, SHA-256 promise of (its public key, its nonce), its name |
| 2 | receiver | `GEKO`, version 1, its public key (65 bytes, P-256), its nonce (16), its name |
| 3 | sender | its public key, its nonce. The receiver checks them against the promise |
| - | both | now know the code and show it |
| 4 | sender | after its person said "same": the offer, encrypted (browser, engine, system, counts) |
| 5 | receiver | after its person said "same": `yes` or `no`, encrypted |
| 6 | sender | the parcel ZIP in blocks of AES-256-GCM (`SealedStream`), then half-close |
| 7 | receiver | `done`, encrypted, after the last block was checked |

- Transcript: SHA-256 over version, both keys, both nonces and both names, each with its length in front.
- Code: first 8 bytes of SHA-256(`geckorium-code`, transcript) without the sign bit, modulo 1 000 000, six digits.
- Keys: HKDF-SHA256 of the ECDH secret with the transcript as salt. Purposes `offer`, `answer`, `data`: three keys.
- A short message is: 4 bytes length, then AES-256-GCM. The nonce is the number of the message for this key.

## 3. Why it is safe

Somebody between the two devices would have to show the same six digits on both. The
sender promises its key **before** it sees the other key, so the attacker cannot try
keys until the digits fit. One guess in a million, and a wrong one is visible.

So these are never allowed:

- A setting or an option that skips the comparison. `--yes` does not do it either.
- Sending the offer before the sender's person confirmed: it holds the counts.
- Dropping the check that a point is on the curve, or the promise.
- A second connection that reuses keys.

## 4. Limits

- Times: 20 s for each answer of a program, 3 min for a person.
- Guest networks and some routers separate the devices from each other. Then only the file helps.
- Windows asks once whether the program may accept connections. "Private networks" is enough.
- A new Android rule: apps that target API 37 need the runtime permission
  `ACCESS_LOCAL_NETWORK`. We target 36. Task card D-03.

## 5. Changing it

Any change of the bytes needs a new `VERSION`. Old and new then refuse each other with
`NEWER_VERSION`. A change of the parcel does not: see `parcel-format.md`.
