# Contract — receiving a selection

**Feature**: SPEC-017 · **Module**: `channel-whatsapp` (SPEC-009) · **Assigned by**: ADR-0013

## The gap

The outbound half is built:

```java
record InteractiveListMessage(String to, String header, String bodyText, List<ListSection> sections)
record ListSection(String title, List<ListRow> rows)
record ListRow(String id, String title, String description)
```

The inbound half is not. `MessageContent` permits two subtypes, and
`InboundPayloadParser` maps `type == "text"` to `TextContent` and
**everything else** to `UnsupportedContent`:

```java
? new MessageContent.TextContent(node.path("text").path("body").asString(""))
: new MessageContent.UnsupportedContent(type.isBlank() ? "unknown" : type);
```

So a user who taps a row today is answered "text only", and FR-019 cannot hold.

## The change — additive

```java
public sealed interface MessageContent
        permits MessageContent.TextContent,
                MessageContent.InteractiveReplyContent,   // new
                MessageContent.UnsupportedContent {

    /** A tapped list row or button. `id` is the ListRow id we sent. */
    record InteractiveReplyContent(String id, String title) implements MessageContent {}
}
```

`InboundPayloadParser` gains one branch for `type == "interactive"`, reading the
`list_reply` / `button_reply` id and title.

## Why this is safe to add to a module this feature does not own

- **Additive**: a new permitted subtype and one parser branch. No existing
  behaviour changes; `TextContent` and `UnsupportedContent` are untouched.
- **Already assigned**: ADR-0013's consequences place the interactive-list
  disambiguation in "SPEC-010 onboarding" — this feature under its pre-renumbering
  number. The work is inherited, not claimed.
- **Exhaustiveness is the point**: because `MessageContent` is `sealed`, every
  existing `switch` over it that is not exhaustive **fails to compile** until it
  handles the new case. Adding the subtype is how we find every reader rather
  than hoping we remembered them.

## Obligations

| # | Obligation | Requirement |
|---|---|---|
| 1 | A selection resolves against `candidates_json` — the list the user was actually shown — never against a fresh provider query | FR-017, data-model |
| 2 | An id not present in that list is re-asked, not guessed | FR-017 |
| 3 | A selection outside `AWAITING_PLACE_CHOICE` is treated as an unexpected message for the current state, not as a silent no-op | FR-012 |
| 4 | Typing the place name again instead of tapping still works — the list is an affordance, not a requirement | research §9 |
| 5 | The answering path keeps its existing behaviour: a non-text message there is still `TEXT_ONLY` | SPEC-012 FR-001 order, unchanged |

## Channel limits

| Limit | Value | Consequence |
|---|---|---|
| rows per interactive list | **10** across all sections | `maxCandidates` ≤ 9, leaving one row for "none of these" |
| row title | 24 characters | a long place name is truncated in the title; the full label goes in `description` |
| customer-service window | 24 hours | onboarding always replies to an inbound message, so the window is open by construction |
