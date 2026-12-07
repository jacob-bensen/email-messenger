package com.emailmessenger.email;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class DeliveryReportParserTest {

    @Test
    void readsFailedRecipientsWithFoldedDiagnostics() {
        String body = """
                Reporting-MTA: dns; mx.example.com
                Arrival-Date: Mon, 7 Dec 2026 09:00:00 +0000

                Final-Recipient: rfc822; bob@acme.com
                Original-Recipient: rfc822;bob@acme.com
                Action: failed
                Status: 5.1.1
                Diagnostic-Code: smtp; 550 5.1.1 <bob@acme.com>:
                    Recipient address rejected: User unknown

                Final-Recipient: rfc822; cy@acme.com
                Action: delayed
                Status: 4.4.1

                Final-Recipient: rfc822; dee@acme.com
                Action: FAILED
                Status: 5.2.2
                """;

        assertThat(DeliveryReportParser.failedRecipients(body)).containsExactly(
                new DeliveryReport.FailedRecipient("bob@acme.com",
                        "550 5.1.1 <bob@acme.com>: Recipient address rejected: User unknown"),
                new DeliveryReport.FailedRecipient("dee@acme.com", "5.2.2"));
    }

    @Test
    void summaryJoinsRecipientsAndCapsTheLength() {
        DeliveryReport report = new DeliveryReport("<m@x>", List.of(
                new DeliveryReport.FailedRecipient("bob@acme.com", "550 User unknown"),
                new DeliveryReport.FailedRecipient("cy@acme.com", null)));

        assertThat(report.summary(500)).isEqualTo("bob@acme.com: 550 User unknown; cy@acme.com");
        assertThat(report.summary(10)).hasSize(10).endsWith("…");
        assertThat(new DeliveryReport("<m@x>", List.of()).summary(500)).isNull();
    }
}
