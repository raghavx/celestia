package com.celestia.agent.entitlement;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Constitution v3.0.0's bounded exception, enforced rather than trusted
 * (ADR-0026 condition 1).
 *
 * <p>A deployment may use a third-party inference API <b>only</b> while its
 * entitlement allow-list holds exactly one number — the developer's own. This
 * class exists because that sentence in a document is not enough: a working
 * preview on a third-party API creates pressure to add a second number, and that
 * is precisely the transition the deployment rule exists to stop. So
 * <b>the application refuses to start</b> instead.
 *
 * <p>It is constructed only when a third-party provider is selected, so a
 * self-hosted deployment is unaffected and may allow-list whoever it likes.
 *
 * <p><b>What this can and cannot check.</b> Cardinality is mechanical: exactly
 * one entry, or the context fails. <em>Whose</em> number it is cannot be checked
 * by code — nothing here knows who the developer is — so that half remains a
 * human obligation under ADR-0026. The check still does the work that matters:
 * admitting a second person now requires either moving to a self-hosted model or
 * returning for another amendment.
 *
 * <p>The permission also lapses when public sign-up opens. Nothing here can see
 * that, and SPEC-018 will replace this allow-list with a subscription lookup —
 * at which point this guard must fail, loudly, because an allow-list of one is no
 * longer what entitlement means.
 *
 * <h2>The local-developer exemption</h2>
 *
 * <p>The condition binds a <b>deployment</b>, and constitution <b>v2.3.0</b>
 * defines one as any run an inbound message can reach <em>from outside a
 * developer's machine</em>. A run that cannot be reached from outside the machine
 * is therefore not a deployment, and the one-number condition does not apply to
 * it — so a developer may allow-list several of <em>their own</em> test numbers
 * locally.
 *
 * <p><b>That is a mechanical test, not a judgement.</b> Both must hold:
 *
 * <ul>
 *   <li>the dev console is enabled — the run is a development one by its own
 *       configuration; and
 *   <li>the HTTP server is bound to a <b>loopback</b> address, so nothing off this
 *       machine can send it a message.
 * </ul>
 *
 * <p>An unset {@code server.address} binds every interface and is reachable from
 * the LAN, so it is <b>not</b> exempt — the safe default is the one that gets no
 * exemption.
 *
 * <p><b>What the exemption does not relax.</b> ADR-0026 condition 2 — no other
 * living person's data — is untouched and is the condition that actually protects
 * anyone. Several numbers belonging to the same developer process one consenting
 * person's data, which is the substance the one-number rule was a proxy for. The
 * exemption widens the proxy for a run that is not a deployment; it does not widen
 * the condition.
 */
public final class OwnerOnlyAllowListGuard {

    private static final Logger log = LoggerFactory.getLogger(OwnerOnlyAllowListGuard.class);

    public OwnerOnlyAllowListGuard(
            String provider, EntitlementProperties entitlement, boolean devConsoleEnabled, String serverAddress) {
        List<String> allowList = entitlement.allowList();
        if (allowList.size() == 1) {
            log.info("third-party inference provider '{}' permitted: allow-list holds exactly one number "
                    + "(Constitution v3.0.0, ADR-0026). This lapses the moment a second is added.", provider);
            return;
        }

        boolean loopback = isLoopback(serverAddress);
        if (allowList.size() > 1 && devConsoleEnabled && loopback) {
            log.warn("LOCAL DEVELOPER RUN: allow-list holds {} numbers, which a DEPLOYMENT on a "
                    + "third-party provider may not do. Permitted here because the dev console is on "
                    + "and the server is bound to loopback ({}), so no inbound message can reach it "
                    + "from outside this machine — which is not a deployment under constitution v2.3.0. "
                    + "ADR-0026 condition 2 still binds: every number here must be YOUR OWN, because no "
                    + "other living person's data may be processed on this provider.",
                    allowList.size(), serverAddress);
            return;
        }

        throw new IllegalStateException(
                "Constitution v3.0.0 permits a third-party inference API (celestia.llm.provider="
                        + provider + ") only for a deployment whose allow-list holds exactly one "
                        + "number — the developer's own. It holds " + allowList.size() + ". Options: set "
                        + "celestia.entitlement.allow-list to that one number; move to a self-hosted "
                        + "model (celestia.llm.provider=ollama); or, for a LOCAL run only, enable the dev "
                        + "console and bind to loopback (--celestia.dev-console.enabled=true "
                        + "--server.address=127.0.0.1), which is not a deployment under v2.3.0"
                        + (allowList.size() > 1 && devConsoleEnabled && !loopback
                                ? " — the dev console is on, but server.address is '" + serverAddress
                                        + "', which is reachable from outside this machine"
                                : "")
                        + ". Admitting a second PERSON on a third-party API needs a constitution "
                        + "amendment, not a property change (ADR-0026 conditions 1 and 2).");
    }

    /**
     * Whether an address is on this machine only.
     *
     * <p>Blank means Spring binds every interface, which is reachable from the
     * network — so blank is not loopback. An address that cannot be resolved is
     * treated the same way: the exemption is never granted on a maybe.
     */
    private static boolean isLoopback(String serverAddress) {
        if (serverAddress == null || serverAddress.isBlank()) {
            return false;
        }
        try {
            return InetAddress.getByName(serverAddress.trim()).isLoopbackAddress();
        } catch (UnknownHostException unresolvable) {
            return false;
        }
    }
}
