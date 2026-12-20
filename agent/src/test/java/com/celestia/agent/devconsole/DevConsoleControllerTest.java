package com.celestia.agent.devconsole;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.celestia.agent.channel.ReplyHandler;
import com.celestia.agent.entitlement.EntitlementDecision;
import com.celestia.agent.entitlement.EntitlementProperties;
import com.celestia.agent.entitlement.EntitlementService;
import com.celestia.agent.onboarding.OnboardingState;
import com.celestia.agent.persistence.store.AppUserRef;
import com.celestia.agent.persistence.store.OnboardingDraftStore;
import com.celestia.agent.persistence.store.UserAccountService;
import com.celestia.agent.persistence.store.WhatsAppWindowStore;
import com.celestia.channel.whatsapp.InboundMessage;
import com.celestia.channel.whatsapp.MessageContent;
import com.celestia.channel.whatsapp.OutboundMessage;
import com.celestia.channel.whatsapp.OutboundMessage.InteractiveListMessage;
import com.celestia.channel.whatsapp.OutboundMessage.ListRow;
import com.celestia.channel.whatsapp.OutboundMessage.ListSection;
import com.celestia.channel.whatsapp.OutboundMessage.TextMessage;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.ResponseEntity;

/**
 * The dev console's endpoint — a development tool, tested like production code
 * because it is the thing that will be trusted when a real reply looks wrong.
 *
 * <p>No database and no Spring context. What matters is that it builds the same
 * {@link InboundMessage} the webhook would and hands it to the <b>real</b>
 * {@link ReplyHandler}, and that it renders an interactive list as rows —
 * otherwise place disambiguation cannot be tested from a browser at all.
 */
class DevConsoleControllerTest {

    private static final AppUserRef USER = new AppUserRef(1L, "+919000000001", true);

    private final UserAccountService accounts = mock(UserAccountService.class);
    private final WhatsAppWindowStore windows = mock(WhatsAppWindowStore.class);
    private final ReplyHandler replyHandler = mock(ReplyHandler.class);
    private final OnboardingDraftStore drafts = mock(OnboardingDraftStore.class);
    private final EntitlementService entitlement = mock(EntitlementService.class);

    private DevConsoleController controller() {
        when(accounts.findOrCreate(any())).thenReturn(USER);
        when(drafts.state(anyLong())).thenReturn(OnboardingState.AWAITING_NAME);
        when(entitlement.check(any())).thenReturn(EntitlementDecision.DENIED_NOT_LISTED);
        return new DevConsoleController(accounts, windows, replyHandler, drafts, entitlement,
                new EntitlementProperties(List.of("+919000000001")));
    }

    private void replyWith(OutboundMessage reply) {
        when(replyHandler.reply(any(), any())).thenReturn(reply);
    }

    private static DevConsoleController.ChatReply body(ResponseEntity<?> response) {
        return (DevConsoleController.ChatReply) response.getBody();
    }

    @Test
    @DisplayName("a typed message reaches the real reply handler as a TextContent")
    void textGoesThroughTheRealHandler() {
        replyWith(new TextMessage(USER.phoneE164(), "What name should I call you by?"));

        ResponseEntity<?> response = controller()
                .chat(new DevConsoleController.ChatRequest("+919000000001", "hello", null));

        ArgumentCaptor<InboundMessage> sent = ArgumentCaptor.forClass(InboundMessage.class);
        verify(replyHandler).reply(any(), sent.capture());
        assertThat(sent.getValue().content()).isEqualTo(new MessageContent.TextContent("hello"));
        assertThat(sent.getValue().fromE164()).isEqualTo("+919000000001");
        assertThat(body(response).kind()).isEqualTo("text");
        assertThat(body(response).body()).isEqualTo("What name should I call you by?");
    }

    @Test
    @DisplayName("a tapped row arrives as an InteractiveReplyContent, not as text")
    void selectionIsASelection() {
        replyWith(new TextMessage(USER.phoneE164(), "Let me read that back:"));

        controller().chat(new DevConsoleController.ChatRequest(
                "+919000000001", null, "opencage:18.52040,73.85670"));

        ArgumentCaptor<InboundMessage> sent = ArgumentCaptor.forClass(InboundMessage.class);
        verify(replyHandler).reply(any(), sent.capture());
        assertThat(sent.getValue().content())
                .isInstanceOf(MessageContent.InteractiveReplyContent.class);
        assertThat(((MessageContent.InteractiveReplyContent) sent.getValue().content()).id())
                .isEqualTo("opencage:18.52040,73.85670");
    }

    @Test
    @DisplayName("an interactive list is rendered as rows, so disambiguation is testable")
    void listRepliesBecomeRows() {
        replyWith(new InteractiveListMessage(
                USER.phoneE164(),
                "Which one?",
                "I found a few places with that name.",
                List.of(new ListSection("Places", List.of(
                        new ListRow("fixture:nashik", "Nashik", "Maharashtra, India"),
                        new ListRow("none-of-these", "None of these", "Let me type a different place"))))));

        DevConsoleController.ChatReply reply = body(controller()
                .chat(new DevConsoleController.ChatRequest("+919000000001", "Nashik", null)));

        assertThat(reply.kind()).isEqualTo("list");
        assertThat(reply.header()).isEqualTo("Which one?");
        assertThat(reply.rows()).hasSize(2);
        assertThat(reply.rows().getFirst().id()).isEqualTo("fixture:nashik");
        assertThat(reply.rows().getLast().id()).isEqualTo("none-of-these");
    }

    @Test
    @DisplayName("a number typed without its + is accepted, as the webhook does")
    void bareNumberIsNormalised() {
        replyWith(new TextMessage(USER.phoneE164(), "ok"));

        controller().chat(new DevConsoleController.ChatRequest("919000000001", "hi", null));

        verify(accounts).findOrCreate("+919000000001");
    }

    @Test
    @DisplayName("a nonsense number is refused and the handler is never called")
    void badNumberNeverReachesTheHandler() {
        DevConsoleController.ChatReply reply = body(controller()
                .chat(new DevConsoleController.ChatRequest("not-a-number", "hi", null)));

        assertThat(reply.kind()).isEqualTo("error");
        verify(replyHandler, never()).reply(any(), any());
    }

    @Test
    @DisplayName("an empty message is refused and the handler is never called")
    void emptyMessageNeverReachesTheHandler() {
        DevConsoleController.ChatReply reply = body(controller()
                .chat(new DevConsoleController.ChatRequest("+919000000001", "   ", null)));

        assertThat(reply.kind()).isEqualTo("error");
        verify(replyHandler, never()).reply(any(), any());
    }

    @Test
    @DisplayName("the reply carries the onboarding state and entitlement, so a tester can see the machine move")
    void replyCarriesTheServerState() {
        replyWith(new TextMessage(USER.phoneE164(), "What date were you born?"));

        DevConsoleController.ChatReply reply = body(controller()
                .chat(new DevConsoleController.ChatRequest("+919000000001", "Raghvendra", null)));

        // Read after the reply: a re-ask is only recognisable because the state
        // did not move, which is invisible from the bubbles alone.
        assertThat(reply.state()).isEqualTo("AWAITING_NAME");
        assertThat(reply.entitled()).isFalse();
    }

    @Test
    @DisplayName("the console can learn which number may be answered, so a tester need not guess")
    void configExposesTheAllowList() {
        // Without this the tester onboards through six messages, asks a question,
        // gets the honest not-open reply, and cannot tell it from a broken build.
        assertThat(controller().config().getBody().allowList()).containsExactly("+919000000001");
    }

    @Test
    @DisplayName("the 24-hour window is recorded, as the worker does")
    void windowIsRecorded() {
        replyWith(new TextMessage(USER.phoneE164(), "ok"));

        controller().chat(new DevConsoleController.ChatRequest("+919000000001", "hi", null));

        verify(windows).recordInbound(anyLong(), any());
    }
}
