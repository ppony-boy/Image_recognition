package com.acme.dedupe.dedupe;

public record MergeOutcome(MergeRecord record, boolean idempotentReplay) {
}
