package com.wenqu.core.runtime;

import static org.assertj.core.api.Assertions.assertThat;

import com.wenqu.core.runtime.ReceiptPolicy.WithdrawCheck;
import java.time.LocalDateTime;
import java.util.Map;
import org.junit.jupiter.api.Test;

class ReceiptPolicyTest {

    private static final LocalDateTime SUBMITTED = LocalDateTime.of(2026, 11, 1, 10, 0);

    private static ReceiptPolicy of(Map<String, Object> receipt) {
        return ReceiptPolicy.of(Map.of("settings", Map.of("receipt", receipt)));
    }

    @Test
    void readsSettingsWithDefaults() {
        assertThat(ReceiptPolicy.of(Map.of())).isEqualTo(ReceiptPolicy.DISABLED);
        assertThat(ReceiptPolicy.of(Map.of("settings", Map.of()))).isEqualTo(ReceiptPolicy.DISABLED);
        assertThat(of(Map.of("enabled", false))).isEqualTo(ReceiptPolicy.DISABLED);
        assertThat(of(Map.of())).isEqualTo(new ReceiptPolicy(true, true, 7));
        assertThat(of(Map.of("enabled", true, "allowWithdraw", false, "withdrawDays", 30))).isEqualTo(new ReceiptPolicy(true, false, 30));
    }

    @Test
    void withdrawWindowIncludesTheDeadline() {
        ReceiptPolicy policy = new ReceiptPolicy(true, true, 7);
        assertThat(policy.deadline(SUBMITTED)).isEqualTo(LocalDateTime.of(2026, 11, 8, 10, 0));
        assertThat(policy.check("submitted", SUBMITTED, LocalDateTime.of(2026, 11, 8, 10, 0))).isEqualTo(WithdrawCheck.OK);
        assertThat(policy.check("flagged", SUBMITTED, LocalDateTime.of(2026, 11, 2, 0, 0))).isEqualTo(WithdrawCheck.OK);
        assertThat(policy.check("invalid", SUBMITTED, LocalDateTime.of(2026, 11, 2, 0, 0))).isEqualTo(WithdrawCheck.OK);
        assertThat(policy.check("submitted", SUBMITTED, LocalDateTime.of(2026, 11, 8, 10, 0, 1))).isEqualTo(WithdrawCheck.EXPIRED);
    }

    @Test
    void reportsWhyWithdrawIsRefused() {
        LocalDateTime now = SUBMITTED.plusHours(1);
        assertThat(new ReceiptPolicy(true, false, 7).check("submitted", SUBMITTED, now)).isEqualTo(WithdrawCheck.NOT_ALLOWED);
        assertThat(new ReceiptPolicy(true, false, 7).deadline(SUBMITTED)).isNull();
        ReceiptPolicy policy = new ReceiptPolicy(true, true, 7);
        assertThat(policy.check("withdrawn", SUBMITTED, now)).isEqualTo(WithdrawCheck.ALREADY_WITHDRAWN);
        assertThat(policy.check("in_progress", null, now)).isEqualTo(WithdrawCheck.NOT_SUBMITTED);
        assertThat(policy.check("abandoned", SUBMITTED, now)).isEqualTo(WithdrawCheck.NOT_SUBMITTED);
    }

    @Test
    void neverRevealsFlaggedOrInvalid() {
        assertThat(ReceiptPolicy.publicStatus("submitted")).isEqualTo("received");
        assertThat(ReceiptPolicy.publicStatus("flagged")).isEqualTo("received");
        assertThat(ReceiptPolicy.publicStatus("invalid")).isEqualTo("received");
        assertThat(ReceiptPolicy.publicStatus("in_progress")).isEqualTo("in_progress");
        assertThat(ReceiptPolicy.publicStatus("withdrawn")).isEqualTo("withdrawn");
        assertThat(ReceiptPolicy.publicStatus("abandoned")).isEqualTo("closed");
    }
}
