# `geo-opencage` — the place-lookup adapter

The HTTP binding for SPEC-007's `Geocoder` port. **SPEC-007 FR-011 required this
to live outside `geo`** (which Constitution II declares pure — no network), and
ADR-0013's consequences deferred it "to its consumer (SPEC-009 channel / SPEC-010
onboarding)". *SPEC-010 onboarding is SPEC-017*, under the number it held before
the roadmap was re-ordered — which is why the reference went untracked while three
specs shipped, and why SPEC-012's eval run used coordinates typed in by hand.

## Configuration

| Key | Default | Notes |
|---|---|---|
| `celestia.geocoder.base-url` | the provider's forward-geocode endpoint | |
| `celestia.geocoder.api-key` | **blank** | `CELESTIA_GEOCODER_API_KEY`. Never committed (ADR-0013: a key per environment) |
| `celestia.geocoder.timeout` | `PT5S` | a lookup must never wait unbounded (FR-016e) |
| `celestia.geocoder.max-candidates` | `5` | the channel allows ten list rows and one is "none of these", so ≤ 9 |

**A blank key is legal and means unconfigured.** A clone with no credentials
still builds, starts and tests green: the adapter reports itself unavailable and
the flow says the place could not be looked up — which is *distinguishable* from a
town that does not exist.

## The three failure mappings (FR-016e)

| Condition | Result | Why it matters |
|---|---|---|
| **HTTP 402** (quota exhausted) | `LookupUnavailableException` | a bill, not a missing town |
| timeout / connection failure | `LookupUnavailableException` | bounded by the configured timeout |
| no results | **empty candidate list** | a place that does not exist is an *answer* |

Conflating the first two with the third would tell a user their birthplace does
not exist when in fact nobody paid the bill. The flow replies differently to each
and an operator acts differently on each.

## What leaves the process

**Only the place text** (FR-016c). No name, birth date, birth time, phone number
or user id. A birth place is personal data and the provider is a *processor*
rather than part of the trust boundary, so the disclosure is the smallest one that
can answer the question. `OpenCageGeocoderTest.onlyThePlaceTextIsSent` asserts
this on the outbound request rather than on intent (SC-015).

## Provider facts, established 2026-11-30

Read from the provider's own published documentation while planning, because
ADR-0013 named "ToS and caching constraints" as the cost of a hosted provider,
then made the cache *required*, and never recorded the two being reconciled.

- **Results may be stored indefinitely** — "you can store the results as long as
  you like", including after an account is cancelled. **So `geocode_cache` having
  no expiry column is correct, not a latent licence breach** (FR-016f). Had this
  gone the other way, the cache built in SPEC-008 would have been a breach
  discovered after launch.
- **Free tier: 1 request/second, 2,500/day.** A sequential conversation cannot
  breach the rate by itself, and the durable cache means the daily cap binds on
  *distinct places* rather than on users — which is also what stops an unentitled
  stranger running up a bill by repeating one answer.
- **Attribution is owed** per the provider's credits page. OSM data is under ODbL
  and, per the OSMF guidance the provider cites, geocoding does **not** trigger
  ODbL share-alike.
  **Open item**: *where* a credit appears in a chat product. Recommended for the
  terms/privacy pages ADR-0022 already owes, not in every onboarding reply.

## Testing

| Tier | Needs | Proves |
|---|---|---|
| `OpenCageGeocoderTest` | nothing | parsing, the three failure mappings, what is sent |
| `OpenCageGeocoderLiveIT` | a real key | SC-001, SC-014, SC-016 — **and nothing else can** |

The live tier is excluded from the default build, exactly as SPEC-012's eval
harness is.

## Migrating provider

Replace this module's dependency and the one binding site in
`agent/.../onboarding/OnboardingConfig.java`. No caller names a provider type
(`OpenCageResponse` is package-private), which is what makes that true rather
than aspirational. ADR-0013 names self-hosted Photon as the escape hatch if cost
or terms bite.
