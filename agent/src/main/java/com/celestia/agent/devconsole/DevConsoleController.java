package com.celestia.agent.devconsole;

import com.celestia.agent.channel.ReplyHandler;
import com.celestia.agent.entitlement.EntitlementProperties;
import com.celestia.agent.entitlement.EntitlementService;
import com.celestia.agent.persistence.store.AppUserRef;
import com.celestia.agent.persistence.store.OnboardingDraftStore;
import com.celestia.agent.persistence.store.UserAccountService;
import com.celestia.agent.persistence.store.WhatsAppWindowStore;
import com.celestia.channel.whatsapp.InboundMessage;
import com.celestia.channel.whatsapp.MessageContent;
import com.celestia.channel.whatsapp.OutboundMessage;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * {@code POST /dev/chat} — a local chat window instead of a real WhatsApp number.
 *
 * <p><b>A development tool, and it is off unless you switch it on.</b> Guarded by
 * {@code celestia.dev-console.enabled}, which defaults to {@code false}, because
 * this endpoint deliberately accepts <em>any</em> phone number from <em>any</em>
 * caller with no signature check. In a deployment that would be an unauthenticated
 * identity-spoofing route into the product; on a developer's machine it is the
 * whole point — typing the owner's number tests the answering path and typing
 * anything else tests onboarding.
 *
 * <h2>It does not go around the guardrail</h2>
 *
 * <p>Constitution V (NON-NEGOTIABLE) says no code path reaches the chat model
 * except through the guardrail. This one reaches nothing directly: it builds the
 * same {@link InboundMessage} the webhook would and hands it to the same
 * {@link ReplyHandler}, so entitlement, the onboarding branch, the gate, the
 * model and the output stage all run in the order they always do. **Nothing here
 * imports a chat-model type, an answerer, or the pipeline** — the two single-path
 * ArchUnit rules and SPEC-017's third rule all still hold, and this class is
 * subject to them like any other.
 *
 * <p><b>What it skips, and why that is safe.</b> Three things the production path
 * does and this does not: the raw-body signature check (there is no Meta
 * signature to check), the inbox/outbox tables (a reply is returned synchronously
 * rather than queued, so there is no delivery to retry), and the 24-hour window
 * policy (no real template is sent). None of them is a guardrail; all of them are
 * channel plumbing. The reply you see is the reply the real path would compose.
 */
@RestController
@ConditionalOnProperty(name = "celestia.dev-console.enabled", havingValue = "true")
public class DevConsoleController {

    private static final Logger log = LoggerFactory.getLogger(DevConsoleController.class);

    private final UserAccountService accounts;
    private final WhatsAppWindowStore windows;
    private final ReplyHandler replyHandler;
    private final OnboardingDraftStore drafts;
    private final EntitlementService entitlement;
    private final EntitlementProperties entitlementProperties;

    public DevConsoleController(
            UserAccountService accounts,
            WhatsAppWindowStore windows,
            ReplyHandler replyHandler,
            OnboardingDraftStore drafts,
            EntitlementService entitlement,
            EntitlementProperties entitlementProperties) {
        this.accounts = accounts;
        this.windows = windows;
        this.replyHandler = replyHandler;
        this.drafts = drafts;
        this.entitlement = entitlement;
        this.entitlementProperties = entitlementProperties;
        log.warn("DEV CONSOLE IS ENABLED at POST /dev/chat — unauthenticated, accepts any "
                + "phone number. Never enable this on a reachable deployment.");
    }

    /**
     * One message in, one reply out.
     *
     * @param phone the sender, in E.164. This <b>is</b> the identity, exactly as
     *     the verified WhatsApp number is in production (Constitution VII) — which
     *     is why the endpoint is dev-only: here it is merely asserted
     * @param text what was typed, for an ordinary message
     * @param selectionId the id of a list row that was tapped, instead of text
     */
    public record ChatRequest(String phone, String text, String selectionId) {}

    /**
     * What to show.
     *
     * @param kind {@code text} or {@code list} — the page renders a list as
     *     tappable rows, so place disambiguation can actually be tested
     * @param body the message
     * @param header the list's header, when there is one
     * @param rows the tappable rows, when there are any
     * @param state the sender's onboarding position <b>after</b> this message, so
     *     a tester can see the state machine move — or see that it did not, which
     *     is what a re-ask looks like and is otherwise invisible
     * @param entitled whether this sender may be answered at all. An onboarded
     *     user with {@code false} getting the not-open reply is correct behaviour,
     *     and seeing the flag is what stops that looking like a bug
     */
    public record ChatReply(
            String kind, String body, String header, List<Row> rows, String state, boolean entitled) {

        public record Row(String id, String title, String description) {}

        /** A refusal before anything was looked up. */
        static ChatReply error(String body) {
            return new ChatReply("error", body, null, List.of(), null, false);
        }
    }

    /**
     * Which numbers may be <b>answered</b>, so the tester does not have to guess.
     *
     * <p><b>Why the console needs telling.</b> Entitlement is server configuration
     * the page cannot see, so without this a tester types a number, onboards
     * through six messages, asks a question and gets "Celestia isn't open to new
     * readings just yet" — which is correct behaviour and looks exactly like a
     * broken build.
     *
     * <p><b>Why it is only ever one number.</b> Constitution v3.0.0 permits a
     * third-party inference API only while the allow-list holds exactly one, and
     * {@code OwnerOnlyAllowListGuard} refuses to start the application otherwise.
     * To test questions as a different number, change
     * {@code celestia.entitlement.allow-list} to that number and restart — one at
     * a time is the invariant, not a limitation of this console.
     *
     * <p>Safe to expose only because this whole controller is dev-only: it reveals
     * the tester's own configuration to the tester's own browser.
     */
    @GetMapping("/dev/config")
    public ResponseEntity<DevConfig> config() {
        return ResponseEntity.ok(new DevConfig(entitlementProperties.allowList()));
    }

    /**
     * @param allowList the numbers that may be answered. Everything else reaches
     *     onboarding and then the honest not-open reply
     */
    public record DevConfig(List<String> allowList) {}

    @PostMapping("/dev/chat")
    public ResponseEntity<?> chat(@RequestBody ChatRequest request) {
        String phone = normalise(request.phone());
        if (phone == null) {
            return ResponseEntity.badRequest().body(ChatReply.error(
                    "Give a phone number in E.164 form, for example +919000000001."));
        }
        boolean tapped = request.selectionId() != null && !request.selectionId().isBlank();
        if (!tapped && (request.text() == null || request.text().isBlank())) {
            return ResponseEntity.badRequest().body(ChatReply.error("Nothing to send."));
        }

        MessageContent content = tapped
                ? new MessageContent.InteractiveReplyContent(request.selectionId(), "")
                : new MessageContent.TextContent(request.text());
        InboundMessage inbound = new InboundMessage(
                "dev." + UUID.randomUUID(), phone, Instant.now(), content);

        // The same three lines WhatsAppInboundWorker runs, minus the outbox: the
        // reply is returned rather than queued for delivery.
        AppUserRef user = accounts.findOrCreate(phone);
        windows.recordInbound(user.id(), inbound.timestamp());
        OutboundMessage reply = replyHandler.reply(user, inbound);

        // Read AFTER the reply: the state the flow left the user in is what a
        // tester needs, and a re-ask is only recognisable as one because the
        // state did not move.
        String state = drafts.state(user.id()).name();
        boolean entitled = entitlement.check(phone).allowed();

        return ResponseEntity.ok(render(reply, state, entitled));
    }

    private static ChatReply render(OutboundMessage reply, String state, boolean entitled) {
        return switch (reply) {
            case OutboundMessage.TextMessage t -> new ChatReply(
                    "text", t.body(), null, List.of(), state, entitled);
            case OutboundMessage.InteractiveListMessage l -> new ChatReply(
                    "list",
                    l.bodyText(),
                    l.header(),
                    l.sections().stream()
                            .flatMap(s -> s.rows().stream())
                            .map(r -> new ChatReply.Row(r.id(), r.title(), r.description()))
                            .toList(),
                    state,
                    entitled);
            // Templates are for outside the 24-hour window and carry no body here;
            // showing the key is more useful than pretending to render one.
            case OutboundMessage.TemplateMessage t -> new ChatReply(
                    "text", "[template: " + t.templateKey() + "]", null, List.of(), state, entitled);
        };
    }

    /** Tolerates a number typed without its {@code +}, as the webhook does. */
    private static String normalise(String phone) {
        if (phone == null || phone.isBlank()) {
            return null;
        }
        String trimmed = phone.trim().replaceAll("[\\s()-]", "");
        if (!trimmed.startsWith("+")) {
            trimmed = "+" + trimmed;
        }
        return trimmed.matches("\\+[1-9]\\d{7,14}") ? trimmed : null;
    }
}
