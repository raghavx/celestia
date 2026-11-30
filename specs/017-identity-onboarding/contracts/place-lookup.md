# Contract — the place-lookup adapter

**Feature**: SPEC-017 · **Port**: SPEC-007 `contracts/geo-api.md` · **Decision**: ADR-0013

A new module `geo-opencage` supplies **one implementation of one existing
interface**. Nothing in `geo` changes.

## What already exists and is consumed unchanged

```java
// geo — pure, no network (Constitution II)
public interface Geocoder { GeocodeResult geocode(PlaceQuery query); }
public interface GeocodeCache { Optional<GeocodeResult> get(String n); void put(String n, GeocodeResult r); }
public final class CachingGeocoder implements Geocoder { CachingGeocoder(Geocoder delegate, GeocodeCache cache); }
public final class FixtureGeocoder implements Geocoder { … }      // dev + tests
public final class QueryNormalizer { static String normalize(String raw); }
public final class CandidateRanking { static List<PlaceCandidate> rank(PlaceQuery q, List<PlaceCandidate> raw); }
public final class CoordinateQuery { static Optional<PlaceCandidate> parse(String raw); }
public record PlaceCandidate(String id, String displayName, String country,
                             String adminRegion, double latitude, double longitude, String source) {}
```

`JpaGeocodeCache` and the `geocode_cache` table exist from SPEC-008.

## What this feature adds

```java
package com.celestia.geocoding.opencage;   // module: geo-opencage, depends on geo

/** The HTTP binding SPEC-007 FR-011 deferred to its consumer. */
public final class OpenCageGeocoder implements Geocoder {
    public OpenCageGeocoder(OpenCageProperties properties, /* http client */ …);
    @Override public GeocodeResult geocode(PlaceQuery query);
}

/** Per-environment configuration. The key is never committed (ADR-0013). */
public record OpenCageProperties(String baseUrl, String apiKey,
                                 Duration timeout, int maxCandidates) {}
```

Wired in `agent` as `new CachingGeocoder(new OpenCageGeocoder(...), jpaCache)`,
so the cache sits in front of the provider exactly as SPEC-007 specified.

## Obligations this adapter carries

| # | Obligation | Source |
|---|---|---|
| 1 | **Only the place text** is sent. No name, birth date, birth time, phone number or user id leaves the process | FR-016c, SC-015 |
| 2 | No provider type appears in any signature outside this module. Swapping providers changes a dependency, not a caller | FR-016b, Constitution IX |
| 3 | A bounded timeout; never an unbounded wait | FR-016e |
| 4 | **HTTP 402 (quota exceeded)**, a timeout, and a transport failure are all reported as *lookup unavailable* — **never** as "no match" | FR-016e, FR-020 |
| 5 | An empty result set is an **empty candidate list, not an exception** | SPEC-007 FR-009 |
| 6 | Ranking is `CandidateRanking.rank`, not the provider's order | SPEC-007 FR-009 |
| 7 | At most `maxCandidates` offered, **capped at 10** by the channel's list limit, with a "none of these" row | research §9 |
| 8 | No call on a cache hit; no call for a coordinate query (`CoordinateQuery` short-circuits) | FR-016d, SPEC-007 FR-008 |
| 9 | Attribution per the provider's credits page, discharged on the terms/privacy pages ADR-0022 owes — not in every reply | research §8 |

## Provider facts established 2026-11-30

| Fact | Value | Consequence |
|---|---|---|
| Indefinite storage of results | **Permitted** — "you can store the results as long as you like", including after cancellation | `geocode_cache` is compliant **as built**; no expiry column, no TTL. **FR-016f resolved** |
| Rate limit (free trial) | 1 request/second, 2,500/day hard cap | A sequential flow cannot breach 1/s alone; the daily cap binds on *distinct* places |
| Quota exceeded | HTTP **402** | Obligation 4 |
| Licence | OSM data under ODbL; per the OSMF guidance the provider cites, geocoding **does not** trigger ODbL share-alike | Attribution is owed; the data and the cache are unconstrained |

## Testing

| Tier | Binding | Proves |
|---|---|---|
| default build | `FixtureGeocoder` | the flow, the disambiguation, the failure branches |
| default build | a stub HTTP server | the adapter's parsing, the 402 / timeout / empty-result mapping |
| opt-in, needs a key | `OpenCageGeocoder` live | SC-001, SC-014, SC-016 — and nothing else can prove them |

The live tier is excluded from the default build, as the eval harness is in
SPEC-012: a clone with no key must still build and test green.
