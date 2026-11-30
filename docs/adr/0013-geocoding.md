# ADR 0013: Geocoding of birth place

- **Status:** accepted
- **Date:** 2026-09-02
- **Accepted:** 2026-09-10 (SPEC-007 `/speckit-plan`)
- **Decision ref:** D13 (PROJECT_PLAN.md §2)

## Context

KP cusps need accurate coordinates. Users give free-text places ("Pune",
"Bandra, Bombay"). We need place → lat/lon with disambiguation, and the result
also feeds the timezone lookup (ADR-0014).

## Options considered

1. Self-host **Nominatim** (OSM data) — no per-call cost or limits; ~30 GB planet
   database plus hardware, or a regional extract.
2. Self-host **Photon** (search-optimised, built on Nominatim data) — better fuzzy
   search; similar footprint.
3. **Hosted API** (OpenCage, LocationIQ, Google) — trivial to operate; per-call
   cost; ToS and caching constraints; an external dependency.

## Decision

Option 3 (**OpenCage**) for v1 speed-to-market, behind a `Geocoder` interface in
`geo`, with every result cached in `geocode_cache` so repeat places cost nothing
and stay deterministic. Migrate to self-hosted Photon if call volume or ToS
becomes a problem.

## Consequences

- An API key per environment (env var, not committed).
- The cache layer is required, not optional.
- Disambiguation UX (WhatsApp interactive list) is part of SPEC-010.
- Historical or colloquial place names may need a small manual alias map.
- **Adapter timing (SPEC-007 `/speckit-plan`, 2026-09-10):** the `Geocoder`
  *port*, the value objects, query normalisation + ranking, the `GeocodeCache`
  port + an in-memory cache, and a bundled-data `FixtureGeocoder` are delivered
  in SPEC-007's pure `geo` module. The **OpenCage HTTP adapter itself is
  deferred to its consumer** (SPEC-009 channel / SPEC-010 onboarding) — it is
  edge I/O with an API key and live-HTTP contract tests, Constitution IX keeps
  it out of `geo`, and nothing calls `geocodePlace` until the WhatsApp channel
  and the onboarding FSM exist. Until then the `FixtureGeocoder` is the only
  binding and is sufficient for SPEC-008's Phase 3 exit.

## Status of the adapter (SPEC-017, 2026-11-30)

**Built.** The OpenCage HTTP adapter is `geo-opencage`, package
`com.celestia.geocoding.opencage`, wired in
`agent/.../onboarding/OnboardingConfig.java` as
`CachingGeocoder(OpenCageGeocoder, JpaGeocodeCache)`.

**The stale cross-reference that hid it for three specs.** The consequences above
defer the adapter "to its consumer (SPEC-009 channel / **SPEC-010 onboarding**)".
The roadmap was later re-ordered into stages A–C and onboarding moved **010 →
017** (PROJECT_PLAN.md records the renumbering). Nothing updated this ADR, so the
work was assigned to a spec number that no longer existed, and three features
shipped without anyone noticing the owner had moved. It cost something real:
SPEC-012 T041 ran the owner's eval set against coordinates **typed in by hand**
(25.58°N, 83.58°E for Ghazipur), accurate to about a town's width, and that was
recorded as a caveat on the SC-001 verdict rather than as a missing feature.
*A deferral that survives three specs is not a deferral; it is an unowned
requirement.*

**ToS and caching, reconciled at last.** This ADR named "ToS and caching
constraints" as the cost of choosing a hosted provider, then made the cache
*required, not optional* — and never recorded the two being checked against each
other. Checked 2026-11-30 against the provider's published FAQ: **results may be
stored indefinitely** ("you can store the results as long as you like"),
including after an account is cancelled. So `geocode_cache` having no expiry
column is **correct as built**, not a latent breach. Had it gone the other way,
the cache would have been a licence problem discovered after launch.

**Also established**: free tier is 1 request/second and 2,500/day, with **HTTP
402** on quota exhaustion — which the adapter maps to *lookup unavailable*,
distinct from "no match", because telling a user their town does not exist when
nobody paid the bill is a different failure (SPEC-017 FR-016e).

### Open items

1. **An API key per environment is still required** and is an owner action
   (SPEC-017 T071). It blocks SC-001, SC-014 and SC-016 — the three criteria no
   fixture can satisfy. Everything else in SPEC-017 is buildable, testable and
   mergeable without it.
2. **Where attribution appears in a chat product.** The provider's credits page
   requires attribution; OSM data is ODbL and, per the OSMF guidance cited there,
   geocoding does not trigger share-alike. There is no page footer in WhatsApp.
   **Recommendation: the terms/privacy pages ADR-0022 already owes**, not a credit
   line repeated in every onboarding reply — Constitution V keeps the product's
   own text fixed and minimal.
3. **Coverage for small Indian towns is unmeasured.** `OpenCageGeocoderLiveIT`
   prints the count that resolve to nothing; nobody has yet said what count is
   acceptable. If it is poor, that is a finding about the provider, and the escape
   hatch named above (self-hosted Photon) is the answer rather than loosening the
   test.
