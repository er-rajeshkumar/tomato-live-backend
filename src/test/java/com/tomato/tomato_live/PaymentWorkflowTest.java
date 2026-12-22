package com.tomato.tomato_live;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.HexFormat;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.Test;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tomato.tomato_live.payment.PaymentWorkflow;
import com.tomato.tomato_live.repository.Store.*;
import com.tomato.tomato_live.service.Lifecycle;

class PaymentWorkflowTest {
    private static final String SECRET="whsec_aiopen_r2_test"; // Published development-only test secret
    private final PaymentWorkflow verifier=new PaymentWorkflow(SECRET,new ObjectMapper(),mock(Orders.class),mock(Payments.class),mock(Events.class),mock(Lifecycle.class));
    private String sign(long timestamp,byte[] body) throws Exception {
        Mac mac=Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(SECRET.getBytes(StandardCharsets.UTF_8),"HmacSHA256"));
        mac.update((timestamp+".").getBytes(StandardCharsets.UTF_8));
        return "t="+timestamp+",v1="+HexFormat.of().formatHex(mac.doFinal(body));
    }
    @Test void verifiesExactBytesAndRejectsTampering() throws Exception {
        byte[] raw="{\"event_id\":\"evt-1\"}".getBytes(StandardCharsets.UTF_8);
        String header=sign(Instant.now().getEpochSecond(),raw);
        assertTrue(verifier.verify(header,raw));
        assertFalse(verifier.verify(header," {\"event_id\":\"evt-1\"}".getBytes(StandardCharsets.UTF_8)));
        assertFalse(verifier.verify("t=0,v1="+"0".repeat(64),raw));
        assertFalse(verifier.verify(null,raw));
    }
    @Test void rejectsOldAndFutureTimestamps() throws Exception {
        byte[] raw="{}".getBytes(StandardCharsets.UTF_8);
        assertFalse(verifier.verify(sign(Instant.now().minusSeconds(301).getEpochSecond(),raw),raw));
        assertFalse(verifier.verify(sign(Instant.now().plusSeconds(301).getEpochSecond(),raw),raw));
    }
}