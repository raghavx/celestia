package com.celestia.channel.whatsapp;

/**
 * The content of one inbound WhatsApp message.
 *
 * <p><b>Sealed on purpose.</b> Adding a permitted subtype makes every
 * non-exhaustive {@code switch} over this type a compile error, so a new shape of
 * message <em>finds</em> its readers instead of relying on anyone remembering
 * them. SPEC-017 added {@link InteractiveReplyContent} and that is exactly how its
 * readers were found.
 */
public sealed interface MessageContent
        permits MessageContent.TextContent,
                MessageContent.InteractiveReplyContent,
                MessageContent.UnsupportedContent {

    record TextContent(String body) implements MessageContent {
        public TextContent {
            if (body == null) {
                throw new IllegalArgumentException("body must not be null");
            }
        }
    }

    /**
     * A row or button the user tapped in an interactive message we sent
     * (SPEC-017 FR-019).
     *
     * <p>Sending an interactive list has been supported since SPEC-009
     * ({@link OutboundMessage.InteractiveListMessage}); receiving the selection
     * was not, so until this existed a tapped row arrived as
     * {@link UnsupportedContent} and the user was told "text only" — which made
     * the built outbound half unusable.
     *
     * @param id the {@code ListRow} id we sent, so the selection resolves against
     *     what was actually offered rather than against a freshly ranked list
     * @param title the row's title, for logs and for a readable confirmation
     */
    record InteractiveReplyContent(String id, String title) implements MessageContent {
        public InteractiveReplyContent {
            if (id == null || id.isBlank()) {
                throw new IllegalArgumentException("id must not be blank");
            }
            title = title == null ? "" : title;
        }
    }

    /** A message type this channel does not specifically understand yet (image, audio, location, …). */
    record UnsupportedContent(String type) implements MessageContent {
        public UnsupportedContent {
            if (type == null || type.isBlank()) {
                throw new IllegalArgumentException("type must not be blank");
            }
        }
    }
}
